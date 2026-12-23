package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEnergyTest {
    private val day = 86400L
    private val since = 400 * day
    private val energy = TripEnergy(38.0, since)
    private fun trip(d: Int, kwh: Double?, estimated: Boolean = true, from: Double? = 60.0, to: Double? = 50.0) =
        Trip(id = d.toLong(), vehicleId = "v", startTs = since + d * day, endTs = since + d * day + 1800, distanceKm = 20.0, kwh = kwh, kwhEstimated = estimated, startSoc = from, endSoc = to, temp = 5.0)
    private fun one(t: Trip) = energy.comparable(listOf(t)).single().kwh

    @Test fun oldEstimatesAreWorkedOutAgain() {
        // 10 % of 45 kWh were noted; the battery really holds 38.
        assertEquals(3.8, one(trip(-10, 4.5))!!, 1e-9)
        // Levels the user typed in, and a trip from another log, which never says that it is an estimate.
        assertEquals(3.8, one(trip(-10, 4.5).copy(socEntry = 1))!!, 1e-9)
        assertEquals(3.8, one(trip(-10, 4.6, estimated = false).copy(source = "live"))!!, 1e-9)
    }

    @Test fun withoutBothLevelsTheOldValueDoesNotCount() {
        assertNull(one(trip(-10, 4.5, to = null)))
        assertNull(one(trip(-10, 4.5, from = null, to = null)))
        // Four such trips at 22.5 kWh/100 km next to four measured ones at 18: only those count.
        val trips = (1..4).map { trip(-it, 4.5, from = null) } + (5..8).map { trip(-it, 3.6, estimated = false) }
        assertEquals(18.0, Stats.versusOwn(energy.comparable(trips), since, 18.0, 5.0, fuel = false)!!.average, 1e-9)
        assertNull(Stats.versusOwn(energy.comparable(trips.take(4)), since, 18.0, 5.0, fuel = false))
        // Estimates never judge a measured value, also not the ones saved as they were.
        assertNull(Stats.versusOwn(trips.take(4), since, 18.0, 5.0, fuel = false))
    }

    @Test fun measuredAndNewValuesStay() {
        assertEquals(4.5, one(trip(-10, 4.5, estimated = false))!!, 1e-9)
        assertEquals(3.9, one(trip(2, 3.9, to = null))!!, 1e-9)
        val old = trip(-10, 4.5)
        assertEquals(old, TripEnergy(45.0, 0).comparable(listOf(old)).single())
    }

    @Test fun onlyDifferentKindsAreMixed() {
        assertFalse(energy.mixed(listOf(trip(-10, 4.5), trip(-9, 4.5))))
        assertFalse(energy.mixed(listOf(trip(2, 3.8), trip(-9, 3.8, estimated = false), trip(-8, null, estimated = false))))
        assertTrue(energy.mixed(listOf(trip(-10, 4.5), trip(2, 3.8))))
        assertTrue(energy.mixed(listOf(trip(-10, 4.5), trip(-9, 3.8, estimated = false))))
    }
}
