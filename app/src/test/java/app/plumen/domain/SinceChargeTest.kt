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
}
