package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MyPlacesTest {
    private fun place(id: String, kind: PlaceKind, name: String = "") = MyPlace(id, kind, name, "Street 1", "12345 Town", 48.1, 11.5)

    @Test fun homeAndWorkStayOneEachAndComeFirst() {
        var list = emptyList<MyPlace>()
        list = MyPlaces.put(list, place("a", PlaceKind.CUSTOM, "Gym"))
        list = MyPlaces.put(list, place("w", PlaceKind.WORK))
        list = MyPlaces.put(list, place("h", PlaceKind.HOME))
        list = MyPlaces.put(list, place("h2", PlaceKind.HOME))
        assertEquals(listOf(PlaceKind.HOME, PlaceKind.WORK, PlaceKind.CUSTOM), list.map { it.kind })
        assertEquals("h2", list.first().id)
    }

    @Test fun saveReplacesSameIdAndRemoveDeletes() {
        var list = MyPlaces.put(emptyList(), place("a", PlaceKind.CUSTOM, "Gym"))
        list = MyPlaces.put(list, place("a", PlaceKind.CUSTOM, "Fitness"))
        assertEquals(listOf("Fitness"), list.map { it.name })
        assertTrue(MyPlaces.remove(list, "a").isEmpty())
    }

    @Test fun encodeDecodeRoundTripAndBadJson() {
        val list = listOf(place("h", PlaceKind.HOME), place("a", PlaceKind.CUSTOM, "Gym"))
        assertEquals(list, MyPlaces.decode(MyPlaces.encode(list)))
        assertTrue(MyPlaces.decode("not json").isEmpty())
        assertTrue(MyPlaces.decode(null).isEmpty())
    }

    @Test fun atHomeWithin200Metres() {
        val home = place("h", PlaceKind.HOME)
        assertEquals(true, MyPlaces.atHome(home, 48.1, 11.5))
        assertEquals(true, MyPlaces.atHome(home, 48.1015, 11.5))   // about 170 m north
        assertEquals(false, MyPlaces.atHome(home, 48.1025, 11.5))  // about 280 m north
        assertEquals(null, MyPlaces.atHome(null, 48.1, 11.5))
        assertEquals(null, MyPlaces.atHome(home, null, null))
    }

    @Test fun priceSourceFollowsPlaceAndKind() {
        assertEquals(MyPlaces.Source.DC, MyPlaces.priceSource(true, true))
        assertEquals(MyPlaces.Source.DC, MyPlaces.priceSource(true, false))
        assertEquals(MyPlaces.Source.AC_ROAD, MyPlaces.priceSource(false, false))
        assertEquals(MyPlaces.Source.AC_ROAD, MyPlaces.priceSource(null, false))
        assertEquals(MyPlaces.Source.HOME, MyPlaces.priceSource(false, true))
        // Without Home (or position) everything stays as before: home price for AC.
        assertEquals(MyPlaces.Source.HOME, MyPlaces.priceSource(null, null))
    }
}
