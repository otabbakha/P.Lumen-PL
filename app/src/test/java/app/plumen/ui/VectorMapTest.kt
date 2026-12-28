package app.plumen.ui

import kotlinx.serialization.json.Json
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
}
