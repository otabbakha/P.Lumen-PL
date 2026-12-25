package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatterySizesTest {
    private val sizes = BatterySizes(own = null, charges = 40.0, readings = 36.0, nominal = 46.0, readingsFrom = 1_000, chargesFrom = 5_000)

    @Test fun eachTimeKeepsItsSize() {
        assertEquals(46.0, sizes.at(999)!!, 0.0)
        assertEquals(36.0, sizes.at(4_999)!!, 0.0)
        assertEquals(40.0, sizes.at(5_000)!!, 0.0)
        assertEquals(40.0, sizes.now!!, 0.0)
        assertEquals(46.0, sizes.copy(readings = null).at(4_999)!!, 0.0)
        assertEquals(36.0, sizes.copy(charges = null).now!!, 0.0)
    }

    @Test fun theSizeOfTheUserAlwaysCounts() {
        val own = sizes.copy(own = 50.0)
        for (ts in listOf(0L, 2_000L, 9_000L)) assertEquals(50.0, own.at(ts)!!, 0.0)
        assertEquals(50.0, own.now!!, 0.0)
    }

    /** Levels typed in for two trips, one of them measured since, as an import before left them. */
    private fun entry(start: Long, size: Double, pack: Double? = null): List<Trip> {
        val two = listOf(1L, 2L).map { Trip(id = start + it, vehicleId = "v", startTs = start + it * 100, endTs = start + it * 100 + 50, distanceKm = 10.0) }
        val (a, b) = ManualSoc.set(two, 60.0, 50.0, size)
        val mixed = listOf(a.copy(kwh = 2.0, kwhEstimated = false), b.copy(packKwh = pack))
        val rest = ManualSoc.reshare(mixed, size).associateBy { it.id }
        return mixed.map { rest[it.id] ?: it }
    }

    @Test fun anImportLeavesMixedEntriesFromBeforeAlone() {
        val saved = entry(100, 46.0) + entry(2_000, 36.0) + entry(3_000, 38.0, pack = 38.0) + entry(6_000, 40.0)
        assertTrue(ManualSoc.reshare(saved, sizes::at).isEmpty())
    }
}
