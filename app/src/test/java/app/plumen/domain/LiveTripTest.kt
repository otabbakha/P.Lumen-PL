package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTripTest {
    private fun parked(at: Long, km: Double, kwh: Double? = 30.0, soc: Double = 60.0) = VehicleStatus(fetchedAt = at, odometerKm = km, energyNowKwh = kwh, soc = soc, ignition = "Stop")
    private fun road(at: Long, km: Double, kwh: Double? = 30.0, soc: Double = 60.0) = VehicleStatus(fetchedAt = at, odometerKm = km, energyNowKwh = kwh, soc = soc, ignition = "StartUp", moving = true)
    private fun start(prev: VehicleStatus?, new: VehicleStatus, end: Double? = null) = LiveTrip.next(null, prev, new, end)!!

    @Test fun aDriveIsCountedFromTheReadingBeforeIt() {
        var run = start(parked(1000, 500.0), road(1300, 501.0, 29.8), 500.0)
        run = LiveTrip.next(run, road(1300, 501.0), road(1360, 502.0), null)!!
        assertTrue(run.running(1400))
        val t = run.trip(road(2200, 520.0, 27.0, 54.0), "V", null)!!
        assertEquals(20.0, t.distanceKm, 0.001); assertEquals(3.0, t.kwh!!, 0.001); assertFalse(t.kwhEstimated)
        // Cars whose trips go by the battery level.
        val l = run.trip(road(2200, 520.0, 29.9, 54.0), "V", 50.0)!!
        assertEquals(3.0, l.kwh!!, 0.001); assertTrue(l.kwhEstimated)
        assertNull(run.trip(road(2200, 520.0, 29.9, 59.0), "V", 50.0)!!.kwh)
    }

    @Test fun aRedLightDoesNotEndItButParkingDoes() {
        val run = start(parked(1000, 500.0), road(1060, 500.2))
        val light = road(1120, 500.4).copy(moving = false, ignitionOn = true)
        assertTrue(LiveTrip.next(run, null, light, null)!!.running(1120))
        // No longer fresh, but not parked either.
        assertTrue(LiveTrip.next(run, null, light.copy(ignitionOn = false), null)!!.running(1200))
        assertFalse(LiveTrip.next(run, null, parked(1180, 500.4), null)!!.running(1180))
        assertFalse(run.running(1060 + LiveTrip.PAUSE_SEC))
        // The next drive starts anew.
        val ended = LiveTrip.next(run, null, parked(1180, 500.4), null)
        assertEquals(500.4, LiveTrip.next(ended, parked(1180, 500.4), road(1240, 500.6), null)!!.odoKm!!, 0.001)
    }

    @Test fun anUnknownStartStaysUnknown() {
        assertNull(start(null, road(1000, 500.0)).odoKm)
        assertNull(start(road(900, 499.0), road(1000, 500.0)).odoKm)
        assertNull(start(road(900, 499.0), road(1000, 500.0)).trip(road(1100, 501.0), "V", null))
        // Hours without a reading and many kilometres: there may have been another trip.
        assertNull(start(parked(1000, 500.0), road(20000, 530.0)).odoKm)
        assertEquals(500.0, start(parked(1000, 500.0), road(20000, 501.0)).odoKm!!, 0.001)
        // The history knows the trip in between.
        val after = start(parked(1000, 500.0), road(2000, 512.0), 510.0)
        assertEquals(510.0, after.odoKm!!, 0.001); assertNull(after.kwh)
        assertNull(after.trip(road(2100, 514.0), "V", null)!!.kwh)
    }

    @Test fun energyFromTheChargerIsNotCounted() {
        val charging = parked(1000, 500.0, 30.0, 60.0).copy(charging = true, plugged = true)
        assertEquals(32.0, start(charging, road(1060, 500.2, 32.0, 64.0)).kwh!!, 0.001)
        assertNull(start(charging, road(1900, 510.0, 32.0, 64.0)).kwh)
        // More in it than before is no consumption, and neither is a changed correction.
        val run = start(parked(1000, 500.0), road(1060, 500.2))
        assertNull(run.trip(road(1300, 503.0, 30.5), "V", null)!!.kwh)
        assertNull(run.trip(road(1300, 503.0, 28.0).copy(kwhCorrected = true), "V", null)!!.kwh)
    }
}
