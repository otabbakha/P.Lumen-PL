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

    @Test fun tripsLeftOutAsRunningComeWithTheNextImport() = runBlocking {
        for (odo in listOf(true, false)) {
            val dao = Dao()
            val first = TripImporter(dao) { _, _, _ -> morning(odo) }.import("v", at("00:00") - 86400, 1.343, now = at("07:57"))
            assertEquals(1, first.added)
            assertEquals(2, first.skipped["running"])
            assertEquals(at("07:55"), first.runningEnd)
            assertEquals(at("07:51"), first.newestStart)

            val second = TripImporter(dao) { _, _, _ -> morning(odo) }.import("v", at("00:00") - 400 * 86400, 1.343, fillAll = true, now = at("08:45"))
            assertEquals(2, second.added)
            assertEquals(1, second.skipped["duplicate"])
            assertEquals(null, second.runningEnd)
            assertEquals(listOf(0.8, 34.8, 0.6), dao.all("v").map { it.distanceKm })
        }
    }

    @Test fun nextImportIsDueWithoutWaitingAnHour() {
        val last = at("07:57")
        val recheck = at("07:55") + TripImporter.RUNNING_SEC + 60
        assertFalse(TripImporter.importDue(at("08:03"), last, recheck, false, null, null, null))
        assertTrue(TripImporter.importDue(at("08:06"), last, recheck, false, null, null, null))
        // The mileage is ahead of the last saved trip: every 15 minutes, but not while driving or for days.
        assertTrue(TripImporter.importDue(at("08:12"), last, null, false, 58992.0, at("07:55"), 58956.6))
        assertFalse(TripImporter.importDue(at("08:12"), last, null, true, 58992.0, at("07:55"), 58956.6))
        assertFalse(TripImporter.importDue(at("08:12"), last, null, false, 58992.0, at("07:55"), 58992.0))
        assertFalse(TripImporter.importDue(at("08:12"), last, null, false, 58992.0, at("00:00"), 58956.6))
        assertTrue(TripImporter.importDue(at("08:58"), last, null, false, null, null, null))
    }
}
