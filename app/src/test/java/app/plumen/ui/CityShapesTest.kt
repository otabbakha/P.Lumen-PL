package app.plumen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.hypot

class CityShapesTest {
    private val lat = 50.0
    private val lon = 10.0
    private val city = CityShapes(lat, lon)
    private val here = CityShapes.Spot(0.0, 0.0)

    /** A house of 20 by 10 metres with its corner [east] and [north] metres from the middle. */
    private fun house(east: Double, north: Double, height: Double = 12.0, wide: Double = 20.0): Feature {
        val one = city.spot(lat + 0.001, lon + 0.001)
        fun at(x: Double, y: Double) = Point.fromLngLat(lon + x / one.x * 0.001, lat + y / one.y * 0.001)
        val ring = listOf(at(east, north), at(east + wide, north), at(east + wide, north + 10), at(east, north + 10), at(east, north))
        return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply { addNumberProperty("render_height", height) }
    }

    private fun FeatureCollection.outlines() = features()!!.flatMap { f ->
        when (val g = f.geometry()) {
            is Polygon -> listOf(g.coordinates()[0])
            is MultiPolygon -> g.coordinates().map { it[0] }
            else -> emptyList()
        }
    }.map { r -> r.map { city.spot(it.latitude(), it.longitude()) } }

    @Test fun theSameHouseFromTwoTilesCountsOnce() {
        assertEquals(1, city.houses(listOf(house(30.0, 30.0), house(30.0, 30.0))).size)
        assertEquals(2, city.houses(listOf(house(30.0, 30.0), house(80.0, 30.0))).size)
    }

    @Test fun hiddenAndTinyHousesAreLeftOut() {
        assertEquals(0, city.houses(listOf(house(30.0, 30.0).apply { addBooleanProperty("hide_3d", true) }, house(30.0, 30.0, wide = 0.5))).size)
    }

    @Test fun onlyNearHousesGetRoundCorners() {
        val walls = city.walls(city.houses(listOf(house(30.0, 30.0), house(900.0, 30.0))), here).outlines()
        assertEquals(21, walls[0].size)
        assertEquals(5, walls[1].size)
    }

    @Test fun towersAreDrawnLower() {
        assertEquals(12.0, city.houses(listOf(house(0.0, 0.0)))[0].height, 0.01)
        assertEquals(52.0, city.houses(listOf(house(0.0, 0.0, 100.0)))[0].height, 0.01)
    }

    @Test fun windowsAreOnlyOnWallsThatCanBeSeen() {
        val h = city.houses(listOf(house(30.0, 30.0)))
        // From the south only the long southern wall is in sight: 6 windows on each of 3 floors.
        val south = city.windows(h, here, CityShapes.Spot(40.0, -200.0)).outlines()
        assertEquals(18, south.size)
        assertTrue(south.all { r -> r.minOf { it.y } > 29.6 && r.minOf { it.y } < 30.0 && r.minOf { it.x } > 31 && r.maxOf { it.x } < 49 })
        // From the south-west the western wall as well: 2 more on each floor.
        assertEquals(24, city.windows(h, here, here).outlines().size)
    }

    @Test fun windowsStayAwayFromGroundAndRoof() {
        val f = city.windows(city.houses(listOf(house(30.0, 30.0))), here, here).features()!!
        assertTrue(f.all { it.getNumberProperty("b").toDouble() >= 0.7 && it.getNumberProperty("h").toDouble() <= 11.3 })
    }

    @Test fun farAndLowHousesHaveNoWindows() {
        assertEquals(0, city.windows(city.houses(listOf(house(900.0, 30.0), house(30.0, 30.0, 4.0))), here, here).features()!!.size)
    }

    @Test fun aHouseCutAtATileBorderHasEachWindowOnce() {
        // The border between two tiles, and the strip that both of them hold.
        val border = 8650
        fun lonOf(tile: Double) = tile / 16384 * 360 - 180
        val cut = CityShapes(lat, lonOf(border.toDouble()))
        val strip = lonOf(border + 1.0 / 64) - lonOf(border.toDouble())
        fun part(from: Double, to: Double): Feature {
            val a = lonOf(border.toDouble()) + from; val b = lonOf(border.toDouble()) + to
            val ring = listOf(a to lat, b to lat, b to lat + 0.0001, a to lat + 0.0001, a to lat).map { Point.fromLngLat(it.first, it.second) }
            return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply { addNumberProperty("render_height", 12.0) }
        }
        val both = cut.houses(listOf(part(-0.0007, strip), part(-strip, 0.0007)))
        assertEquals(2, both.size)
        val rows = cut.windows(both, here, CityShapes.Spot(0.0, -200.0)).features()!!.groupBy { it.getNumberProperty("b").toDouble() }
        val xs = rows.values.first().flatMap { (it.geometry() as MultiPolygon).coordinates() }.map { cut.spot(it[0][0].latitude(), it[0][0].longitude()).x }.sorted()
        assertTrue(xs.zipWithNext().all { (a, b) -> b - a > 1.5 })
        assertTrue(xs.zipWithNext().all { (a, b) -> b - a < 5 })
        assertTrue(hypot(xs.first() + 50, 0.0) < 5 && hypot(xs.last() - 50, 0.0) < 5)
    }
}
