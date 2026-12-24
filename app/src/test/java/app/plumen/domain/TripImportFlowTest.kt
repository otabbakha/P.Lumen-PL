package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import app.plumen.db.TripDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** A morning with three trips, as the history delivered them, and the imports that followed. */
class TripImportFlowTest {
    private class Dao : TripDao {
        val list = mutableListOf<Trip>()
        override fun observe(vehicleId: String): Flow<List<Trip>> = emptyFlow()
        override suspend fun since(vehicleId: String, since: Long) = list.filter { it.endTs > since }.sortedBy { it.startTs }
        override suspend fun all(vehicleId: String) = list.sortedBy { it.startTs }
        override suspend fun covering(vehicleId: String, fromKm: Double, toKm: Double): Trip? = null
        override suspend fun insert(t: Trip): Long { val id = list.size + 1L; list += t.copy(id = id); return id }
        override suspend fun update(t: Trip) { list[list.indexOfFirst { it.id == t.id }] = t }
        override suspend fun byIds(ids: List<Long>) = list.filter { it.id in ids }
        override suspend fun deleteByIds(ids: List<Long>) { list.removeAll { it.id in ids } }
        override suspend fun setCategory(ids: List<Long>, category: TripCategory) = Unit
    }

    private fun at(time: String) = Instant.parse("2026-12-22T$time:00Z").epochSecond
    private fun raw(start: String, end: String, km: Double, odo: Double?, wh: Int?) = """{"startedAt":"2026-12-22T$start:00Z","stoppedAt":"2026-12-22T$end:00Z","distance":$km""" +
        (odo?.let { ""","startMileage":$it""" } ?: "") + (wh?.let { ""","energyConsumptions":[{"type":"Electric","consumption":$it}]""" } ?: "") + "}"

    private fun morning(odo: Boolean) = AppJson.parseToJsonElement("""{"_embedded":{"trips":[""" + listOf(
        raw("07:51", "07:55", 0.6, 58991.4.takeIf { odo }, 150),
        raw("07:18", "07:50", 34.8, 58956.6.takeIf { odo }, 4770),
        raw("07:08", "07:10", 0.8, 58955.8.takeIf { odo }, null),
    ).joinToString() + "]}}")

    private fun history(vararg trips: String) = AppJson.parseToJsonElement("""{"_embedded":{"trips":[${trips.joinToString()}]}}""")
    private suspend fun Dao.read(time: String, answer: kotlinx.serialization.json.JsonElement) =
        TripImporter(this) { _, _, _ -> answer }.import("v", at("00:00") - 86400, 1.343, now = at(time))

    @Test fun allTripsAreSavedAtOnceAndOnlyOnce() = runBlocking {
        for (odo in listOf(true, false)) {
            val dao = Dao()
            val first = dao.read("07:57", morning(odo))
            assertEquals(3, first.added)
            assertEquals(at("07:55"), first.runningEnd)
            assertEquals(at("07:51"), first.newestStart)
            assertEquals(listOf(0.8, 34.8, 0.6), dao.all("v").map { it.distanceKm })
            val second = dao.read("08:45", morning(odo))
            assertEquals(0, second.added + second.extended + second.filled)
            assertEquals(null, second.runningEnd)
            assertEquals(3, dao.list.size)
        }
    }

    /** A trip from a file goes when the history has it, and gives it the category; one the history lacks stays. */
    @Test fun theHistoryReplacesTripsFromAFile() = runBlocking {
        val dao = Dao()
        fun file(start: String, end: String, km: Double, odo: Double) = Trip(
            vehicleId = "v", startTs = at(start), endTs = at(end), distanceKm = km, startOdo = odo, endOdo = odo + km, source = TripFile.SOURCE, category = TripCategory.BUSINESS, fileId = 5,
        )
        dao.insert(file("07:18", "07:50", 35.0, 58956.0)); dao.insert(file("06:00", "06:20", 12.0, 58943.0))
        val r = dao.read("08:45", morning(true))
        assertEquals(3, r.added)
        assertEquals(listOf(12.0 to TripCategory.BUSINESS, 0.8 to TripCategory.PRIVATE, 34.8 to TripCategory.BUSINESS, 0.6 to TripCategory.PRIVATE), dao.all("v").map { it.distanceKm to it.category })
        assertEquals(4.77 * 1.343, dao.all("v")[2].kwh!!, 0.001)
        assertEquals(0, dao.read("09:45", morning(true)).added)
    }

    /** While catching up, trips that are saved already stay as they are, and only the missing one is added. */
    @Test fun catchingUpOnlyAdds() = runBlocking {
        val dao = Dao()
        val old = Trip(vehicleId = "v", startTs = at("07:18"), endTs = at("07:40"), distanceKm = 30.0, startOdo = 58956.6, endOdo = 58986.6, kwh = 1.0)
        dao.insert(old)
        val r = TripImporter(dao) { _, _, _ -> morning(true) }.import("v", at("00:00") - 86400, 1.343, now = at("23:00"), keepBefore = at("12:00"))
        assertEquals(2, r.added); assertEquals(0, r.extended + r.filled + r.timesFixed)
        assertEquals(old.copy(id = 1), dao.list.first { it.id == 1L })
    }

    /** Used to be lost: the last trip came with a later answer and lay within 5 minutes of the one before. */
    @Test fun shortTripRightAfterAnotherIsNotADouble() = runBlocking {
        for (odo in listOf(true, false)) {
            val dao = Dao()
            fun o(v: Double) = v.takeIf { odo }
            val a = raw("07:08", "07:10", 0.8, o(58955.8), null)
            val b = raw("07:18", "07:50", 34.8, o(58956.6), 4770)
            val c = raw("07:51", "07:55", 0.6, o(58991.4), 150)
            dao.read("07:11", history(a)); dao.read("07:51", history(a, b)); dao.read("07:57", history(a, b, c))
            assertEquals(listOf(0.8, 34.8, 0.6), dao.all("v").map { it.distanceKm })
        }
    }

    @Test fun runningTripGrows() = runBlocking {
        for (odo in listOf(true, false)) {
            val dao = Dao()
            fun o(v: Double) = v.takeIf { odo }
            dao.read("07:21", history(raw("07:18", "07:20", 1.2, o(58956.6), null)))
            dao.update(dao.list.single().copy(category = TripCategory.BUSINESS, startSoc = 80.0))
            dao.read("07:31", history(raw("07:18", "07:30", 12.0, o(58956.6), 1500)))
            dao.read("07:51", history(raw("07:18", "07:50", 34.7, o(58956.6), 4000)))
            // The last metres, then the full energy.
            dao.read("07:56", history(raw("07:18", "07:52", 34.8, o(58956.6), 4100)))
            dao.read("08:10", history(raw("07:18", "07:52", 34.8, o(58956.6), 4770)))
            val again = dao.read("09:10", history(raw("07:18", "07:52", 34.8, o(58956.6), 4770)))
            assertEquals(0, again.extended + again.added + again.filled)
            val t = dao.list.single()
            assertEquals(34.8, t.distanceKm, 1e-9)
            assertEquals(at("07:52"), t.endTs)
            assertEquals(4.77 * 1.343, t.kwh!!, 1e-9)
            assertEquals(TripCategory.BUSINESS, t.category)
            assertEquals(80.0, t.startSoc!!, 1e-9)
        }
    }

    @Test fun energyThatComesLaterKeepsTypedLevels() = runBlocking {
        val dao = Dao()
        dao.read("07:57", history(raw("07:18", "07:50", 34.8, 58956.6, null)))
        dao.update(dao.list.single().copy(startSoc = 100.0, endSoc = 82.0, socEntry = at("07:18"), kwh = 8.3, kwhEstimated = true))
        dao.read("08:20", history(raw("07:18", "07:50", 34.8, 58956.6, 4770)))
        val t = dao.list.single()
        assertEquals(82.0, t.endSoc!!, 1e-9)
        assertEquals(at("07:18"), t.socEntry)
        assertEquals(4.77 * 1.343, t.kwh!!, 1e-9)
        assertFalse(t.kwhEstimated)
    }

    /** Another log saw all three as one trip: nothing is added next to it. */
    @Test fun tripsInsideAWiderOneStayDoubles() = runBlocking {
        val dao = Dao()
        dao.insert(Trip(vehicleId = "v", startTs = at("07:08"), endTs = at("07:55"), distanceKm = 36.2, startOdo = 58955.8, endOdo = 58992.0, source = "live"))
        assertEquals(3, dao.read("07:57", morning(true)).skipped["duplicate"])
        assertEquals(1, dao.list.size)
    }

    @Test fun nextImportIsDueWithoutWaitingAnHour() {
        val last = at("07:57")
        val recheck = at("07:55") + TripImporter.RUNNING_SEC + 60
        assertFalse(TripImporter.importDue(at("08:03"), last, recheck, null, null, null))
        assertTrue(TripImporter.importDue(at("08:06"), last, recheck, null, null, null))
        // The mileage is ahead of the last saved trip: soon at first, then every 15 minutes, not for days.
        assertFalse(TripImporter.importDue(at("07:59"), last, null, 58992.0, at("07:55"), 58956.6))
        assertTrue(TripImporter.importDue(at("08:02"), last, null, 58992.0, at("07:55"), 58956.6))
        assertFalse(TripImporter.importDue(at("08:05"), last, null, 58992.0, at("06:55"), 58956.6))
        assertTrue(TripImporter.importDue(at("08:12"), last, null, 58992.0, at("06:55"), 58956.6))
        assertFalse(TripImporter.importDue(at("08:12"), last, null, 58992.0, at("07:55"), 58992.0))
        assertFalse(TripImporter.importDue(at("08:12"), last, null, 58992.0, at("00:00"), 58956.6))
        assertTrue(TripImporter.importDue(at("08:58"), last, null, null, null, null))
    }
}
