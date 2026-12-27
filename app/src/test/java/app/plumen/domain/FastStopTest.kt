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
}
