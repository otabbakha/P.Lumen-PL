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

    /** Drives from 500 km and 30 kWh to 520 km and 27 kWh, and parks at 2200 s. */
    private fun first(): LiveTrip {
        var run = start(parked(1000, 500.0), road(1060, 500.2))
        run = LiveTrip.next(run, null, road(2140, 520.0, 27.1, 54.5), null, 30)!!
        return LiveTrip.next(run, null, parked(2200, 520.0, 27.0, 54.0), null, 30)!!
    }

    @Test fun aShortChargingStopDoesNotStartANewDrive() {
        val charging = parked(3000, 520.0, 35.0, 70.0).copy(charging = true, plugged = true)
        val stop = LiveTrip.next(first(), null, charging, null, 30)!!
        assertFalse(stop.running(3000))
        // The history already knows the first part, and the one under way with its latest mileage.
        val run = LiveTrip.next(stop, charging, road(3300, 520.5, 36.0, 72.0), 520.5, 30)!!
        val s = road(4200, 540.0, 32.0, 64.0)
        val parts = run.trips(s, "V", null)!!
        assertEquals(listOf(20.0, 20.0), parts.map { it.distanceKm })
        assertEquals(listOf(3.0, 4.0), parts.map { it.kwh!! })
        assertEquals(listOf(1000L, 3000L), parts.map { it.startTs }); assertEquals(2200L, parts[0].endTs)
        // Saved and read again it is the same, and so for cars that go by the battery level.
        val json = app.plumen.core.AppJson.encodeToString(LiveTrip.serializer(), run)
        assertEquals(run, app.plumen.core.AppJson.decodeFromString(LiveTrip.serializer(), json))
        assertEquals(listOf(3.0, 4.0), run.trips(s, "V", 50.0)!!.map { it.kwh!! })
        // A third part.
        val again = LiveTrip.next(run.copy(last = run.last!!.copy(odoKm = 540.0, kwh = 32.0)), null, parked(4260, 540.0, 32.0, 64.0), null, 30)!!
        val third = LiveTrip.next(again, parked(4260, 540.0, 32.0, 64.0), road(4800, 541.0, 31.8, 63.6), null, 30)!!
        assertEquals(41.0, third.trips(road(4800, 541.0, 31.8, 63.6), "V", null)!!.sumOf { it.distanceKm }, 0.001)
    }

    @Test fun theAverageSpeedCountsOnlyTheTimeOnTheRoad() {
        // The reading before is an hour old: the drive began a minute before the first one on the road, which is 1 km on.
        val run = start(parked(1000, 500.0), road(4600, 501.0))
        fun at(s: Long, km: Double, r: LiveTrip = run) = r.kmh(r.trips(road(s, km), "V", null)!!)
        assertEquals(90.0, at(4540 + 1200, 530.0)!!, 0.01)
        // Too short in way or time.
        assertNull(at(4540 + 1200, 504.9)); assertNull(at(4540 + 299, 506.0))
        // 20 km in 20 minutes, a stop at a charger, 20 km in 10 minutes: the stop does not count.
        val stop = parked(3000, 520.0, 35.0, 70.0).copy(charging = true, plugged = true)
        val on = LiveTrip.next(LiveTrip.next(first(), null, stop, null, 30)!!, stop, road(3300, 521.0, 36.0, 72.0), null, 30)!!
        assertEquals(3240L, on.left)
        val parts = on.trips(road(3840, 540.0), "V", null)!!
        val first = parts[0].endTs - on.before[0].left!!
        assertEquals(40.0 / ((first + 600) / 3600.0), on.kmh(parts)!!, 0.01)
        // The first part as the history has it: its own times.
        assertEquals(40.0 / (1500 / 3600.0), on.kmh(listOf(parts[0].copy(id = 7, startTs = 1300, endTs = 2200), parts[1]))!!, 0.01)
        // When a part began is not known.
        assertNull(on.copy(left = null).kmh(parts)); assertNull(on.copy(before = on.before.map { it.copy(left = null) }).kmh(parts))
    }

    @Test fun aLongStopStartsANewDrive() {
        val wait = parked(4060, 520.0, 27.0, 54.0)
        assertEquals(1, LiveTrip.next(first(), parked(3940, 520.0, 27.0, 54.0), road(4000, 520.1, 27.0, 54.0), null, 30)!!.before.size)
        assertTrue(LiveTrip.next(first(), wait, road(4120, 520.1, 27.0, 54.0), null, 30)!!.before.isEmpty())
        // As the user has it set, also never.
        assertTrue(LiveTrip.next(first(), parked(2800, 520.0), road(3200, 520.1), null, 15)!!.before.isEmpty())
        assertTrue(LiveTrip.next(first(), parked(2260, 520.0), road(2320, 520.1), null, 0)!!.before.isEmpty())
        // Parked over night without a reading in between.
        assertTrue(LiveTrip.next(first(), parked(2200, 520.0), road(40000, 520.5), null, 30)!!.before.isEmpty())
    }

    @Test fun energyFromTheChargerIsNotTheEndOfAPart() {
        var run = start(parked(1000, 500.0), road(1060, 500.2))
        run = LiveTrip.next(run, null, road(2140, 520.0, 27.0, 54.0), null, 30)!!
        val late = parked(2600, 520.0, 31.0, 62.0).copy(charging = true, plugged = true)
        run = LiveTrip.next(run, null, late, null, 30)!!
        run = LiveTrip.next(run, late, road(3000, 520.3, 34.0, 68.0), null, 30)!!
        val first = run.trips(road(3000, 520.3, 34.0, 68.0), "V", null)!!.first()
        assertEquals(3.0, first.kwh!!, 0.001); assertEquals(2140L, first.endTs)
    }

    @Test fun withoutSignalTheDriveGoesOn() {
        // 25 minutes without a reading, always on the road: nothing is lost.
        val run = LiveTrip.next(start(parked(1000, 500.0), road(1060, 501.0, 29.8, 59.6)), null, road(1120, 502.0, 29.6, 59.2), null, 30)!!
        val on = LiveTrip.next(run, road(1120, 502.0, 29.6, 59.2), road(2620, 527.0, 25.0, 50.0), null, 30)!!
        val parts = on.trips(road(2620, 527.0, 25.0, 50.0), "V", null)!!
        assertEquals(27.0, parts.sumOf { it.distanceKm }, 0.001); assertEquals(5.0, parts.sumOf { it.kwh!! }, 0.001)
    }
}
