package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.domain.DayPlan.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayPlanTest {
    // Invented points; 0.001° of latitude are about 111 m.
    private val a = Point(10.0, 20.0)
    private val b = Point(10.05, 20.0)
    private fun trip(start: Point?, end: Point?) =
        Trip(vehicleId = "v", startTs = 0, endTs = 60, distanceKm = 1.0, startLat = start?.lat, startLon = start?.lon, endLat = end?.lat, endLon = end?.lon)

    @Test fun aChainHasOneStationMoreThanParts() {
        assertEquals(listOf(a, b, a), DayPlan.stations(TripGroup(listOf(trip(a, b), trip(b, a)))))
        assertEquals(listOf(a, null), DayPlan.stations(TripGroup(listOf(trip(a, null)))))
    }

    @Test fun legsLeadFromPlaceToPlace() {
        val c = Point(10.1, 20.0)
        val stops = listOf(a, b, c)
        // Moved onto the places of the day.
        assertEquals(listOf(DayPlan.Leg(a, b, 1.0), DayPlan.Leg(b, c, 1.0)), DayPlan.legs(TripGroup(listOf(trip(Point(10.0002, 20.0), b), trip(b, c))), stops))
        // Back where it started, or the destination is not known: nothing to draw.
        assertEquals(emptyList<DayPlan.Leg>(), DayPlan.legs(TripGroup(listOf(trip(a, Point(10.0003, 20.0)))), stops))
        assertEquals(emptyList<DayPlan.Leg>(), DayPlan.legs(TripGroup(listOf(trip(a, null))), stops))
        // Past an unknown place nobody knows how far it was.
        assertEquals(listOf(DayPlan.Leg(a, c, null)), DayPlan.legs(TripGroup(listOf(trip(a, null), trip(null, c))), stops))
    }

    @Test fun nearPositionsAreOnePlace() {
        val nearA = Point(10.001, 20.0)
        val stops = DayPlan.stops(listOf(a, b, nearA, Point(10.002, 20.0)))
        assertEquals(listOf(a, b, Point(10.002, 20.0)), stops)
        assertEquals(a, DayPlan.stopOf(Point(10.0001, 20.0), stops))
        assertEquals(Point(11.0, 20.0), DayPlan.stopOf(Point(11.0, 20.0), stops))
    }

    @Test fun inOneTownTheStreetIsEnough() {
        assertEquals(listOf("Road 1", "Road 2"), DayPlan.shortNames(listOf("Town, Road 1", "Town, Road 2")))
        assertEquals(listOf("Town", "Road 2", null), DayPlan.shortNames(listOf("Town", "Town, Road 2", null)))
        val two = listOf("Town, Road 1", "Village, Road 1")
        assertEquals(two, DayPlan.shortNames(two))
        // Beside a saved place (null here) the town stays.
        assertEquals(listOf(null, "Town, Road 1"), DayPlan.shortNames(listOf(null, "Town, Road 1")))
    }

    @Test fun theNearestSavedPlaceWithinReachGivesTheName() {
        val home = MyPlace("1", PlaceKind.HOME, lat = 10.0, lon = 20.0)
        val shop = MyPlace("2", PlaceKind.CUSTOM, name = "Shop", lat = 10.0015, lon = 20.0)
        assertEquals(home, MyPlaces.near(listOf(shop, home), 10.0005, 20.0))
        assertEquals(shop, MyPlaces.near(listOf(home, shop), 10.0012, 20.0))
        assertNull(MyPlaces.near(listOf(home, shop), 10.01, 20.0))
        assertNull(MyPlaces.near(emptyList(), 10.0, 20.0))
    }
}
