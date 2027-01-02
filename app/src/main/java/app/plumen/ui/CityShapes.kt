package app.plumen.ui

import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Geometry
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sinh

/**
 * Houses and trees for the tilted map, worked out from what the map already has: soft corners near by, windows
 * that keep away from corners, ground and roof, and houses that let the route behind them shine through. All lengths are metres around ([lat0], [lon0]).
 */
internal class CityShapes(private val lat0: Double, private val lon0: Double) {
    data class Spot(val x: Double, val y: Double)

    /** One house, or the part of one that lies in a map tile. The first ring is its outline, the others are courtyards. */
    class House(val rings: List<List<Spot>>, val height: Double, val base: Double, private val own: Own = Own()) {
        val west = rings[0].minOf { it.x }
        val east = rings[0].maxOf { it.x }
        val south = rings[0].minOf { it.y }
        val north = rings[0].maxOf { it.y }

        /** It goes on in the next tile. */
        val cut = own != Own()

        /** It stands between the camera and the route. */
        var hides = false
            internal set

        /** One of four greys, so that neighbours can be told apart. */
        val tone get() = floor(height * 1.7).toInt() % 4

        /** Not in the strip that the neighbouring tile draws as well. */
        fun owns(at: Spot) = at.x in own.west..own.east && at.y in own.south..own.north

        fun has(at: Spot) = at.x in west..east && at.y in south..north && inside(rings[0], at) && rings.drop(1).none { inside(it, at) }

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

    /** Marks the [houses] that the [way] is hidden behind, seen from [eye], which is [high] above the ground. */
    fun hide(houses: List<House>, way: List<Spot>, eye: Spot, high: Double) {
        val top = houses.maxOfOrNull { it.height } ?: return
        dense(way).forEach { p ->
            val far = hypot(eye.x - p.x, eye.y - p.y).coerceAtLeast(1.0)
            // Only so far is the line of sight lower than the highest house.
            val low = min(far, far * top / high)
            val end = Spot(p.x + (eye.x - p.x) * low / far, p.y + (eye.y - p.y) * low / far)
            val near = houses.filter { !it.hides && it.east > min(p.x, end.x) && it.west < max(p.x, end.x) && it.north > min(p.y, end.y) && it.south < max(p.y, end.y) }
            if (near.isNotEmpty()) for (step in 0..(low / SIGHT).toInt()) {
                val part = step * SIGHT / far
                val at = Spot(p.x + (eye.x - p.x) * part, p.y + (eye.y - p.y) * part)
                near.forEach { if (!it.hides && high * part < it.height && it.has(at)) it.hides = true }
            }
        }
        // A low part that touches such a house belongs to it.
        val main = houses.filter { it.hides }
        houses.filter { h -> !h.hides && main.any { m -> h.height < m.height * 0.6 && h.touches(m) } }.forEach { it.hides = true }
    }

    private fun House.near(o: House) = east > o.west - 1 && west < o.east + 1 && north > o.south - 1 && south < o.north + 1

    private fun House.touches(o: House) = near(o) &&
        (rings[0].any { o.has(it) || beside(o.rings[0] + o.rings[0][0], it) < 1 } || o.rings[0].any { has(it) || beside(rings[0] + rings[0][0], it) < 1 })

    /** A spot every few metres along a line. */
    private fun dense(line: List<Spot>) = line.zipWithNext().flatMap { (a, b) ->
        val n = ceil(hypot(b.x - a.x, b.y - a.y) / 3).toInt().coerceAtLeast(1)
        (0 until n).map { Spot(a.x + (b.x - a.x) * it / n, a.y + (b.y - a.y) * it / n) }
    }

    /** How far a place is from a line. */
    private fun beside(line: List<Spot>, at: Spot) = line.zipWithNext().minOfOrNull { (a, b) ->
        val dx = b.x - a.x; val dy = b.y - a.y
        val t = (((at.x - a.x) * dx + (at.y - a.y) * dy) / max(dx * dx + dy * dy, 1e-4)).coerceIn(0.0, 1.0)
        hypot(a.x + dx * t - at.x, a.y + dy * t - at.y)
    } ?: FAR

    /**
     * The [most] nearest trees on [green] ground and their shadows, none in or close to [water], a house, one of the [roads] or
     * the [way]. The map does not know single trees: these are only for the looks. A place always has the same tree.
     */
    fun trees(green: List<Feature>, water: List<Feature>, houses: List<House>, roads: List<Reach>, way: List<Spot>, near: Spot, most: Int = TREES): Pair<FeatureCollection, FeatureCollection> {
        val lines = roads + roads(water, near) + reaches(listOf(way), near)
        val ponds = water.flatMap { f -> outlines(f.geometry()).map { (rings, own) -> House(rings, 0.0, 0.0, own) } }
            .filter { it.away(near) < WOODS + WET }
        val places = places(green, near).sortedBy { (_, at, _) -> hypot(at.x - near.x, at.y - near.y) }
        val chosen = places.asSequence().filter { (_, at, _) ->
            ponds.none { w -> w.away(at) < WET && (w.has(at) || w.rings.any { beside(it + it[0], at) < WET }) } && houses.none { h -> h.away(at) < 4 && (h.has(at) || beside(h.rings[0] + h.rings[0][0], at) < 4) } &&
                lines.none { at.x in it.west..it.east && at.y in it.south..it.north && beside(it.line, at) < CLEAR }
        }.take(most).toList()
        return FeatureCollection.fromFeatures(chosen.flatMap { (n, at, _) -> tree(n, at) }) to FeatureCollection.fromFeatures(chosen.map { (n, at, _) -> shadow(n, at) })
    }

    /** Whether a tree may stand anywhere on [green] ground close to [near]. */
    fun grows(green: List<Feature>, near: Spot) = places(green, near).isNotEmpty()

    private fun places(green: List<Feature>, near: Spot): List<Triple<Int, Spot, List<List<Spot>>>> {
        return green.flatMap { outlines(it.geometry()) }.flatMap { (rings, _) ->
            val o = rings[0]
            fun steps(from: Double, to: Double, middle: Double, start: Double, wide: Double) =
                floor((max(from, middle - WOODS) + start) / wide).toInt()..ceil((min(to, middle + WOODS) + start) / wide).toInt()
            steps(o.minOf { it.y }, o.maxOf { it.y }, near.y, lat0 * METRES, GRID).flatMap { j -> steps(o.minOf { it.x }, o.maxOf { it.x }, near.x, lon0 * perLon, column).map { it to j } }
                .filter { (i, j) -> chance(i, j) % 5 <= 2 }
                .map { (i, j) -> val n = chance(i, j); Triple(n, Spot((i + n % 89 / 89.0 * 0.8) * column - lon0 * perLon, (j + n % 97 / 97.0 * 0.8) * GRID - lat0 * METRES), rings) }
                .filter { (_, at, r) -> hypot(at.x - near.x, at.y - near.y) < WOODS && inside(r[0], at) && r.drop(1).none { inside(it, at) } }
        }.distinctBy { it.second }
    }

    /** The roads or streams in [found] that trees close to [near] have to keep away from. */
    fun roads(found: List<Feature>, near: Spot): List<Reach> = reaches(found.flatMap { lines(it.geometry()) }, near)

    private fun reaches(lines: List<List<Spot>>, near: Spot) = lines.filter { it.size > 1 }.map { l ->
        Reach(l, l.minOf { it.x } - CLEAR, l.maxOf { it.x } + CLEAR, l.minOf { it.y } - CLEAR, l.maxOf { it.y } + CLEAR)
    }.filter { it.west < near.x + WOODS && it.east > near.x - WOODS && it.south < near.y + WOODS && it.north > near.y - WOODS }

    /** A line and the part of the map in which it matters. */
    class Reach(val line: List<Spot>, val west: Double, val east: Double, val south: Double, val north: Double)

    /** The trees stand in a grid that stays where it is when the map moves: so wide is its column here, in metres. */
    private val column = GRID / cos(Math.toRadians(Math.rint(lat0))) * cos(Math.toRadians(lat0))

    private fun chance(i: Int, j: Int) = ((i * 73856093) xor (j * 19349663)).let { it xor (it ushr 13) } and 0xFFFF

    private fun kind(n: Int) = KINDS[n / 7 % KINDS.size]
    private fun scale(n: Int) = 0.72 + n % 37 / 68.0

    /** The trunk and, one above the other, the parts of the crown. */
    private fun tree(n: Int, at: Spot): List<Feature> {
        val s = scale(n)
        return kind(n).parts.mapIndexed { part, (wide, low, high) ->
            val ring = (0 until SIDES).map { k ->
                val far = wide * s * if (part == 0) 1.0 else 0.86 + (n * (k + 3) * 31 + part * 170) % 29 / 100.0
                Spot(at.x + far * cos(2 * PI * k / SIDES + n), at.y + far * sin(2 * PI * k / SIDES + n))
            }
            Feature.fromGeometry(polygon(listOf(ring))).apply {
                addNumberProperty("b", low * s); addNumberProperty("h", high * s)
                addNumberProperty("tone", if (part == 0) 0 else (if (part == 3) 2 else 1) + 2 * (n / 53 % 3) + if (kind(n).dark) 6 else 0)
            }
        }
    }

    /** From the foot of the trunk away from the sun. */
    private fun shadow(n: Int, at: Spot): Feature {
        val s = scale(n); val k = kind(n)
        fun arc(x: Double, y: Double, wide: Double, from: Double) = (0..8).map { val t = from + PI * it / 8; Spot(x + wide * sin(t), y + wide * cos(t)) }
        val ring = arc(at.x, at.y, 0.5 * s, SUN + PI / 2) + arc(at.x + sin(SUN) * k.shade * s, at.y + cos(SUN) * k.shade * s, k.parts.maxOf { it.first } * 0.85 * s, SUN - PI / 2)
        return Feature.fromGeometry(polygon(listOf(ring)))
    }

    /** The [parts] of a tree from below: how wide, from and to which height. */
    private class Kind(val shade: Double, val dark: Boolean, val parts: List<Triple<Double, Double, Double>>)

    private fun lines(g: Geometry?): List<List<Spot>> = when (g) {
        is LineString -> listOf(g.coordinates())
        is MultiLineString -> g.coordinates()
        else -> emptyList()
    }.map { l -> l.map { spot(it.latitude(), it.longitude()) } }

    /**
     * The [houses] to draw: up to [around] metres from the [middle] all of them, so that the map can be turned, but farther
     * out, up to [reach], only those less than [wide] to the left and right of where the camera looks, [toward].
     */
    fun ahead(houses: List<House>, middle: Spot, around: Double, reach: Double, toward: Double, wide: Double): List<House> = houses.filter { h ->
        val away = h.away(middle)
        away < around || away < reach && abs(turn(middle, Spot((h.west + h.east) / 2, (h.south + h.north) / 2), toward)) < wide
    }

    /** How far to the left or right [at] is when [from] looks [toward]. */
    fun turn(from: Spot, at: Spot, toward: Double): Double = (atan2(at.x - from.x, at.y - from.y) - toward).IEEErem(2 * PI)

    /**
     * The walls of [houses]; those less than [soft] metres from [near] get round corners, far
     * ones lose what is too small to be seen. Houses that look alike are
     * one shape: the map keeps the height and colour of each shape many times, and a town has thousands of houses.
     */
    fun walls(houses: List<House>, near: Spot, soft: Double = SOFT): FeatureCollection = FeatureCollection.fromFeatures(
        houses.groupBy { h -> Triple(h.height, h.base, h.hides) }.values.flatMap(::apart).map { alike ->
            val h = alike[0]
            // All outlines have to run the same way, and courtyards the other.
            val shapes = alike.map { polygon(it.outlines(it.away(near), soft).mapIndexed { i, ring -> if ((area(ring) > 0) == (i == 0)) ring else ring.reversed() }) }
            Feature.fromGeometry(MultiPolygon.fromPolygons(shapes)).apply { addNumberProperty("h", h.height); addNumberProperty("b", h.base); addNumberProperty("tone", h.tone); addBooleanProperty("s", h.hides) }
        },
    )

    private fun House.outlines(away: Double, soft: Double): List<List<Spot>> = when {
        away < soft -> rings.map(::rounded)
        away < FAR_OFF -> rings
        else -> rings.mapIndexedNotNull { i, ring -> coarse(ring, away * FINE) ?: ring.takeIf { i == 0 } }
    }

    /** [ring] without the corners that are less than [off] metres out of line; null when nothing is left of it. */
    private fun coarse(ring: List<Spot>, off: Double): List<Spot>? {
        val far = ring.indices.maxByOrNull { hypot(ring[it].x - ring[0].x, ring[it].y - ring[0].y) } ?: return null
        val round = ring + ring[0]
        val keep = BooleanArray(round.size)
        fun line(from: Int, to: Int) {
            keep[from] = true; keep[to] = true
            val most = (from + 1 until to).maxByOrNull { beside(listOf(round[from], round[to]), round[it]) } ?: return
            if (beside(listOf(round[from], round[to]), round[most]) > off) { line(from, most); line(most, to) }
        }
        line(0, far); line(far, ring.size)
        return ring.filterIndexed { i, _ -> keep[i] }.takeIf { it.size >= 3 }
    }

    /** [houses] in groups in which none is close to another: where two of one shape overlap, the map would cut a hole. */
    private fun apart(houses: List<House>): List<List<House>> {
        val groups = ArrayList<MutableList<House>>()
        houses.forEach { h -> (groups.firstOrNull { g -> g.none { h.near(it) } } ?: ArrayList<House>().also { groups += it }) += h }
        return groups
    }

    /**
     * The windows of the houses less than [within] metres from [near], the nearest first and no more than [most]: a house
     * has all of its windows or none. One row for each floor and one in ten lit ("l").
     * Only on walls that [eye] can see. The same house always has the same windows lit.
     */
    fun windows(houses: List<House>, near: Spot, eye: Spot, within: Double = WINDOWS, most: Int = MOST): FeatureCollection {
        // A house on the edge of a tile comes in parts: they get their windows together.
        val whole = ArrayList<MutableList<House>>()
        houses.filter { it.height - it.base >= TWO_FLOORS }.sortedBy { it.away(near) }.forEach { h ->
            val rest = if (h.cut) whole.firstOrNull { it[0].cut && it[0].height == h.height && it[0].base == h.base && it.any { part -> part.touches(h) } } else null
            if (rest != null) rest += h else if (h.away(near) < within) whole += mutableListOf(h)
        }
        val drawn = ArrayList<Feature>()
        var left = most
        for (parts in whole) {
            val rows = parts.map { h -> Triple(h, h.floors(), h.rings.flatMapIndexed { i, ring -> panes(ring, outer = i == 0, eye) }.filter { h.owns(it.ring[0]) }) }
            left -= rows.sumOf { (_, floors, panes) -> floors * panes.size }
            if (left < 0) break
            rows.forEach { (h, floors, panes) -> drawn += rows(h, floors, panes) }
        }
        return FeatureCollection.fromFeatures(drawn)
    }

    private fun House.floors() = floor((height - base - 2 * EDGE) / FLOOR).toInt().coerceAtLeast(1)

    private fun rows(h: House, floors: Int, panes: List<Pane>): List<Feature> = (0 until floors).flatMap { floor ->
        val room = (h.height - h.base - 2 * EDGE) / floors
        val sill = h.base + EDGE + room * floor + (room - TALL) / 2
        panes.groupBy({ lit(it.number, floor) }, { it.ring }).map { (lit, some) ->
            Feature.fromGeometry(MultiPolygon.fromPolygons(some.map { polygon(listOf(it)) })).apply {
                addNumberProperty("b", sill); addNumberProperty("h", sill + TALL); addBooleanProperty("l", lit); addBooleanProperty("s", h.hides)
            }
        }
    }

    /** [number] stays the same wherever the map and the camera are: it comes from the place of the wall in the world. */
    private class Pane(val number: Int, val ring: List<Spot>)

    /** The windows of one floor as seen from above: thin wedges that reach a little out of the wall. */
    private fun panes(ring: List<Spot>, outer: Boolean, eye: Spot): List<Pane> {
        // The outside is to the right when the outline runs against the clock; around a courtyard it is the other way.
        val side = if ((area(ring) > 0) == outer) 1 else -1
        return ring.indices.flatMap { i ->
            val a = ring[i]; val b = ring[(i + 1) % ring.size]
            val long = hypot(b.x - a.x, b.y - a.y)
            // A little to spare: a wall is a hair longer or shorter depending on where the middle of the map is.
            val count = floor((long - 2 * CORNER) / STEP + 0.01).toInt()
            val seen = ((b.y - a.y) * (eye.x - a.x) - (b.x - a.x) * (eye.y - a.y)) * side > 0
            if (count < 1 || !seen) return@flatMap emptyList()
            val ux = (b.x - a.x) / long; val uy = (b.y - a.y) / long
            fun at(along: Double, out: Double) = Spot(a.x + ux * along + uy * side * out, a.y + uy * along - ux * side * out)
            val wall = a.point().let { (floor(it.longitude() * METRE).toInt() * 73856093) xor (floor(it.latitude() * METRE).toInt() * 19349663) }
            (0 until count).map { k ->
                val middle = CORNER + (long - 2 * CORNER) / count * (k + 0.5)
                Pane(wall xor (k * 83492791), listOf(at(middle, -DEEP), at(middle - WIDE / 2, OUT), at(middle + WIDE / 2, OUT)).let { if (side > 0) it else it.reversed() })
            }
        }
    }

    private fun lit(pane: Int, floor: Int): Boolean {
        val n = (pane xor (floor * 50331653)) * -1640531527
        return (n ushr 8) % 10 == 0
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
        private fun inside(ring: List<Spot>, at: Spot): Boolean {
            var odd = false
            ring.indices.forEach { i ->
                val a = ring[i]; val b = ring[(i + 1) % ring.size]
                if ((a.y > at.y) != (b.y > at.y) && at.x < (b.x - a.x) * (at.y - a.y) / (b.y - a.y) + a.x) odd = !odd
            }
            return odd
        }

        private val ROUND_TREE = Kind(4.0, false, listOf(Triple(0.4, 0.0, 2.8), Triple(1.45, 2.4, 3.1), Triple(2.0, 3.1, 4.7), Triple(1.3, 4.7, 5.8)))
        private val FIR = Kind(5.4, true, listOf(Triple(0.36, 0.0, 1.7), Triple(1.9, 1.5, 3.1), Triple(1.3, 3.1, 4.9), Triple(0.65, 4.9, 6.9)))
        private val SLIM = Kind(5.4, false, listOf(Triple(0.34, 0.0, 2.3), Triple(1.0, 2.0, 4.4), Triple(1.2, 4.4, 6.4), Triple(0.7, 6.4, 7.7)))
        private val BROAD = Kind(4.0, false, listOf(Triple(0.5, 0.0, 2.3), Triple(2.1, 2.1, 3.0), Triple(2.7, 3.0, 4.0), Triple(1.7, 4.0, 4.8)))
        /** How often each kind comes. */
        private val KINDS = listOf(ROUND_TREE, ROUND_TREE, ROUND_TREE, FIR, FIR, SLIM, BROAD, BROAD)
        private const val SIDES = 9
        /** One tree at most in a square of so many metres, and none farther away than this. */
        private const val GRID = 17.0
        private const val WOODS = 330.0
        private const val TREES = 40
        /** From the shore, and from the middle of a road or stream. */
        private const val WET = 4.0
        private const val CLEAR = 9.0
        /** Shadows fall to the north-east. */
        private const val SUN = PI / 6
        private const val SIGHT = 1.5
        /** So many steps of about a metre in one degree. */
        private const val METRE = 1e5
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
        /** From here on outlines are drawn coarser: by so much for each metre of distance. */
        private const val FAR_OFF = 350.0
        private const val FINE = 0.0015
        const val MOST = 1800
    }
}
