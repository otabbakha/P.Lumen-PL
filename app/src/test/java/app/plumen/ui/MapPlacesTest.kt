package app.plumen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** All places are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class MapPlacesTest {
    private fun place(name: String?, cls: String, sub: String = cls) = MapPlace(name, cls, sub, 50.0, 10.0, 420L)

    @Test fun `every place has its kind`() {
        assertEquals(PlaceSort.SUPERMARKET, place("A", "grocery", "supermarket").sort); assertEquals(PlaceSort.WORSHIP, place("A", "place_of_worship", "christian").sort)
        assertEquals(PlaceSort.STOP, place("A", "railway", "tram_stop").sort); assertEquals(PlaceSort.STATION, place("A", "railway", "station").sort)
        assertEquals(PlaceSort.CLINIC, place("A", "hospital", "clinic").sort); assertNull(place("A", "office", "lawyer").sort)
    }

    @Test fun `names that stay private`() {
        assertNull(place("Dr. Example", "doctors").shown); assertNull(place("Example Dental", "dentist").shown)
        assertNull(place("Klinik für Psychiatrie", "hospital").shown); assertNull(place("Centre de désintoxication", "hospital", "clinic").shown)
        assertEquals("City Hospital", place(" City Hospital ", "hospital").shown); assertEquals("Example Museum", place("Example Museum", "museum").shown); assertNull(place(" ", "parking").shown)
    }

    @Test fun `the number in OpenStreetMap`() {
        assertEquals(listOf("N42"), Places.osmIds(420)); assertEquals(listOf("N42", "W42"), Places.osmIds(421)); assertEquals(listOf("W42"), Places.osmIds(422))
        assertEquals(listOf("R42"), Places.osmIds(424)); assertEquals(emptyList<String>(), Places.osmIds(null)); assertEquals(emptyList<String>(), Places.osmIds(429))
    }

    @Test fun `only the answer for the same place counts`() {
        fun one(name: String, lat: Double) = """{"lat":"$lat","lon":"10.0","name":"$name","address":{"road":"Example Street","house_number":"4a"},"extratags":{"opening_hours":"Mo-Sa 08:00-20:00","phone":"+00 1; +00 2","website":"https://www.example.com/shop"}}"""
        val p = place("Example Market", "grocery", "supermarket")
        assertEquals(PlaceDetails("Example Street 4a", "Mo-Sa 08:00-20:00", "+00 1", "https://www.example.com/shop"), Places.parseDetails("[${one("Other", 50.0)},${one("example market", 50.0005)}]", p))
        assertNull("another name", Places.parseDetails(one("Other", 50.0), p)); assertNull("far away", Places.parseDetails(one("Example Market", 50.1), p)); assertNull(Places.parseDetails("no", p))
        assertEquals(PlaceDetails(), Places.parseDetails("""{"lat":"50.0","lon":"10.0","name":"Example Market","extratags":{"website":"javascript:x"}}""", p))
    }

    @Test fun tilesOnlyFromTheMapService() {
        assertEquals("https://tiles.openfreemap.org/planet/1/{z}/{x}/{y}.pbf", Places.tileAddress("""{"tiles":["https://tiles.openfreemap.org/planet/1/{z}/{x}/{y}.pbf"]}"""))
        assertNull(Places.tileAddress("""{"tiles":["https://example.org/{z}/{x}/{y}.pbf"]}""")); assertNull(Places.tileAddress("<html>"))
    }
}
