package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which trips count as one after a stop at a charger; times in minutes. */
class FastStopTest {
    private fun trip(from: Int, to: Int, cat: TripCategory = TripCategory.PRIVATE) = Trip(vehicleId = "V", startTs = from * 60L, endTs = to * 60L, distanceKm = 50.0, category = cat)
    private fun charge(from: Int, to: Int?, dc: Boolean? = true, unplugged: Int? = to) =
        Charge(vehicleId = "V", startTs = from * 60L, endTs = unplugged?.let { it * 60L }, chargeStartTs = from * 60L, chargeEndTs = to?.let { it * 60L }, dc = dc)

    /** Two trips with a pause of [pause] minutes; [setting] is the one in Settings. How many are shown? */
    private fun shown(pause: Int, setting: Int, vararg c: Charge, second: TripCategory = TripCategory.PRIVATE) =
        Stats.merge(listOf(trip(0, 100), trip(100 + pause, 200 + pause, second)), setting, c.toList()).size

    @Test fun aFastChargerDoesNotSplitATrip() {
        assertEquals(1, shown(46, 45, charge(102, 144)))
        for (setting in listOf(15, 30, 45)) assertEquals(1, shown(50, setting, charge(103, 145)))
        assertEquals(1, shown(120, 15, charge(103, 200)))
        // Without charging only the setting counts.
        assertEquals(2, shown(46, 45)); assertEquals(1, shown(45, 45))
    }

    @Test fun otherStopsDo() {
        // Two hours more after charging, or half an hour and a bit.
        assertEquals(2, shown(110, 15, charge(103, 130))); assertEquals(2, shown(60, 15, charge(103, 129))); assertEquals(1, shown(60, 15, charge(103, 130)))
        // Longer than two hours altogether.
        assertEquals(2, shown(121, 15, charge(103, 215)))
        // A slow charger, one of an unknown kind, another car, or a charge from before.
        assertEquals(2, shown(50, 15, charge(103, 145, dc = false))); assertEquals(2, shown(50, 15, charge(103, 145, dc = null)))
        assertEquals(2, shown(50, 15, charge(103, 145).copy(vehicleId = "W"))); assertEquals(2, shown(50, 15, charge(-60, -10)))
        assertEquals(2, shown(50, 15, charge(103, 145), second = TripCategory.BUSINESS))
        // Off is off.
        assertEquals(2, shown(5, 0, charge(101, 104))); assertEquals(2, shown(50, 0, charge(103, 145)))
    }

    @Test fun aLongerSettingAlsoCountsAfterCharging() {
        assertEquals(1, shown(100, 60, charge(103, 145))); assertEquals(2, shown(110, 60, charge(103, 145)))
    }

    @Test fun aChargeThatStillRunsEndsWithTheDrive() {
        assertEquals(1, shown(50, 15, charge(103, null)))
        // The cable tells when nobody saw the end of charging.
        assertEquals(1, shown(50, 15, charge(103, null, unplugged = 148)))
    }

    @Test fun anOldChargeWithoutAnEndIsNoStop() {
        assertEquals(2, shown(50, 15, charge(-500, null))); assertEquals(2, shown(50, 15, charge(80, null)))
        assertEquals(1, shown(50, 15, charge(95, null)))
    }

    @Test fun theStopKnowsHowLongItCharged() {
        val trips = listOf(trip(0, 100), trip(150, 200), trip(210, 300), trip(500, 600))
        val g = Stats.merge(trips, 15, listOf(charge(103, 145), charge(-90, -40), charge(301, 340)))
        assertEquals(listOf(3, 1), g.reversed().map { it.count })
        assertEquals(listOf(42 * 60L, null), g.last().fastSec); assertEquals(emptyList<Long?>(), g.first().fastSec)
    }

    @Test fun theDriveInTheCarFollowsTheSameRule() {
        fun parked(at: Int, charging: Boolean = false, mode: String? = null) = VehicleStatus(fetchedAt = at * 60L, odometerKm = 120.0, energyNowKwh = 20.0, soc = 40.0, ignition = "Stop", charging = charging, chargingMode = mode)
        fun road(at: Int, km: Double) = VehicleStatus(fetchedAt = at * 60L, odometerKm = km, energyNowKwh = 30.0, soc = 60.0, ignition = "StartUp", moving = true)
        /** Parked at 60, charging from 63 to 100, and on again at [on]. */
        fun parts(on: Int, setting: Int, mode: String? = "Quick", ended: Boolean = true): Int {
            var run = LiveTrip.next(null, parked(44).copy(odometerKm = 100.0), road(45, 101.0), null, setting)
            for (s in listOfNotNull(road(59, 119.9), parked(60), parked(63, true, mode), parked(99, true, mode), parked(100).takeIf { ended })) run = LiveTrip.next(run, null, s, null, setting)
            val last = if (ended) parked(on - 1) else parked(99, true, mode)
            if (ended) run = LiveTrip.next(run, null, last, null, setting)
            return LiveTrip.next(run, last, road(on, 120.5), null, setting)!!.before.size + 1
        }
        assertEquals(2, parts(110, 45)); assertEquals(2, parts(110, 15)); assertEquals(2, parts(130, 15))
        assertEquals(1, parts(132, 15)); assertEquals(2, parts(150, 60)); assertEquals(1, parts(182, 90))
        assertEquals(1, parts(110, 0)); assertEquals(1, parts(110, 15, mode = "Slow"))
        assertEquals(2, parts(125, 15, ended = false))
    }

    /** 100 km, a fast charger for [pause] minutes, 100 km, another one, and 10 km so far; a km takes a minute. */
    private fun twoStops(pause: Int, second: Int, setting: Int = 45, from: Int = -1): LiveTrip {
        var prev: VehicleStatus? = null; var run: LiveTrip? = null
        fun see(at: Int, km: Int, soc: Int, road: Boolean = false, charging: Boolean = false) {
            val s = VehicleStatus(fetchedAt = at * 60L, odometerKm = km.toDouble(), energyNowKwh = soc * 0.45, soc = soc.toDouble(), ignition = if (road) "StartUp" else "Stop", moving = road, charging = charging, chargingMode = if (charging) "Quick" else null)
            // Before [from] nobody looked at the car.
            if (at >= from) { run = LiveTrip.next(run, prev, s, null, setting); prev = s }
        }
        see(-1, 0, 80); for (m in 1..99 step 7) see(m, m, 80 - m / 2, road = true)
        see(100, 100, 30); see(102, 100, 31, charging = true); see(100 + pause - 3, 100, 80, charging = true); see(100 + pause - 1, 100, 80)
        val b = 100 + pause
        for (m in 1..99 step 7) see(b + m, 100 + m, 80 - m / 2, road = true)
        val e = b + 100
        see(e, 200, 30); see(e + 2, 200, 31, charging = true); see(e + second - 3, 200, 80, charging = true); see(e + second - 1, 200, 80)
        see(e + second + 10, 210, 75, road = true)
        return run!!
    }
    private fun VehicleStatus.live(run: LiveTrip) = run.trips(this, "V", null)!!
    private val here = VehicleStatus(fetchedAt = 400 * 60L, odometerKm = 210.0, energyNowKwh = 75 * 0.45, soc = 75.0, ignition = "StartUp", moving = true)
    private fun saved(from: Int, to: Int, km: Int, kwh: Double) = trip(from, to).copy(distanceKm = 100.0, startOdo = km.toDouble(), endOdo = km + 100.0, kwh = kwh)

    @Test fun twoFastChargersOnOneDrive() {
        val run = twoStops(46, 31)
        assertEquals(3, run.before.size + 1)
        assertEquals(210.0, here.live(run).sumOf { it.distanceKm }, 0.01)
        // What the list already has, counts as it stands there.
        val list = listOf(saved(0, 100, 0, 19.0), saved(146, 246, 100, 15.0))
        val whole = run.whole(here.live(run), list, 45, emptyList())
        assertEquals(list, whole.dropLast(1)); assertEquals(210.0, whole.sumOf { it.distanceKm }, 0.01)
        // The second one is not there yet.
        assertEquals(listOf(19.0, 22.5), run.whole(here.live(run), list.take(1), 45, emptyList()).dropLast(1).map { it.kwh })
    }

    @Test fun theListKnowsAStopTheCarDisplayMissed() {
        val run = twoStops(46, 31, from = 145)
        val parts = here.live(run); assertEquals(2, parts.size)
        val list = listOf(saved(0, 100, 0, 19.0), saved(146, 246, 100, 15.0))
        val stop = listOf(charge(102, 143))
        assertEquals(210.0, run.whole(parts, list, 45, stop).sumOf { it.distanceKm }, 0.01)
        assertEquals(210.0, run.whole(parts, list.take(1), 45, stop).sumOf { it.distanceKm }, 0.01)
        // Not a fast charger.
        assertEquals(110.0, run.whole(parts, list, 45, emptyList()).sumOf { it.distanceKm }, 0.01)
        // Some kilometres that the history does not have: as the list shows it, once it has the first part seen here.
        val gap = list[0].copy(distanceKm = 90.0, endOdo = 90.0)
        assertEquals(200.0, run.whole(parts, listOf(gap, list[1]), 45, stop).sumOf { it.distanceKm }, 0.01)
        assertEquals(110.0, run.whole(parts, listOf(gap), 45, stop).sumOf { it.distanceKm }, 0.01)
    }

    /** After an update on the road: the older version ended the drive at the first charger and did not note when it left there. */
    @Test fun aDriveThatAnOlderVersionSawBeginIsWhole() {
        val run = twoStops(46, 31, from = 145).let { r -> r.copy(left = null, before = r.before.map { it.copy(left = null) }) }
        val parts = here.live(run); val stop = listOf(charge(102, 143))
        val list = listOf(saved(0, 100, 0, 19.0), saved(146, 246, 100, 15.0).copy(kwhEstimated = true))
        val whole = run.whole(parts, list, 45, stop)
        assertEquals(list, whole.dropLast(1)); assertEquals(210.0, whole.sumOf { it.distanceKm }, 0.01)
        // The part under way is in the list too, and one that only moved the car at the charger.
        val moved = trip(144, 145).copy(distanceKm = 0.1, startOdo = 100.0, endOdo = 100.1, kwh = 0.0)
        val all = run.whole(parts, list + moved + trip(277, 287).copy(distanceKm = 9.0, startOdo = 200.0, endOdo = 209.0), 45, stop)
        assertEquals(210.1, all.sumOf { it.distanceKm }, 0.01)
        // Before the list has the part, only what was seen counts.
        assertEquals(110.0, run.whole(parts, list.take(1), 45, stop).sumOf { it.distanceKm }, 0.01)
    }

    @Test fun aNightInBetweenIsANewDrive() {
        // The car last reported right after it was parked in the evening.
        val parked = VehicleStatus(fetchedAt = 101 * 60L, odometerKm = 100.0, energyNowKwh = 30.0, soc = 66.0, ignition = "Stop")
        val road = parked.copy(fetchedAt = 700 * 60L, odometerKm = 103.0, ignition = "StartUp", moving = true)
        val run = LiveTrip.next(null, parked, road, null, 45)!!
        assertEquals(3.0, run.whole(road.live(run), listOf(saved(0, 100, 0, 19.0)), 45, emptyList()).sumOf { it.distanceKm }, 0.01)
    }
}
