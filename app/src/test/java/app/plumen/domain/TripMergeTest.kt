package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripMergeTest {
    private fun trip(id: Long, start: Long, end: Long, km: Double, kwh: Double? = null) =
        Trip(id = id, vehicleId = "v", startTs = start, endTs = end, distanceKm = km, kwh = kwh)
    private val log = trip(0, 10_020, 12_510, 36.7, 8.3).copy(source = "live", startSoc = 77.0, endSoc = 59.0)

    @Test fun savedTripGetsTheMissingValue() {
        val p = TripMerge.plan(listOf(trip(5, 10_000, 12_520, 36.8)), listOf(log))
        assertTrue(p.insert.isEmpty())
        val t = p.update.single()
        assertEquals(5, t.id)
        assertEquals(8.3, t.kwh!!, 1e-9)
        assertTrue(t.kwhEstimated)
        assertEquals(77.0, t.startSoc!!, 1e-9)
        assertEquals(36.8, t.distanceKm, 1e-9)
    }

    @Test fun laterHistoryValueReplacesTheFilledOne() {
        val filled = TripMerge.plan(listOf(trip(5, 10_000, 12_520, 36.8)), listOf(log)).update.single()
        assertTrue(TripImporter.hasGaps(filled))
        val t = TripImporter.fillGaps(filled, trip(0, 10_000, 12_520, 36.8, 7.1))!!
        assertEquals(7.1, t.kwh!!, 1e-9)
        assertFalse(t.kwhEstimated)
    }

    @Test fun measuredValueStays() {
        val t = TripMerge.plan(listOf(trip(5, 10_000, 12_520, 36.8, 7.1)), listOf(log)).update.single()
        assertEquals(7.1, t.kwh!!, 1e-9)
        assertFalse(t.kwhEstimated)
        assertEquals("cloud", t.source)
    }

    @Test fun tripCutInTwoSharesTheRest() {
        val saved = listOf(trip(1, 10_000, 11_000, 10.0, 2.3), trip(2, 11_200, 11_800, 10.0), trip(3, 11_900, 12_500, 16.7))
        val p = TripMerge.plan(saved, listOf(log))
        assertTrue(p.insert.isEmpty())
        val byId = p.update.associateBy { it.id }
        assertEquals(6.0, byId.getValue(2).kwh!! + byId.getValue(3).kwh!!, 0.011)
        assertEquals(2.3, byId.getValue(1).kwh!!, 1e-9)
        assertNull(byId.getValue(2).startSoc)
        assertEquals(59.0, byId.getValue(3).endSoc!!, 1e-9)
    }

    @Test fun otherKilometresAreNotFilledOrDoubled() {
        val p = TripMerge.plan(listOf(trip(1, 10_000, 11_000, 10.0)), listOf(log))
        assertTrue(p.insert.isEmpty())
        assertTrue(p.update.isEmpty())
    }

    @Test fun newTripIsAdded() {
        val p = TripMerge.plan(listOf(trip(1, 1_000, 2_000, 10.0)), listOf(log.copy(id = 9)))
        assertEquals(0, p.insert.single().id)
        assertTrue(p.update.isEmpty())
        // Another vehicle at the same time is another trip.
        assertEquals(1, TripMerge.plan(listOf(trip(1, 10_000, 12_520, 36.8)), listOf(log.copy(vehicleId = "w"))).insert.size)
    }
}
