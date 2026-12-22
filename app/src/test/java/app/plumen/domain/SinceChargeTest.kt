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

    @Test fun startsAnewOnlyWhenItReallyCharged() {
        val plugged = charge.copy(id = 2, startTs = 5000, endTs = null, socStart = 60.0, socEnd = 60.0, odometerKm = 58_992.4)
        assertEquals(92.4, Stats.sinceLastCharge(trips, listOf(charge, plugged), 60.0, 46.0, 58_992.4).drivenKm, 1e-9)
        assertEquals(0.0, Stats.sinceLastCharge(trips, listOf(charge, plugged.copy(socEnd = 61.0)), 61.0, 46.0, 58_992.4).drivenKm, 1e-9)
        // The same for the list of cycles.
        val done = plugged.copy(endTs = 6000)
        assertEquals(1, Stats.cycles(trips, listOf(charge, done), 60.0, 46.0, 9000, 58_992.4).size)
        assertEquals(2, Stats.cycles(trips, listOf(charge, done.copy(socEnd = 61.0)), 61.0, 46.0, 9000, 58_992.4).size)
    }

    private val day = 86400L
    private val since = 400 * day
    /** [n] earlier trips of 20 km at [temp] with [per100], the last one [daysAgo] days before the charge. */
    private fun earlier(n: Int, temp: Double?, per100: Double, daysAgo: Int = 60) =
        (0 until n).map { Trip(vehicleId = "v", startTs = since - (daysAgo + it) * day, endTs = since - (daysAgo + it) * day + 1800, distanceKm = 20.0, kwh = per100 / 5, temp = temp) }
    private fun now(temp: Double) = Trip(vehicleId = "v", startTs = since + 60, endTs = since + 1800, distanceKm = 30.0, kwh = 5.0, temp = temp)
    private fun versus(trips: List<Trip>, per100: Double, outside: Double? = null, cap: Double? = null) = Stats.versusOwn(trips, since, per100, outside, fuel = false, capacityKwh = cap)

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

    @Test fun oldEstimatesUseTheBatterySizeOfToday() {
        // 10 % of 45 kWh were noted; the battery really holds 38.
        val trips = earlier(4, 5.0, 22.5).map { it.copy(kwhEstimated = true, startSoc = 60.0, endSoc = 50.0) } + now(5.0)
        assertEquals(19.0, versus(trips, 19.0, cap = 38.0)!!.average, 1e-9)
    }
}
