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

    @Test fun housesThatLookAlikeAreOneShape() {
        val back = Feature.fromGeometry(Polygon.fromLngLats(house(60.0, 30.0).let { (it.geometry() as Polygon).coordinates().map { r -> r.reversed() } })).apply { addNumberProperty("render_height", house(60.0, 30.0).getNumberProperty("render_height")) }
        val walls = city.walls(city.houses(listOf(house(30.0, 30.0), back, house(90.0, 30.0, 100.0))), here).features()!!
        assertEquals(listOf(2, 1), walls.map { (it.geometry() as MultiPolygon).coordinates().size })
        assertEquals(listOf(12.0, 52.0), walls.map { it.getNumberProperty("h").toDouble() })
        // All outlines run the same way, whichever way they came.
        assertTrue((walls[0].geometry() as MultiPolygon).coordinates().all { p -> p[0].zipWithNext().sumOf { (a, b) -> (a.longitude() - 0) * b.latitude() - b.longitude() * a.latitude() } > 0 })
    }

    @Test fun housesThatTouchAreNotOneShape() {
        // Three in a row, the first and the last are apart; one lies half in the first, away from the second.
        val walls = city.walls(city.houses(listOf(house(30.0, 30.0), house(50.0, 30.0), house(70.0, 30.0), house(25.0, 25.0))), here).features()!!
        assertEquals(listOf(2, 2), walls.map { (it.geometry() as MultiPolygon).coordinates().size })
    }

    @Test fun farHousesLoseWhatIsTooSmallToBeSeen() {
        // A front with a step of half a metre, and a shaft of half a metre inside.
        fun stepped(north: Double): Feature {
            val one = city.spot(lat + 0.001, lon + 0.001)
            fun ring(vararg p: Pair<Double, Double>) = (p.toList() + p[0]).map { (x, y) -> Point.fromLngLat(lon + x / one.x * 0.001, lat + (north + y) / one.y * 0.001) }
            val hole = ring(5.0 to 5.0, 5.0 to 5.5, 5.5 to 5.5, 5.5 to 5.0)
            return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring(0.0 to 0.0, 10.0 to 0.0, 10.0 to 0.5, 20.0 to 0.5, 20.0 to 12.0, 0.0 to 12.0), hole))).apply { addNumberProperty("render_height", 12.0) }
        }
        fun drawn(north: Double) = (city.walls(city.houses(listOf(stepped(north))), here).features()!!.single().geometry() as MultiPolygon).coordinates().single().map { it.size }
        assertEquals(listOf(7, 5), drawn(200.0))
        assertEquals(listOf(5), drawn(1000.0))
    }

    @Test fun aCourtyardStaysOpenInOneShape() {
        fun ring(f: Feature) = (f.geometry() as Polygon).coordinates()[0]
        // Both outlines run the same way here, as they do not in the map's own data.
        val open = Feature.fromGeometry(Polygon.fromLngLats(listOf(ring(house(200.0, 200.0, wide = 60.0)), ring(house(215.0, 202.0, wide = 5.0))))).apply { addNumberProperty("render_height", 12.0) }
        val shape = (city.walls(city.houses(listOf(house(100.0, 200.0), open)), here).features()!!.single().geometry() as MultiPolygon).coordinates()
        assertEquals(listOf(1, 2), shape.map { it.size })
        fun side(r: List<Point>) = r.map { city.spot(it.latitude(), it.longitude()) }.zipWithNext().sumOf { (a, b) -> a.x * b.y - b.x * a.y } > 0
        assertEquals(listOf(true, true, false), shape.flatten().map(::side))
    }

    @Test fun housesInFrontOfTheRouteAreAShapeOfTheirOwn() {
        val h = city.houses(listOf(house(0.0, 0.0), house(100.0, 0.0), house(200.0, 0.0)))
        h[1].hides = true
        val walls = city.walls(h, here).features()!!
        assertEquals(listOf(false to 2, true to 1), walls.map { it.getBooleanProperty("s") to (it.geometry() as MultiPolygon).coordinates().size })
    }

    @Test fun farHousesAreDrawnOnlyWhereTheCameraLooks() {
        val near = house(0.0, -100.0); val ahead = house(50.0, 700.0); val behind = house(0.0, -700.0); val aside = house(700.0, 0.0); val beyond = house(0.0, 1100.0)
        fun drawn(toward: Double) = city.ahead(city.houses(listOf(near, ahead, behind, aside, beyond)), here, 450.0, 1000.0, toward, 0.5).map { Math.round(it.west / 10) * 10 to Math.round(it.south / 10) * 10 }
        assertEquals(listOf(0L to -100L, 50L to 700L), drawn(0.0))
        assertEquals(listOf(0L to -100L, 0L to -700L), drawn(Math.PI))
        assertEquals(listOf(0L to -100L, 0L to -700L), drawn(-Math.PI))
        assertEquals(listOf(0L to -100L, 700L to 0L), drawn(Math.PI / 2))
    }

    @Test fun theMapIsAskedForAllThatIsDrawnFartherOut() {
        val far = (0 until 72).map { val turn = Math.toRadians(it * 5.0); CityShapes.Spot(990 * Math.sin(turn), 990 * Math.cos(turn)) }
        listOf(0.0, 1.0, 3.0, -2.5).forEach { toward ->
            val ring = city.sector(here, 1000.0, toward, 0.62)!!.coordinates()[0].map { city.spot(it.latitude(), it.longitude()) }
            fun has(p: CityShapes.Spot) = ring.zipWithNext().all { (a, b) -> (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x) > 0 }
            assertEquals(far.filter { Math.abs(city.turn(here, it, toward)) < 0.62 }, far.filter(::has))
        }
        assertEquals(null, city.sector(here, 1000.0, 0.0, 1.5))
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

    @Test fun theNearestHousesGetTheirWindowsFirstAndAlwaysAllOfThem() {
        val h = city.houses(listOf(house(30.0, 130.0), house(30.0, 30.0), house(30.0, 80.0)))
        val south = CityShapes.Spot(40.0, -400.0)
        fun rows(most: Int) = city.windows(h, here, south, most = most).outlines().groupBy { r -> Math.round(r.minOf { it.y } / 10) * 10 }.mapValues { it.value.size }
        assertEquals(mapOf(30L to 18, 80L to 18, 130L to 18), rows(54))
        assertEquals(mapOf(30L to 18, 80L to 18), rows(53))
        assertEquals(emptyMap<Long, Int>(), rows(17))
    }

    @Test fun theSameWindowsAreLitWhereverTheMapAndTheCameraAre() {
        val town = (0 until 8).map { house(30.0, 30.0 + 25 * it, 21.0) }
        fun lit(c: CityShapes, eye: CityShapes.Spot) = c.windows(c.houses(town), c.spot(lat, lon), eye).features()!!.filter { it.getBooleanProperty("l") }.flatMap { f ->
            (f.geometry() as MultiPolygon).coordinates().map { p -> Triple(Math.round(p[0].map { it.longitude() }.average() * 2e5), Math.round(p[0].map { it.latitude() }.average() * 2e5), Math.round(f.getNumberProperty("b").toDouble())) }
        }.toSet()
        val south = lit(city, CityShapes.Spot(40.0, -400.0))
        assertTrue(south.size in 10..60)
        val moved = CityShapes(lat + 0.0007, lon - 0.0011)
        // Seen from the south-west the western walls come in addition; nothing changes on the southern ones.
        val turned = lit(moved, moved.spot(lat - 0.0036, lon - 0.0056))
        assertTrue(turned.containsAll(south)); assertTrue(turned.size > south.size)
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
        // Both parts have their windows or none has.
        assertEquals(0, cut.windows(both, here, CityShapes.Spot(0.0, -200.0), most = rows.values.flatten().sumOf { (it.geometry() as MultiPolygon).coordinates().size } - 1).features()!!.size)
        val xs = rows.values.first().flatMap { (it.geometry() as MultiPolygon).coordinates() }.map { cut.spot(it[0][0].latitude(), it[0][0].longitude()).x }.sorted()
        assertTrue(xs.zipWithNext().all { (a, b) -> b - a > 1.5 })
        assertTrue(xs.zipWithNext().all { (a, b) -> b - a < 5 })
        assertTrue(hypot(xs.first() + 50, 0.0) < 5 && hypot(xs.last() - 50, 0.0) < 5)
    }

    private fun meadow(): Feature {
        val r = listOf(-0.004 to -0.003, 0.004 to -0.003, 0.004 to 0.003, -0.004 to 0.003, -0.004 to -0.003)
        return Feature.fromGeometry(Polygon.fromLngLats(listOf(r.map { Point.fromLngLat(lon + it.first, lat + it.second) })))
    }

    @Test fun aHouseBetweenTheCameraAndTheRouteLetsItShineThrough() {
        // The camera stands 300 m south and 200 m high; the route runs from west to east behind the first house.
        val h = city.houses(listOf(house(0.0, 0.0, 20.0), house(0.0, 60.0, 20.0), house(0.0, -20.0, 5.0), house(200.0, 0.0, 20.0)))
        city.hide(h, listOf(CityShapes.Spot(-20.0, 20.0), CityShapes.Spot(40.0, 20.0)), CityShapes.Spot(10.0, -300.0), 200.0)
        assertEquals(listOf(true, false, false, false), h.map { it.hides })
    }

    @Test fun aLowPartOfSuchAHouseShinesThroughToo() {
        val h = city.houses(listOf(house(0.0, 0.0, 20.0), house(0.0, -10.0, 4.0)))
        city.hide(h, listOf(CityShapes.Spot(-20.0, 20.0), CityShapes.Spot(40.0, 20.0)), CityShapes.Spot(10.0, -300.0), 200.0)
        assertTrue(h.all { it.hides })
    }

    @Test fun treesKeepAwayFromHousesAndTheRoute() {
        val way = listOf(CityShapes.Spot(-300.0, 0.0), CityShapes.Spot(300.0, 0.0))
        val h = city.houses(listOf(house(20.0, 20.0, wide = 60.0)))
        val (trees, shadows) = city.trees(listOf(meadow()), emptyList(), h, emptyList(), way, here, most = 500)
        assertTrue(shadows.features()!!.size > 100)
        assertEquals(4 * shadows.features()!!.size, trees.features()!!.size)
        trees.outlines().forEach { t -> val x = t.dropLast(1).map { it.x }.average(); val y = t.dropLast(1).map { it.y }.average(); assertTrue(kotlin.math.abs(y) > 8 && !(x in 17.0..83.0 && y in 17.0..33.0)) }
        assertEquals(40, city.trees(listOf(meadow()), emptyList(), h, emptyList(), way, here).second.features()!!.size)
    }

    @Test fun noTreeStandsInAPond() {
        val pond = house(-60.0, -60.0, wide = 120.0)
        val all = city.trees(listOf(meadow()), emptyList(), emptyList(), emptyList(), emptyList(), here, most = 500).first.outlines()
        val dry = city.trees(listOf(meadow()), listOf(pond), emptyList(), emptyList(), emptyList(), here, most = 500).first.outlines()
        fun wet(t: List<CityShapes.Spot>) = t[0].x in -60.0..60.0 && t[0].y in -60.0..-50.0
        assertTrue(all.any(::wet)); assertTrue(dry.none(::wet))
    }

    @Test fun treesStayWhereTheyAreWhenTheMapMoves() {
        fun places(c: CityShapes) = c.trees(listOf(meadow()), emptyList(), emptyList(), emptyList(), emptyList(), c.spot(lat, lon), most = 500).first.features()!!
            .map { (it.geometry() as Polygon).coordinates()[0][0] }.map { Math.round(it.longitude() * 1e5) to Math.round(it.latitude() * 1e5) }.toSet()
        val a = places(city); val b = places(CityShapes(lat + 0.0013, lon + 0.0021))
        assertTrue(a.size > 400 && (a intersect b).size > a.size * 0.9)
    }
}
