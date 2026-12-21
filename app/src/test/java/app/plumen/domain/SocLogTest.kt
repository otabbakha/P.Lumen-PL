package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocLogTest {
    private val cap = 46.0
    private fun trip(kwh: Double? = null, estimated: Boolean = false, km: Double = 36.8) = Trip(
        id = 3, vehicleId = "v", startTs = 10_000, endTs = 12_000, distanceKm = km, kwh = kwh, kwhEstimated = estimated,
    )

    @Test fun dropGivesEnergyLikeTheDashboard() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        val e = SocLog.estimate(log, trip(), cap)!!
        assertEquals(77.0, e.startSoc, 1e-9)
        assertEquals(59.0, e.endSoc, 1e-9)
        assertEquals(8.28, e.kwh!!, 1e-9)
        val t = SocLog.apply(trip(), e)!!
        assertEquals(8.28, t.kwh!!, 1e-9)
        assertTrue(t.kwhEstimated)
        assertEquals(77.0, t.startSoc!!, 1e-9)
    }

    @Test fun measuredValueIsNeverReplaced() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        val t = SocLog.apply(trip(kwh = 7.1), SocLog.estimate(log, trip(kwh = 7.1), cap))!!
        assertEquals(7.1, t.kwh!!, 1e-9)
        assertFalse(t.kwhEstimated)
        assertEquals(77.0, t.startSoc!!, 1e-9)
    }

    @Test fun chargingInBetweenGivesNothing() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(11_000, 70.0, charging = true), SocPoint(12_500, 59.0))
        assertNull(SocLog.estimate(log, trip(), cap))
    }

    @Test fun preconditioningBeforeLeavingGivesNothing() {
        val log = listOf(SocPoint(9_000, 77.0, precond = true), SocPoint(12_500, 59.0))
        assertNull(SocLog.estimate(log, trip(), cap))
    }

    @Test fun readingsTooFarAwayGiveNothing() {
        assertNull(SocLog.estimate(listOf(SocPoint(10_000 - 3_601, 77.0), SocPoint(12_500, 59.0)), trip(), cap))
        assertNull(SocLog.estimate(listOf(SocPoint(9_000, 77.0), SocPoint(12_000 + 3_601, 59.0)), trip(), cap))
    }

    @Test fun smallDropKeepsLevelsButNoEnergy() {
        val e = SocLog.estimate(listOf(SocPoint(9_000, 60.0), SocPoint(12_500, 59.0)), trip(km = 3.0), cap)!!
        assertNull(e.kwh)
        val t = SocLog.apply(trip(km = 3.0), e)!!
        assertNull(t.kwh)
        assertFalse(t.kwhEstimated)
        assertEquals(60.0, t.startSoc!!, 1e-9)
    }

    @Test fun noDropOrUnknownCapacity() {
        assertNull(SocLog.estimate(listOf(SocPoint(9_000, 59.0), SocPoint(12_500, 59.0)), trip(), cap))
        assertNull(SocLog.estimate(listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0)), trip(), null)!!.kwh)
    }

    @Test fun nothingChangedGivesNull() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        val once = SocLog.apply(trip(), SocLog.estimate(log, trip(), cap))!!
        assertNull(SocLog.apply(once, SocLog.estimate(log, once, cap)))
    }

    @Test fun logKeepsSevenDaysAndReplacesSameTime() {
        val now = 2_000_000L
        var log = SocLog.add(emptyList(), SocPoint(now - SocLog.KEEP_SEC - 1, 90.0), now)
        assertTrue(log.isEmpty())
        log = SocLog.add(log, SocPoint(now - 10, 80.0), now)
        log = SocLog.add(log, SocPoint(now - 10, 81.0, charging = true), now)
        log = SocLog.add(log, SocPoint(now - 20, 82.0), now)
        assertEquals(listOf(now - 20, now - 10), log.map { it.ts })
        assertEquals(log, SocLog.decode(SocLog.encode(log)))
    }

    @Test fun historyValueReplacesTheEstimate() {
        val saved = trip(kwh = 8.28, estimated = true)
        val filled = TripImporter.fillGaps(saved, trip(kwh = 7.1))!!
        assertEquals(7.1, filled.kwh!!, 1e-9)
        assertFalse(filled.kwhEstimated)
        // No history value: the estimate stays and stays marked.
        assertNull(TripImporter.fillGaps(saved, trip()))
    }
}
