package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.domain.TripAltitude.Stop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TripAltitudeTest {
    // Invented points along one meridian, 0.01\u00b0 are about 1.1 km.
    private fun trip(n: Long, from: Double?, to: Double?, odo: Double, km: Double, a: Double? = null, b: Double? = null) = Trip(
        id = n, vehicleId = "v", startTs = n * 10_000, endTs = n * 10_000 + 1000, distanceKm = km, startOdo = odo, endOdo = odo + km,
        startLat = from, startLon = from?.let { 20.0 }, startAlt = a, endLat = to, endLon = to?.let { 20.0 }, endAlt = b,
    )
    private val one = trip(1, 10.0, 10.1, 100.0, 12.0)
    private val two = trip(2, 10.1, 10.3, 112.0, 25.0)
    private fun car(lat: Double = 10.3, odo: Double = 137.0, at: Long? = two.endTs + 300, alt: Double? = 42.0, moving: Boolean = false) =
        VehicleStatus(fetchedAt = two.endTs + 400, odometerKm = odo, latitude = lat, longitude = 20.0, altitude = alt, positionAt = at, moving = moving)
    private fun fill(vararg t: Trip, stops: List<Stop> = emptyList(), zero: Boolean = true) = TripAltitude.fill(t.toList(), t.toList(), stops, zero).map { it.startAlt to it.endAlt }

    @Test fun `the parked car tells the altitude of the newest end`() {
        fun stop(s: VehicleStatus) = TripAltitude.stop(s, listOf(one, two))
        assertEquals(Stop(137.0, 42.0, own = true), stop(car()))
        assertEquals(Stop(137.0, 42.0, own = false), stop(car(at = two.endTs + 5)))
        assertNull("driven on", stop(car(odo = 139.0)))
        assertNull("an old position", stop(car(at = two.endTs - 600)))
        assertNull("no time", stop(car(at = null)))
        assertNull("another place", stop(car(lat = 10.303)))
        assertNull("drives", stop(car(moving = true)))
        assertNull(stop(car(alt = null))); assertNull(stop(car(alt = 9000.0)))
        assertNull("no trip", TripAltitude.stop(car(), emptyList()))
    }

    @Test fun `a later position replaces the one sent with the end`() {
        val sent = Stop(137.0, 30.0, own = false); val own = Stop(137.0, 42.0, own = true)
        assertEquals(listOf(own), TripAltitude.add(listOf(sent), own))
        val l = listOf(own); assertSame(l, TripAltitude.add(l, sent)); assertSame(l, TripAltitude.add(l, own.copy(alt = 43.0)))
        assertEquals(l, TripAltitude.decode(TripAltitude.encode(l))); assertTrue(TripAltitude.decode("x;1;1|;|").isEmpty())
    }

    @Test fun `end and next start are one stop`() {
        assertEquals(listOf(null to 12.0, 12.0 to 42.0), fill(one, two, stops = listOf(Stop(112.0, 12.0, true), Stop(137.0, 42.0, true))))
        // Told by the next start.
        assertEquals(listOf(null to 9.0, 9.0 to null), fill(one, two.copy(startAlt = 9.0)))
        // Kilometres are missing between them, or the car was carried on.
        assertEquals(null to null, fill(one.copy(endAlt = 9.0), two.copy(startOdo = 115.0, startLat = 10.15))[1])
        assertEquals(null to null, fill(one.copy(endAlt = 9.0), two.copy(startLat = 10.15))[1])
        // What the history says stays.
        assertEquals(5.0, fill(one.copy(endAlt = 5.0), stops = listOf(Stop(112.0, 12.0, true)))[0].second!!, 0.0)
    }

    @Test fun `no altitude without a sure place`() {
        val stops = listOf(Stop(112.0, 12.0, true), Stop(137.0, 42.0, false))
        assertEquals(null to null, fill(one.copy(endLat = null, endLon = null), stops = stops)[0])
        // The end was put right: the position sent with it was the old one.
        assertNull(TripAltitude.fill(listOf(two.copy(endLat = 10.5)), listOf(two), stops, true)[0].endAlt)
        assertEquals(42.0, fill(two, stops = stops)[0].second!!, 0.0)
    }

    @Test fun `known places fill older trips`() {
        val back = trip(3, 10.3, 10.0002, 137.0, 40.0, b = 77.0)
        assertEquals(77.0, fill(one, two, back)[0].first!!, 0.0)
        assertNull("not the same place", fill(one, two, back.copy(endLat = 10.001))[0].first)
    }

    @Test fun `zero only from a car that knows others`() {
        assertEquals(null to null, fill(one.copy(startAlt = 0.0, endAlt = 0.0), zero = false)[0])
        assertEquals(0.0 to 0.0, fill(one.copy(startAlt = 0.0, endAlt = 0.0))[0])
        assertTrue(!TripAltitude.zeroCounts(listOf(one.copy(startAlt = 0.0)), false)); assertTrue(TripAltitude.zeroCounts(listOf(one.copy(startAlt = 3.0)), false)); assertTrue(TripAltitude.zeroCounts(emptyList(), true))
    }

    @Test fun `the way shows what is missing at its ends`() {
        val a = one.copy(startAlt = 3.0, endAlt = 12.0); val b = two.copy(startAlt = 12.0, endAlt = 42.0)
        assertEquals(listOf(3.0, 12.0, 42.0), TripAltitude.way(TripGroup(listOf(a, b)), false))
        assertEquals(listOf(3.0, 12.0, null), TripAltitude.way(TripGroup(listOf(a, b)), true))
        assertEquals(listOf(3.0, null), TripAltitude.way(TripGroup(listOf(a)), true))
        assertTrue(TripAltitude.way(TripGroup(listOf(one.copy(endAlt = 12.0), two)), false).isEmpty())
    }
}
