package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RangeTipsTest {
    private val now = 1_800_000_000L
    private var next = now - 86400L

    /** [n] trips of [km] at [speed] km/h and [temp] °C that take [use] kWh/100 km. */
    private fun drives(n: Int, km: Double, speed: Double, temp: Double, use: Double, from: Long? = null) = List(n) {
        val start = from ?: next.also { next -= 6 * 3600 }
        TripGroup(listOf(Trip(vehicleId = "v", startTs = start, endTs = start + (km / speed * 3600).toLong(), distanceKm = km, kwh = km * use / 100, temp = temp)))
    }
    private fun tips(vararg d: List<TripGroup>) = RangeTips.of(d.toList().flatten(), Powertrain.ELECTRIC, 50.0, now)!!

    @Test fun coldTripsCostRange() {
        val t = tips(drives(10, 20.0, 60.0, 5.0, 20.0), drives(10, 20.0, 60.0, 15.0, 16.0)).tips.single()
        assertEquals(RangeTips.Kind.COLD, t.kind); assertEquals(1, t.band); assertEquals(20, t.trips)
        assertEquals(50.0 / 16 * 100 - 50.0 / 20 * 100, t.lessKm, 0.1)
    }

    @Test fun motorwayInWinterIsNotBlamedOnTheCold() {
        // In the cold only fast trips, in mild weather mostly slow ones: the fast ones take the same in both.
        val r = tips(drives(12, 50.0, 100.0, 5.0, 22.0), drives(6, 50.0, 100.0, 15.0, 22.0), drives(20, 50.0, 60.0, 15.0, 15.0))
        assertEquals(listOf(RangeTips.Kind.FAST), r.tips.map { it.kind })
    }

    @Test fun nothingToCompareIsNoTip() {
        val r = tips(drives(20, 50.0, 100.0, 5.0, 22.0), drives(20, 20.0, 60.0, 15.0, 15.0))
        assertTrue(r.tips.isEmpty()); assertTrue(r.collecting)
    }

    @Test fun noDifferenceNoTip() {
        val r = tips(drives(10, 20.0, 60.0, 5.0, 16.5), drives(10, 20.0, 60.0, 15.0, 16.0), drives(10, 20.0, 100.0, 15.0, 16.0), drives(20, 5.0, 60.0, 15.0, 16.0))
        assertTrue(r.tips.isEmpty()); assertFalse("enough trips, but nothing to tell", r.collecting)
        assertTrue("less in the cold is no tip", tips(drives(10, 20.0, 60.0, 5.0, 14.0), drives(10, 20.0, 60.0, 15.0, 16.0)).tips.isEmpty())
    }

    @Test fun oneLongTripDoesNotDecide() {
        // Same class, but only the longest trip took much.
        val r = tips(drives(9, 31.0, 60.0, 5.0, 16.0), drives(1, 300.0, 60.0, 5.0, 24.0), drives(10, 40.0, 60.0, 15.0, 16.0))
        assertTrue(r.tips.isEmpty()); assertFalse(r.collecting)
    }

    @Test fun shortTripsNeedMany() {
        val normal = drives(10, 20.0, 30.0, 15.0, 16.0)
        assertTrue(tips(normal, drives(9, 6.0, 30.0, 15.0, 24.0)).tips.isEmpty())
        assertTrue("many, but under 40 km", tips(normal, drives(12, 3.0, 30.0, 15.0, 24.0)).tips.isEmpty())
        assertEquals(RangeTips.Kind.SHORT, tips(normal, drives(10, 6.0, 30.0, 15.0, 24.0)).tips.single().kind)
    }

    @Test fun theBiggestComesFirst() {
        val r = tips(drives(10, 20.0, 60.0, 5.0, 18.0), drives(10, 20.0, 60.0, 15.0, 16.0), drives(10, 20.0, 100.0, 15.0, 22.0))
        assertEquals(listOf(RangeTips.Kind.FAST, RangeTips.Kind.COLD), r.tips.map { it.kind })
    }

    @Test fun onlyTheLastYearAndOnlyKnownTrips() {
        val mild = drives(10, 20.0, 60.0, 15.0, 16.0)
        assertTrue(tips(mild, drives(10, 20.0, 60.0, 5.0, 22.0, from = now - 366 * 86400L)).collecting)
        val open = drives(10, 20.0, 60.0, 5.0, 22.0).map { g -> TripGroup(g.trips.map { it.copy(kwh = null) }) }
        assertTrue(tips(mild, open).collecting)
        val without = drives(10, 20.0, 60.0, 5.0, 22.0).map { g -> TripGroup(g.trips.map { it.copy(temp = null) }) }
        assertTrue(tips(mild, without).collecting)
        assertNull("no battery size, no range", RangeTips.of(mild, Powertrain.ELECTRIC, null, now))
    }

    @Test fun onlyForAllElectricCars() {
        val d = drives(10, 20.0, 60.0, 5.0, 20.0) + drives(10, 20.0, 60.0, 15.0, 16.0)
        listOf(Powertrain.PLUGIN_HYBRID, Powertrain.COMBUSTION, null).forEach { assertNull(RangeTips.of(d, it, 50.0, now)) }
    }
}
