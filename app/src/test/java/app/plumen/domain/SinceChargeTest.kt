package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Test

class SinceChargeTest {
    private val charge = Charge(id = 1, vehicleId = "v", startTs = 1000, endTs = 2000, socStart = 40.0, socEnd = 90.0, odometerKm = 58_900.0)
    private val trips = listOf(Trip(vehicleId = "v", startTs = 3000, endTs = 4000, distanceKm = 0.8))

    @Test fun mileageCountsTripsThatAreMissing() {
        assertEquals(92.4, Stats.sinceLastCharge(trips, listOf(charge), 60.0, 46.0, 58_992.4).drivenKm, 1e-9)
        assertEquals(92.4, Stats.cycles(trips, listOf(charge), 60.0, 46.0, 9000, 58_992.4).first().drivenKm, 1e-9)
    }

    @Test fun withoutAMileageTheTripsCount() {
        assertEquals(0.8, Stats.sinceLastCharge(trips, listOf(charge), 60.0, 46.0, null).drivenKm, 1e-9)
        assertEquals(0.8, Stats.sinceLastCharge(trips, listOf(charge.copy(odometerKm = null)), 60.0, 46.0, 58_992.4).drivenKm, 1e-9)
    }

    /** Imported trips from before the first recorded charge are not one battery charge. */
    @Test fun withoutAChargeNothingIsCounted() {
        val old = listOf(Trip(vehicleId = "v", startTs = 100, endTs = 200, distanceKm = 300.0, kwh = 50.0), Trip(vehicleId = "v", startTs = 500, endTs = 700, distanceKm = 200.0, kwh = 30.0))
        assertEquals(SinceLastCharge(null, 0.0, null, null, null), Stats.sinceLastCharge(old, emptyList(), 60.0, 46.0, 58_992.4))
        // Then only what comes after it.
        val s = Stats.sinceLastCharge(old + trips, listOf(charge.copy(odometerKm = null)), 60.0, 46.0, 58_992.4)
        assertEquals(charge.id, s.charge?.id); assertEquals(0.8, s.drivenKm, 1e-9); assertEquals(30.0, s.socUsed!!, 1e-9)
    }

    @Test fun startsAnewOnlyWhenItReallyCharged() {
        val plugged = charge.copy(id = 2, startTs = 5000, endTs = null, socStart = 60.0, socEnd = 60.0, odometerKm = 58_992.4)
        assertEquals(92.4, Stats.sinceLastCharge(trips, listOf(charge, plugged), 60.0, 46.0, 58_992.4).drivenKm, 1e-9)
        assertEquals(0.0, Stats.sinceLastCharge(trips, listOf(charge, plugged.copy(socEnd = 61.0)), 61.0, 46.0, 58_992.4).drivenKm, 1e-9)
        // The same for the list of cycles.
        val done = plugged.copy(endTs = 6000)
        assertEquals(1, Stats.cycles(trips, listOf(charge, done), 60.0, 46.0, 9000, 58_992.4).size)
        assertEquals(2, Stats.cycles(trips, listOf(charge, done.copy(socEnd = 61.0)), 61.0, 46.0, 9000, 58_992.4).size)
    }

    /** 75 km with 14.4 kWh by the trips, 32 % off the battery; at rest it seems to hold only 35.3 kWh. */
    private val full = charge.copy(socEnd = 80.0, odometerKm = 1000.0)
    private val drive = listOf(
        Trip(vehicleId = "v", startTs = 3000, endTs = 4000, distanceKm = 36.0, kwh = 6.5, startSoc = 80.0),
        Trip(vehicleId = "v", startTs = 5000, endTs = 6000, distanceKm = 39.0, kwh = 7.9, endSoc = 48.0),
    )

    @Test fun sinceTheChargeSaysTheSameAsTheTrips() {
        val s = Stats.sinceLastCharge(drive, listOf(full), 48.0, 35.3, 1075.0)
        assertEquals(19.2, s.kwhPer100!!, 1e-9); assertEquals(14.4, s.kwhUsed!!, 1e-9); assertEquals(false, s.rough)
        assertEquals(19.2, TripGroup(drive).kwhPer100!!, 1e-9)
        val c = Stats.cycles(drive, listOf(full), 48.0, 35.3, 9000, 1075.0).single()
        assertEquals(19.2, c.kwhPer100!!, 1e-9); assertEquals(false, c.rough)
    }

    @Test fun roughWhenATripIsNotMeasuredOrMissing() {
        val byLevel = 32 * 0.353 / 75 * 100
        for (t in listOf(drive.map { if (it.endSoc != null) it.copy(kwh = null) else it }, drive.map { it.copy(kwhEstimated = true) }, drive.map { it.copy(source = "live") }, drive.take(1))) {
            val s = Stats.sinceLastCharge(t, listOf(full), 48.0, 35.3, 1075.0)
            assertEquals(byLevel, s.kwhPer100!!, 1e-9); assertEquals(true, s.rough)
            val c = Stats.cycles(t, listOf(full), 48.0, 35.3, 9000, 1075.0).single()
            assertEquals(true, c.rough); assertEquals(null, c.estimateKm)
        }
        // A few kilometres missing in the history do not matter.
        assertEquals(19.2, Stats.sinceLastCharge(drive, listOf(full), 48.0, 35.3, 1078.0).kwhPer100!!, 1e-9)
    }

    @Test fun rangeUsesOneKindOfEnergy() {
        // 32 % for 75 km: a full battery lasts 234 km, whatever it seems to hold at rest.
        assertEquals(45.0, Stats.tripPackKwh(drive, 9000, 35.3)!!, 1e-9)
        assertEquals(75.0 / 0.32, Stats.ownRange(drive, 100.0, 35.3, null, 9000)!!.first, 1e-6)
        // Not enough measured trips with levels: as before.
        val few = drive.map { it.copy(startSoc = null, endSoc = null) }
        assertEquals(null, Stats.tripPackKwh(few, 9000, 35.3))
        assertEquals(35.3 / 19.2 * 100, Stats.ownRange(few, 100.0, 35.3, null, 9000)!!.first, 1e-6)
        // A trip without a value spoils the whole stretch between two readings.
        assertEquals(null, Stats.tripPackKwh(listOf(drive[0].copy(kwh = null), drive[1]), 9000, 35.3))
    }

    @Test fun movingTheCarDoesNotSpoilTheMeasuredValue() {
        val moved = drive + Trip(vehicleId = "v", startTs = 7000, endTs = 7060, distanceKm = 0.2)
        val s = Stats.sinceLastCharge(moved, listOf(full), 48.0, 35.3, 1075.2)
        assertEquals(19.2, s.kwhPer100!!, 1e-9); assertEquals(false, s.rough)
        // Too much of the way without a value.
        assertEquals(true, Stats.sinceLastCharge(drive + moved.last().copy(distanceKm = 8.0), listOf(full), 48.0, 35.3, 1083.0).rough)
    }

    @Test fun aStretchOverAChargeIsNoBatterySize() {
        // Short trips without levels hide the charge: 80 % before it, 60 % at the end, 20 kWh used.
        val over = listOf(
            Trip(vehicleId = "v", startTs = 100, endTs = 200, distanceKm = 50.0, kwh = 9.0, startSoc = 80.0),
            Trip(vehicleId = "v", startTs = 300, endTs = 310, distanceKm = 0.5, kwh = 0.1),
            Trip(vehicleId = "v", startTs = 900, endTs = 990, distanceKm = 60.0, kwh = 10.9, endSoc = 60.0),
        )
        assertEquals(45.0, Stats.tripPackKwh(over + drive, 9000, 35.3)!!, 1e-9)
    }

    private val day = 86400L
    private val since = 400 * day
    /** [n] earlier trips of 20 km at [temp] with [per100], the last one [daysAgo] days before the charge. */
    private fun earlier(n: Int, temp: Double?, per100: Double, daysAgo: Int = 60) =
        (0 until n).map { Trip(vehicleId = "v", startTs = since - (daysAgo + it) * day, endTs = since - (daysAgo + it) * day + 1800, distanceKm = 20.0, kwh = per100 / 5, temp = temp) }
    private fun now(temp: Double) = Trip(vehicleId = "v", startTs = since + 60, endTs = since + 1800, distanceKm = 30.0, kwh = 5.0, temp = temp)
    private fun versus(trips: List<Trip>, per100: Double, outside: Double? = null) = Stats.versusOwn(trips, since, per100, outside, fuel = false)

    @Test fun comparedAtTheSameTemperature() {
        val trips = earlier(4, 5.0, 20.0) + earlier(4, 22.0, 13.0) + now(8.0)
        val v = versus(trips, 18.0)!!
        assertEquals(20.0, v.average, 1e-9); assertEquals(-10.0, v.pct, 1e-9); assertEquals(true, v.sameTemperature); assertEquals(-1, v.verdict)
        assertEquals(1, versus(trips, 21.0)!!.verdict); assertEquals(0, versus(trips, 20.5)!!.verdict)
        // No trip with a temperature since the charge: the one outside now.
        assertEquals(13.0, versus(trips.dropLast(1), 13.0, outside = 25.0)!!.average, 1e-9)
    }

    @Test fun otherwiseWithTheThirtyDaysBefore() {
        val trips = earlier(4, 5.0, 20.0, daysAgo = 10) + earlier(4, 5.0, 30.0, daysAgo = 60) + earlier(2, 25.0, 13.0, daysAgo = 90) + now(25.0)
        val v = versus(trips, 20.0)!!
        assertEquals(20.0, v.average, 1e-9); assertEquals(false, v.sameTemperature)
        assertEquals(null, versus(earlier(4, 5.0, 20.0, daysAgo = 60) + now(25.0), 20.0))
        assertEquals(null, versus(listOf(now(25.0)), 20.0))
    }
}
