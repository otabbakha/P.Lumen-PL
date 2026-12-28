package app.plumen.ui

import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Geometry
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sinh

/**
 * Houses for the tilted map, worked out from the outlines the map already has: soft corners near by, and
 * windows that keep away from corners, ground and roof. All lengths are metres around ([lat0], [lon0]).
 */
internal class CityShapes(private val lat0: Double, private val lon0: Double) {
    data class Spot(val x: Double, val y: Double)

    /** One house, or the part of one that lies in a map tile. The first ring is its outline, the others are courtyards. */
    class House(val rings: List<List<Spot>>, val height: Double, val base: Double, private val own: Own = Own()) {
        val west = rings[0].minOf { it.x }
        val east = rings[0].maxOf { it.x }
        val south = rings[0].minOf { it.y }
        val north = rings[0].maxOf { it.y }

        /** One of four greys, so that neighbours can be told apart. */
        val tone get() = floor(height * 1.7).toInt() % 4

        /** Not in the strip that the neighbouring tile draws as well. */
        fun owns(at: Spot) = at.x in own.west..own.east && at.y in own.south..own.north

        fun away(from: Spot) = hypot(max(0.0, max(west - from.x, from.x - east)), max(0.0, max(south - from.y, from.y - north)))
    }

    /** The part of the map that a cut house is drawn for. Without a cut it is everywhere. */
    data class Own(val west: Double = -FAR, val east: Double = FAR, val south: Double = -FAR, val north: Double = FAR)

    private val perLon = METRES * cos(Math.toRadians(lat0))

    fun spot(lat: Double, lon: Double) = Spot((lon - lon0) * perLon, (lat - lat0) * METRES)

    private fun Spot.point() = Point.fromLngLat(lon0 + x / perLon, lat0 + y / METRES)

    /** The houses in [found]. A house comes once for each tile that has it: the same outline counts once. */
    fun houses(found: List<Feature>): List<House> {
        val seen = HashSet<List<Long>>()
        return found.filter { it.getBooleanProperty("hide_3d") != true }.flatMap { f ->
            val height = shown(max(f.getNumberProperty("render_height")?.toDouble() ?: LOW, LEAST))
            val base = shown(f.getNumberProperty("render_min_height")?.toDouble() ?: 0.0)
            if (base >= height) emptyList() else outlines(f.geometry())
                .filter { (it, _) -> abs(area(it[0])) >= SMALL && seen.add(listOf(Math.round(it[0].sumOf { p -> p.x } * 2), Math.round(it[0].sumOf { p -> p.y } * 2), Math.round(height * 10))) }
                .map { (rings, own) -> House(rings, height, base, own) }
        }
    }

    /** The walls of [houses]; those less than [soft] metres from [near] get round corners. */
    fun walls(houses: List<House>, near: Spot, soft: Double = SOFT): FeatureCollection = FeatureCollection.fromFeatures(houses.map { h ->
        val rings = if (h.away(near) < soft) h.rings.map(::rounded) else h.rings
        Feature.fromGeometry(polygon(rings)).apply { addNumberProperty("h", h.height); addNumberProperty("b", h.base); addNumberProperty("tone", h.tone) }
    })

    /**
     * The windows of the houses less than [within] metres from [near], one row for each floor and one in ten lit ("l").
     * Only on walls that [eye] can see. The same house always has the same windows lit.
     */
    fun windows(houses: List<House>, near: Spot, eye: Spot, within: Double = WINDOWS): FeatureCollection = FeatureCollection.fromFeatures(
        houses.filter { it.height - it.base >= TWO_FLOORS && it.away(near) < within }.flatMap { h ->
            val room = h.height - h.base - 2 * EDGE
            val floors = floor(room / FLOOR).toInt().coerceAtLeast(1)
            val panes = h.rings.flatMapIndexed { i, ring -> panes(ring, outer = i == 0, eye) }.filter { h.owns(it[0]) }
            val seed = (h.west * 31).toInt()
            (0 until floors).flatMap { floor ->
                val sill = h.base + EDGE + room / floors * floor + (room / floors - TALL) / 2
                panes.withIndex().groupBy({ lit(it.index, floor, seed) }, { it.value }).map { (lit, some) ->
                    Feature.fromGeometry(MultiPolygon.fromPolygons(some.map { polygon(listOf(it)) })).apply {
                        addNumberProperty("b", sill); addNumberProperty("h", sill + TALL); addBooleanProperty("l", lit)
                    }
                }
            }
        },
    )

    /** The windows of one floor as seen from above: thin wedges that reach a little out of the wall. */
    private fun panes(ring: List<Spot>, outer: Boolean, eye: Spot): List<List<Spot>> {
        // The outside is to the right when the outline runs against the clock; around a courtyard it is the other way.
        val side = if ((area(ring) > 0) == outer) 1 else -1
        return ring.indices.flatMap { i ->
            val a = ring[i]; val b = ring[(i + 1) % ring.size]
            val long = hypot(b.x - a.x, b.y - a.y)
            val count = floor((long - 2 * CORNER) / STEP).toInt()
            val seen = ((b.y - a.y) * (eye.x - a.x) - (b.x - a.x) * (eye.y - a.y)) * side > 0
            if (count < 1 || !seen) return@flatMap emptyList()
            val ux = (b.x - a.x) / long; val uy = (b.y - a.y) / long
            fun at(along: Double, out: Double) = Spot(a.x + ux * along + uy * side * out, a.y + uy * along - ux * side * out)
            (0 until count).map { k ->
                val middle = CORNER + (long - 2 * CORNER) / count * (k + 0.5)
                listOf(at(middle, -DEEP), at(middle - WIDE / 2, OUT), at(middle + WIDE / 2, OUT)).let { if (side > 0) it else it.reversed() }
            }
        }
    }

    private fun lit(pane: Int, floor: Int, seed: Int): Boolean {
        val n = (pane * 73856093) xor (floor * 19349663) xor seed
        return ((n xor (n ushr 11)) and Int.MAX_VALUE) % 10 == 0
    }

    private fun outlines(g: Geometry?): List<Pair<List<List<Spot>>, Own>> = when (g) {
        is Polygon -> listOf(g.coordinates())
        is MultiPolygon -> g.coordinates()
        else -> emptyList()
    }.mapNotNull { rings ->
        val clean = rings.map { r -> clean(r.map { spot(it.latitude(), it.longitude()) }) }
        if (clean.isEmpty() || clean[0].size < 3) null else clean.filter { it.size >= 3 } to own(rings[0])
    }

    /**
     * A tile holds a little more than its square, and houses are cut off there. So a house at a border comes in two
     * parts that overlap. A straight cut at that distance tells on which side of the border a part belongs.
     */
    private fun own(ring: List<Point>): Own {
        var own = Own()
        ring.zipWithNext { a, b ->
            val x = across(a.longitude()); val y = down(a.latitude())
            if (abs(x - across(b.longitude())) < NEARLY) when {
                abs(x - Math.rint(x) - STRIP) < NEARLY -> own = own.copy(east = spot(0.0, Math.rint(x) / TILES * 360 - 180).x)
                abs(x - Math.rint(x) + STRIP) < NEARLY -> own = own.copy(west = spot(0.0, Math.rint(x) / TILES * 360 - 180).x)
            }
            if (abs(y - down(b.latitude())) < NEARLY) when {
                abs(y - Math.rint(y) - STRIP) < NEARLY -> own = own.copy(south = spot(up(Math.rint(y)), 0.0).y)
                abs(y - Math.rint(y) + STRIP) < NEARLY -> own = own.copy(north = spot(up(Math.rint(y)), 0.0).y)
            }
        }
        return own
    }

    /** Where a place lies, counted in tiles from the west and from the north, and back. */
    private fun across(lon: Double) = MapFree.eastward(lon) * TILES
    private fun down(lat: Double) = MapFree.southward(lat) * TILES
    private fun up(row: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * row / TILES))))

    /** Without the closing point and without points on a straight wall. */
    private fun clean(ring: List<Spot>): List<Spot> {
        val r = ring.dropLast(1).filterIndexed { i, p -> i == 0 || hypot(p.x - ring[i - 1].x, p.y - ring[i - 1].y) > 0.25 }
        return r.filterIndexed { i, p ->
            val q = r[(i + r.size - 1) % r.size]; val s = r[(i + 1) % r.size]
            val u = hypot(p.x - q.x, p.y - q.y); val v = hypot(s.x - p.x, s.y - p.y)
            u > 0.01 && v > 0.01 && abs((p.x - q.x) * (s.y - p.y) - (p.y - q.y) * (s.x - p.x)) / (u * v) > 0.05
        }
    }

    private fun rounded(ring: List<Spot>): List<Spot> = ring.indices.flatMap { i ->
        val p = ring[i]; val q = ring[(i + ring.size - 1) % ring.size]; val s = ring[(i + 1) % ring.size]
        val u = hypot(p.x - q.x, p.y - q.y); val v = hypot(s.x - p.x, s.y - p.y)
        val straight = ((p.x - q.x) * (s.x - p.x) + (p.y - q.y) * (s.y - p.y)) / (u * v)
        if (straight > 0.85) return@flatMap listOf(p)
        val d = minOf(ROUND, u * 0.4, v * 0.4)
        val a = Spot(p.x + (q.x - p.x) * d / u, p.y + (q.y - p.y) * d / u)
        val b = Spot(p.x + (s.x - p.x) * d / v, p.y + (s.y - p.y) * d / v)
        (0..ARC).map { k ->
            val t = k / ARC.toDouble(); val w = 1 - t
            Spot(w * w * a.x + 2 * t * w * p.x + t * t * b.x, w * w * a.y + 2 * t * w * p.y + t * t * b.y)
        }
    }

    private fun area(r: List<Spot>) = r.indices.sumOf { i -> val a = r[i]; val b = r[(i + 1) % r.size]; a.x * b.y - b.x * a.y } / 2

    private fun polygon(rings: List<List<Spot>>) = Polygon.fromLngLats(rings.map { r -> (r + r[0]).map { it.point() } })

    /** Towers are drawn lower than they are, so that they do not hide the streets behind them. */
    private fun shown(height: Double) = min(height, TOWER) + max(0.0, height - TOWER) * 0.4

    companion object {
        private const val METRES = 111_320.0
        private const val FAR = 1e9
        /** The map's most detailed tiles: so many side by side around the world, each with a strip of 1/64 more. */
        private const val TILES = 16_384.0
        private const val STRIP = 1.0 / 64
        private const val NEARLY = 1.0 / 4096
        /** Without a height in the map data. */
        private const val LOW = 5.0
        private const val LEAST = 3.0
        private const val TOWER = 20.0
        /** Square metres: anything smaller is left out. */
        private const val SMALL = 8.0
        private const val ROUND = 1.1
        private const val ARC = 4
        private const val TWO_FLOORS = 6.0
        private const val FLOOR = 3.0
        /** Between the windows and the ground, and below the roof. */
        private const val EDGE = 0.7
        private const val TALL = 1.65
        private const val CORNER = 1.0
        private const val STEP = 3.0
        private const val WIDE = 1.44
        private const val DEEP = 0.3
        private const val OUT = 0.07
        /** So far round corners and windows can be told apart. */
        const val SOFT = 150.0
        const val WINDOWS = 300.0
    }
}
