package app.plumen.ui

import androidx.compose.ui.unit.IntSize
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class VectorMapTest {
    private val style = File("src/main/assets/map_style.json").readText()
    private val colors = File("src/main/assets/map_colors.json").readText()
    private val city = File("src/main/assets/map_city.json").readText()

    @Test fun everyColourOfTheStyleIsThereInBothThemes() {
        val both = listOf(false, true).map { mapStyle(style, colors, it) }
        both.forEach { assertFalse(it.contains("\"@")) }
        assertTrue(both[0] != both[1])
        val themes = Json.parseToJsonElement(colors).jsonObject
        assertEquals(themes.getValue("light").jsonObject.keys, themes.getValue("dark").jsonObject.keys)
        themes.values.flatMap { it.jsonObject.values }.forEach { assertTrue(it.jsonPrimitive.content.matches(Regex("#[0-9A-F]{6}"))) }
    }

    @Test fun edgesHaveTheColourOfTheGround() {
        val themes = Json.parseToJsonElement(colors).jsonObject
        for (dark in listOf(false, true)) {
            val land = themes.getValue(if (dark) "dark" else "light").jsonObject.getValue("land").jsonPrimitive.content
            assertEquals(land, "#%06X".format(mapGround(dark) and 0xFFFFFF))
        }
    }

    @Test fun aWayDrawsItselfToItsEnd() {
        val way = (0..1000).map { MapPoint(it.toDouble(), 0.0) }
        assertEquals(way, way.first(1f))
        assertEquals(500.0, way.first(0.5f).last().lat, 0.01)
        assertEquals(0.0, way.first(0.5f).first().lat, 0.0)
        assertTrue(way.first(0.99f).size < 402)
        assertEquals(2, way.take(2).first(0f).size)
    }

    @Test fun theStyleHasThePlacesForLinesAndPins() {
        val s = Json.parseToJsonElement(mapStyle(style, colors, true)).jsonObject
        assertTrue(s.getValue("sources").jsonObject.keys.containsAll(listOf("map", "lines", "pins")))
        val ids = s.getValue("layers").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }
        // Roads of the map, then the way, then the names, then the pins.
        assertTrue(ids.indexOf("road_motorway") < ids.indexOf("lines_solid"))
        assertTrue(ids.indexOf("lines_solid") < ids.indexOf("name_road"))
        // No house hides the way.
        assertTrue(ids.indexOf("road_motorway") < ids.indexOf("building_3d"))
        assertTrue(ids.indexOf("building_3d") < ids.indexOf("lines_dotted"))
        assertEquals("pins", ids.last())
    }

    @Test fun withoutTheOwnHousesTheMapKnowsNothingOfThem() {
        assertFalse(style.contains("city_")); assertFalse(colors.contains("city_"))
    }

    @Test fun theOwnHousesOnlyAddToTheMap() {
        val plain = Json.parseToJsonElement(style).jsonObject
        val more = Json.parseToJsonElement(cityStyle(style, city)).jsonObject
        fun ids(o: JsonObject) = o.getValue("layers").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }
        val all = ids(more)
        assertEquals(ids(plain), all.filterNot { it.startsWith("city_") })
        assertEquals(all.size, all.toSet().size)
        assertEquals(plain.getValue("layers"), JsonArray(more.getValue("layers").jsonArray.filterNot { it.jsonObject.getValue("id").jsonPrimitive.content.startsWith("city_") }))
        assertEquals(plain.keys, more.keys)
        plain.getValue("sources").jsonObject.forEach { (k, v) -> assertEquals(v, more.getValue("sources").jsonObject[k]) }
        // Every place for new layers is there, and every new layer starts hidden and has its source.
        val before = Json.parseToJsonElement(city).jsonObject.getValue("before").jsonObject
        assertTrue(ids(plain).containsAll(before.keys))
        before.values.flatMap { it.jsonArray }.map { it.jsonObject }.forEach {
            assertEquals("none", it.getValue("layout").jsonObject.getValue("visibility").jsonPrimitive.content)
            assertTrue(it.getValue("source").jsonPrimitive.content in more.getValue("sources").jsonObject)
        }
        // The way, the names and the pins lie above them.
        assertTrue(all.indexOfLast { it.startsWith("city_") } < all.indexOf("name_road"))
        assertEquals("pins", all.last())
    }

    @Test fun theOwnHousesHaveTheirColoursInBothThemes() {
        val both = cityColors(colors, city)
        listOf(false, true).forEach { assertFalse(mapStyle(cityStyle(style, city), both, it).contains("\"@")) }
        val themes = Json.parseToJsonElement(both).jsonObject
        assertEquals(themes.getValue("light").jsonObject.keys, themes.getValue("dark").jsonObject.keys)
        Json.parseToJsonElement(colors).jsonObject.forEach { (theme, c) -> c.jsonObject.forEach { (k, v) -> assertEquals(v, themes.getValue(theme).jsonObject[k]) } }
    }

    @Test fun androidAutoNeverDrawsTheOwnHouses() {
        val auto = File("src/main/java/app/plumen/car").walk().filter { it.extension == "kt" }.toList()
        assertTrue(auto.isNotEmpty())
        auto.forEach { f -> listOf("VectorMap(", "ownHouses", "map_city", "cityStyle", "CityShapes").forEach { assertFalse("${f.name}: $it", f.readText().contains(it)) } }
    }

    @Test fun linesAreWrittenTheSameInEveryLanguage() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val a = MapPoint(10.5, 20.25); val b = MapPoint(11.0, 21.0)
            val out = Json.parseToJsonElement(linesJson(listOf(MapLine(listOf(a), 0, 1f), MapLine(listOf(a, b), 0x80FF0010.toInt(), 3.5f, dotted = true))))
            val f = out.jsonObject.getValue("features").jsonArray.single().jsonObject
            assertEquals("[[20.25,10.5],[21.0,11.0]]", f.getValue("geometry").jsonObject.getValue("coordinates").toString())
            val p = f.getValue("properties").jsonObject
            assertEquals("rgba(255,0,16,0.502)", p.getValue("color").jsonPrimitive.content)
            assertEquals("3.5", p.getValue("width").toString()); assertEquals("true", p.getValue("dotted").toString())
        } finally { Locale.setDefault(before) }
    }

    @Test fun everyPointOfARouteLiesInTheFreePart() {
        val size = IntSize(1080, 2400); val density = 2.625f
        val free = MapFree.of(size, density, 200, 1500)
        // From north to south, from west to east, and south of the equator.
        for (way in listOf(listOf(MapPoint(49.5, 8.5), MapPoint(51.7, 9.9), MapPoint(53.6, 10.0)), listOf(MapPoint(48.1, 2.0), MapPoint(48.3, 16.0)), listOf(MapPoint(-34.0, 18.0), MapPoint(-26.0, 28.0)))) {
            val (middle, zoom) = free.view(way, size, density)
            val world = MapFree.WORLD * density * Math.pow(2.0, zoom)
            val x = way.map { size.width / 2 + (MapFree.eastward(it.lon) - MapFree.eastward(middle.lon)) * world }
            val y = way.map { size.height / 2 + (MapFree.southward(it.lat) - MapFree.southward(middle.lat)) * world }
            assertTrue("$x", x.min() >= free.left - 1 && x.max() <= size.width - free.right + 1)
            assertTrue("$y", y.min() >= free.top - 1 && y.max() <= size.height - free.bottom + 1)
            // As large as it fits: one direction is filled.
            assertTrue(x.max() - x.min() > size.width - free.left - free.right - 2 || y.max() - y.min() > size.height - free.top - free.bottom - 2)
        }
    }

    @Test fun aRouteStaysAboveThePanel() {
        val size = IntSize(1080, 2400)
        val free = MapFree.of(size, 2.625f, 200, 1500)
        // The panel covers far more than the search field; no pin touches either.
        assertTrue(free.bottom > free.top)
        assertTrue(free.top > 200); assertTrue(free.bottom > 1500)
        // The round buttons are at the right.
        assertTrue(free.right > free.left)
        assertTrue(size.height - free.top - free.bottom > 500)
    }

    @Test fun theCarDoesNotCoverTheCredit() {
        val size = IntSize(1080, 2400); val density = 2.625f
        // The line with a normal and with a large font, and the panel open and swiped down.
        for (credit in listOf(66, 82)) for (panel in listOf(1400, 700)) {
            val free = MapFree.of(size, density, 200, panel, credit)
            // Half of the car is 28 dp.
            assertTrue("$credit $panel", free.bottom >= panel + 10 * density + credit + 28 * density)
            assertTrue(size.height - free.top - free.bottom > 300)
        }
    }

    @Test fun placesOnlyAddToTheMap() {
        val places = File("src/main/assets/map_places.json").readText()
        val more = Json.parseToJsonElement(cityStyle(cityStyle(style, city), places)).jsonObject
        val layers = more.getValue("layers").jsonArray.map { it.jsonObject }
        val ids = layers.map { it.getValue("id").jsonPrimitive.content }
        assertEquals(ids.size, ids.toSet().size)
        // Above the houses, below the names, the route's stops, the chargers and the car.
        val own = ids.withIndex().filter { it.value.startsWith("places_") }.map { it.index }
        assertTrue(own.min() > ids.indexOf("city_seen")); assertTrue(own.max() < ids.indexOf("name_road")); assertEquals("pins", ids.last())
        // Every picture that is asked for is there.
        val asked = Regex("\"(place_[a-z]+)\"").findAll(places).map { it.groupValues[1] }.toSet()
        assertEquals(PlaceIcon.entries.map { it.key }.toSet(), asked)
        assertFalse(mapStyle(cityStyle(style, places), cityColors(colors, places), true).contains("\"@"))
    }

    @Test fun streetNamesLieBelowTheHousesWhenTilted() {
        val ids = Json.parseToJsonElement(cityStyle(style, city)).jsonObject.getValue("layers").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }
        assertTrue(ids.indexOf("city_middle") < ids.indexOf("name_road_low"))
        // In 3D the unseen names above hold the room, and the ones on the ground are drawn in any case.
        assertTrue(style.substringAfter("\"name_road_low\"").substringBefore("\n").let { "\"text-allow-overlap\": true" in it && "\"text-ignore-placement\": true" in it })
        assertTrue(ids.indexOf("name_road_low") < ids.indexOf("building_3d")); assertTrue(ids.indexOf("name_road_low") < ids.indexOf("city_wall"))
    }

    @Test fun littleRoomStillGivesAView() {
        for (size in listOf(IntSize(1080, 2400), IntSize(720, 600), IntSize(300, 120))) for (covered in listOf(0, size.height / 2, size.height, size.height * 2)) {
            val free = MapFree.of(size, 2.625f, 200, covered)
            assertTrue("$size $covered", size.height - free.top - free.bottom >= minOf(96 * 2.625f, size.height / 2f).toInt())
            assertTrue("$size $covered", size.width - free.left - free.right >= size.width / 2)
            if (covered > 200) assertTrue("$size $covered", free.bottom > free.top)
        }
    }
}
