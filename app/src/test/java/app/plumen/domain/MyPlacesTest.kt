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
}
