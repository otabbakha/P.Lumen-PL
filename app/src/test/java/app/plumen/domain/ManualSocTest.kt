package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualSocTest {
    private fun trip(id: Long, start: Long, km: Double, kwh: Double? = null) =
        Trip(id = id, vehicleId = "v", startTs = start, endTs = start + 900, distanceKm = km, kwh = kwh)

    @Test fun oneTrip() {
        val t = ManualSoc.set(listOf(trip(1, 1_000, 12.4)), 61.0, 55.0, 44.0).single()
        assertEquals(2.64, t.kwh!!, 1e-9)
        assertTrue(t.kwhEstimated)
        assertEquals(61.0, t.startSoc!!, 1e-9)
        assertEquals(55.0, t.endSoc!!, 1e-9)
        assertEquals(1_000L, t.socEntry)
    }

    @Test fun mergedTripsShareByKilometres() {
        val out = ManualSoc.set(listOf(trip(1, 1_000, 10.0), trip(2, 2_000, 30.0), trip(3, 3_000, 5.0, 1.0)), 60.0, 50.0, 50.0)
        assertEquals(1.0, out[0].kwh!!, 1e-9)
        assertEquals(3.0, out[1].kwh!!, 1e-9)
        assertEquals(1.0, out[2].kwh!!, 1e-9)
        assertFalse(out[2].kwhEstimated)
        assertEquals(60.0, out[0].startSoc!!, 1e-9)
        assertNull(out[0].endSoc)
        assertEquals(50.0, out[2].endSoc!!, 1e-9)
    }

    @Test fun endNotBelowStartGivesNoEnergy() {
        assertNull(ManualSoc.kwh(50.0, 50.0, 46.0))
        assertNull(ManualSoc.kwh(50.0, 60.0, 46.0))
        assertNull(ManualSoc.kwh(60.0, 50.0, null))
    }

    @Test fun clearHandsBackToTheApp() {
        val t = trip(1, 1_000, 12.4)
        assertEquals(t, ManualSoc.clear(ManualSoc.set(listOf(t), 61.0, 55.0, 44.0)).single())
        val measured = trip(1, 1_000, 12.4, 2.5)
        assertEquals(measured, ManualSoc.clear(ManualSoc.set(listOf(measured), 61.0, 55.0, 44.0)).single())
    }

    @Test fun measuredValueReplacesItAndTheRestIsSharedAgain() {
        val out = ManualSoc.set(listOf(trip(1, 1_000, 10.0), trip(2, 2_000, 10.0)), 60.0, 50.0, 50.0)
        assertTrue(TripImporter.hasGaps(out[0]))
        val m = TripImporter.fillGaps(out[0], trip(0, 1_000, 10.0, 2.0))!!
        assertFalse(m.kwhEstimated)
        assertEquals(1_000L, m.socEntry)
        val changed = ManualSoc.reshare(listOf(m, out[1]), 50.0).single()
        assertEquals(2, changed.id)
        assertEquals(3.0, changed.kwh!!, 1e-9)
        // Nothing measured: nothing changes, also with another battery size.
        assertTrue(ManualSoc.reshare(out, 60.0).isEmpty())
    }

    @Test fun automaticEstimateLeavesItAlone() {
        val t = ManualSoc.set(listOf(trip(1, 10_000, 20.0)), 61.0, 51.0, 46.0).single()
        val log = listOf(SocPoint(9_900, 80.0), SocPoint(11_000, 70.0))
        assertNull(SocLog.apply(t, SocLog.estimateAll(log, listOf(t), 46.0)[1]))
        assertNull(SocLog.apply(t, SocLog.Estimate(null, null, null)))
        // Handed back, the app calculates it.
        val auto = ManualSoc.clear(listOf(t)).single()
        assertEquals(80.0, SocLog.apply(auto, SocLog.estimateAll(log, listOf(auto), 46.0)[1])!!.startSoc!!, 1e-9)
    }
}
