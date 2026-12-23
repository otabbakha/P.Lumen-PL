package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VsUsualTest {
    private val day = 86_400L
    private val now = 1_800_000_000L
    private fun trip(id: Long, at: Long, kwh: Double) = Trip(id = id, vehicleId = "v", startTs = at, endTs = at + 3600, distanceKm = 50.0, kwh = kwh)
    private val history = (1L..6L).map { trip(it, now - it * day, 8.0) }
    private fun vs(kwh: Double) = Stats.vsUsual(TripGroup(listOf(trip(9, now, kwh))), history)!!

    @Test fun lessConsumptionIsMinus() {
        val v = vs(7.2)
        assertEquals(-10.0, v.pct, 0.01)
        assertTrue(v.less); assertFalse(v.usual)
    }

    @Test fun moreConsumptionIsPlus() {
        val v = vs(8.8)
        assertEquals(10.0, v.pct, 0.01)
        assertFalse(v.less); assertFalse(v.usual)
    }

    @Test fun belowFivePercentIsAsUsual() {
        assertTrue(vs(8.3).usual); assertTrue(vs(7.7).usual)
        assertTrue(Stats.VsUsual(4.99).usual); assertFalse(Stats.VsUsual(-5.0).usual)
    }
}
