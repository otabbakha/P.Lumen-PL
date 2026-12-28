package app.plumen.ui

import org.maplibre.geojson.*
import kotlin.math.*

/** Test only: houses, windows and trees worked out by the app itself, drawn by the map as its own shapes. */
internal class TmpCity(private val lat0: Double, private val lon0: Double) {
    private val mx = 111320 * cos(Math.toRadians(lat0)); private val my = 111320.0
    class P(val x: Double, val y: Double)
    private fun P.g() = Point.fromLngLat(lon0 + x / mx, lat0 + y / my)
    private fun m(p: Point) = P((p.longitude() - lon0) * mx, (p.latitude() - lat0) * my)
    fun m(lat: Double, lon: Double) = P((lon - lon0) * mx, (lat - lat0) * my)
    class House(val rings: List<List<P>>, val h: Double, val base: Double, val kind: Int) { var hides = false
        val x0 = rings[0].minOf { it.x }; val x1 = rings[0].maxOf { it.x }; val y0 = rings[0].minOf { it.y }; val y1 = rings[0].maxOf { it.y } }
    private fun inside(r: List<P>, x: Double, y: Double): Boolean { var c = false; var j = r.size - 1; for (i in r.indices) { val a = r[i]; val b = r[j]; if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) c = !c; j = i }; return c }
    private fun House.has(x: Double, y: Double) = x in x0..x1 && y in y0..y1 && inside(rings[0], x, y) && rings.drop(1).none { inside(it, x, y) }

    private fun rings(g: Geometry?): List<List<List<P>>> = when (g) {
        is Polygon -> listOf(g.coordinates()); is MultiPolygon -> g.coordinates(); else -> emptyList()
    }.map { poly -> poly.map { r -> clean(r.map { m(it) }) }.filter { it.size >= 3 } }.filter { it.isNotEmpty() }
    /** Without the closing point and points on a straight wall. */
    private fun clean(r: List<P>): List<P> { val a = r.dropLast(1).filterIndexed { i, p -> i == 0 || hypot(p.x - r[i - 1].x, p.y - r[i - 1].y) > .25 }
        return a.filterIndexed { i, p -> val q = a[(i + a.size - 1) % a.size]; val s = a[(i + 1) % a.size]; val u = hypot(p.x - q.x, p.y - q.y); val v = hypot(s.x - p.x, s.y - p.y); u > .01 && v > .01 && abs((p.x - q.x) * (s.y - p.y) - (p.y - q.y) * (s.x - p.x)) / (u * v) > .05 } }
    private fun area(r: List<P>): Double { var s = 0.0; for (i in r.indices) { val a = r[i]; val b = r[(i + 1) % r.size]; s += a.x * b.y - b.x * a.y }; return s / 2 }
    private fun round(r: List<P>, rad: Double): List<P> = r.indices.flatMap { i -> val p = r[i]; val q = r[(i + r.size - 1) % r.size]; val s = r[(i + 1) % r.size]
        val u = hypot(p.x - q.x, p.y - q.y); val v = hypot(s.x - p.x, s.y - p.y); val bend = ((p.x - q.x) * (s.x - p.x) + (p.y - q.y) * (s.y - p.y)) / (u * v)
        if (bend > .85) listOf(p) else { val d = minOf(rad, u * .4, v * .4); val a = P(p.x + (q.x - p.x) * d / u, p.y + (q.y - p.y) * d / u); val b = P(p.x + (s.x - p.x) * d / v, p.y + (s.y - p.y) * d / v)
            (0..4).map { k -> val t = k / 4.0; P((1 - t) * (1 - t) * a.x + 2 * t * (1 - t) * p.x + t * t * b.x, (1 - t) * (1 - t) * a.y + 2 * t * (1 - t) * p.y + t * t * b.y) } } }
    private fun poly(rs: List<List<P>>) = Polygon.fromLngLats(rs.map { r -> (r + r[0]).map { it.g() } })

    fun houses(fs: List<Feature>): List<House> { val seen = HashSet<Any>(); return fs.filter { it.getBooleanProperty("hide_3d") != true }.flatMap { f ->
        val real = maxOf(f.getNumberProperty("render_height")?.toDouble() ?: 5.0, 3.0); val h = if (real > 20) 20 + .4 * (real - 20) else real; val b0 = f.getNumberProperty("render_min_height")?.toDouble() ?: 0.0; val b = if (b0 > 20) 20 + .4 * (b0 - 20) else b0
        rings(f.geometry()).mapNotNull { r -> if (abs(area(r[0])) < 8 || !seen.add(Triple(Math.round(r[0].sumOf { it.x } * 2), Math.round(r[0].sumOf { it.y } * 2), Math.round(h * 10)))) null else House(r, h, b, (floor(real * 1.7).toInt()) % 4) } } }

    /** Marks the houses between the eye and the [way]: the line of sight of each point goes through them. */
    fun hide(hs: List<House>, way: List<P>, eye: P, high: Double) { val top = hs.maxOfOrNull { it.h } ?: return
        way.forEach { p -> val dx = eye.x - p.x; val dy = eye.y - p.y; val far = hypot(dx, dy); val near = hs.filter { !it.hides && it.x1 > minOf(p.x, eye.x) - 1 && it.x0 < maxOf(p.x, eye.x) + 1 && it.y1 > minOf(p.y, eye.y) - 1 && it.y0 < maxOf(p.y, eye.y) + 1 }
            var s = 0.0; while (s < far && high * s / far < top) { val x = p.x + dx * s / far; val y = p.y + dy * s / far; val z = high * s / far; near.forEach { if (!it.hides && z < it.h && it.has(x, y)) it.hides = true }; s += 1.5 } } }

    /** A low part that touches a see-through house belongs to it. */
    fun annex(hs: List<House>) { val main = hs.filter { it.hides }; hs.filter { h -> !h.hides && main.any { m -> h.h < m.h * .6 && h.x1 > m.x0 - 1 && h.x0 < m.x1 + 1 && h.y1 > m.y0 - 1 && h.y0 < m.y1 + 1 && (h.near(m) || m.near(h)) } }.forEach { it.hides = true } }
    private fun House.near(o: House) = rings[0].any { p -> o.has(p.x, p.y) || o.rings[0].let { r -> r.indices.any { i -> val a = r[i]; val b = r[(i + 1) % r.size]; val dx = b.x - a.x; val dy = b.y - a.y
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0); hypot(a.x + dx * t - p.x, a.y + dy * t - p.y) < 1 } } }
    fun walls(hs: List<House>, soft: Double = 1e9): FeatureCollection = FeatureCollection.fromFeatures(hs.map { h -> Feature.fromGeometry(poly(if (hypot((h.x0 + h.x1) / 2, (h.y0 + h.y1) / 2) > soft) h.rings else h.rings.map { round(it, 1.1) })).apply { addNumberProperty("h", h.h); addNumberProperty("b", h.base); addNumberProperty("k", h.kind); addBooleanProperty("s", h.hides) } })

    /** A row of windows for each floor, none closer than 1.3 m to a corner, the ground or the roof. */
    fun windows(hs: List<House>, from: P, within: Double, eye: P? = null, three: Boolean = false): Pair<FeatureCollection, Int> { var count = 0
        val out = hs.filter { it.h - it.base >= 6 && hypot((it.x0 + it.x1) / 2 - from.x, (it.y0 + it.y1) / 2 - from.y) < within }.flatMap { h ->
            val floors = floor((h.h - h.base - 1.4) / 3.0).toInt().coerceAtLeast(1); val step = (h.h - h.base - 1.4) / floors
            val boxes = h.rings.flatMapIndexed { ri, r -> val way = if ((area(r) > 0) == (ri == 0)) 1 else -1
                r.indices.flatMap { i -> val a = r[i]; val b = r[(i + 1) % r.size]; val l = hypot(b.x - a.x, b.y - a.y); val n = floor((l - 2.0) / 3.0).toInt()
                    if (n < 1 || eye != null && ((b.y - a.y) * (eye.x - a.x) - (b.x - a.x) * (eye.y - a.y)) * way < 0) emptyList() else { val ux = (b.x - a.x) / l; val uy = (b.y - a.y) / l; val nx = uy * way; val ny = -ux * way; val d = (l - 2.0) / n
                        (0 until n).map { k -> val c = 1.0 + d * (k + .5); fun q(t: Double, o: Double) = P(a.x + ux * t + nx * o, a.y + uy * t + ny * o)
                            (if (three) listOf(q(c, -.3), q(c - .72, .07), q(c + .72, .07)) else listOf(q(c - .72, -.12), q(c - .72, .07), q(c + .72, .07), q(c + .72, -.12))).let { if (way > 0) it else it.reversed() } } } } }
            (0 until floors).flatMap { f -> val z = h.base + .7 + step * f + (step - 1.65) / 2
                listOf(false, true).mapNotNull { lit -> val some = boxes.filterIndexed { i, _ -> (((i * 73856093) xor (f * 19349663) xor (h.x0 * 31).toInt()).let { (it xor (it ushr 11)) and 0x7fffffff } % 10 == 0) == lit }; count += some.size
                    if (some.isEmpty()) null else Feature.fromGeometry(MultiPolygon.fromPolygons(some.map { poly(listOf(it)) })).apply { addNumberProperty("b", z); addNumberProperty("h", z + 1.65); addBooleanProperty("l", lit); addBooleanProperty("s", h.hides) } } } }
        return FeatureCollection.fromFeatures(out) to count }

    /** Trees on green ground, ahead only: none close to the car, the way or a house. [near] ones are half gone. */
    fun trees(green: List<Feature>, hs: List<House>, way: List<P>, car: P, from: P, within: Double, rs: List<Road>, most: Int = 9999): Pair<FeatureCollection, Int> { val out = ArrayList<Feature>(); var count = 0; val seen = HashSet<Pair<Int, Int>>()
        green.flatMap { rings(it.geometry()) }.forEach { r -> val o = r[0]; val g = 17.0
            for (i in floor(o.minOf { it.x } / g).toInt()..ceil(o.maxOf { it.x } / g).toInt()) for (j in floor(o.minOf { it.y } / g).toInt()..ceil(o.maxOf { it.y } / g).toInt()) {
                val a = ((i * 73856093) xor (j * 19349663)).let { it xor (it ushr 13) } and 0xffff; if (a % 5 > 2) continue
                val x = (i + (a % 89) / 89.0 * .8) * g; val y = (j + (a % 97) / 97.0 * .8) * g
                if (hypot(x - from.x, y - from.y) > within || !inside(o, x, y) || r.drop(1).any { inside(it, x, y) } || !seen.add(i to j)) continue
                if (hs.any { x > it.x0 - 4 && x < it.x1 + 4 && y > it.y0 - 4 && y < it.y1 + 4 && (it.has(x, y) || (0..7).any { k -> it.has(x + 4 * cos(k * PI / 4), y + 4 * sin(k * PI / 4)) }) }) continue
                val d = hypot(x - car.x, y - car.y); if (d < 40 || way.any { hypot(it.x - x, it.y - y) < 11 } || !offRoad(rs, x, y) || count >= most) continue
                val s = .72 + (a % 37) / 68.0; count++; val kind = (a / 7) % 8; val tone = (a / 53) % 3
                fun disc(rad: Double, z0: Double, z1: Double, part: Int) = out.add(Feature.fromGeometry(poly(listOf((0 until 9).map { k -> val q = rad * s * (if (part == 0) 1.0 else .86 + ((a * (k + 3) * 31 + (z0 * 10).toInt() * 17) % 29) / 100.0); P(x + q * cos(k * PI / 4.5 + a), y + q * sin(k * PI / 4.5 + a)) }))).apply { addNumberProperty("b", z0 * s); addNumberProperty("h", z1 * s); addNumberProperty("p", if (part == 0) 0 else part + 2 * tone + (if (kind == 3 || kind == 4) 6 else 0)); addBooleanProperty("n", d < 65) })
                // four kinds: round, fir, slim and wide; the place decides, so a tree keeps its shape
                val wide = when (kind) { 0, 1, 2 -> { disc(.4, 0.0, 2.8, 0); disc(1.45, 2.4, 3.1, 1); disc(2.0, 3.1, 4.7, 1); disc(1.3, 4.7, 5.8, 2); 1.7 }
                    3, 4 -> { disc(.36, 0.0, 1.7, 0); disc(1.9, 1.5, 3.1, 1); disc(1.3, 3.1, 4.9, 1); disc(.65, 4.9, 6.9, 2); 1.6 }
                    5 -> { disc(.34, 0.0, 2.3, 0); disc(1.0, 2.0, 4.4, 1); disc(1.2, 4.4, 6.4, 1); disc(.7, 6.4, 7.7, 2); 1.1 }
                    else -> { disc(.5, 0.0, 2.3, 0); disc(2.1, 2.1, 3.0, 1); disc(2.7, 3.0, 4.0, 1); disc(1.7, 4.0, 4.8, 2); 2.3 } }
                // the shadow starts at the foot of the trunk and runs away from the sun
                val sx = sin(SHADE); val sy = cos(SHADE); val long = (if (kind in 3..5) 5.4 else 4.0) * s
                val dark = (0..6).map { k -> val t = SHADE + PI / 2 + k * PI / 6; P(x + .5 * s * sin(t), y + .5 * s * cos(t)) } + (0..10).map { k -> val t = SHADE - PI / 2 + k * PI / 10; P(x + sx * long + wide * s * sin(t), y + sy * long + wide * s * cos(t)) }
                shades.add(Feature.fromGeometry(poly(listOf(dark))).apply { addBooleanProperty("n", d < 65) })
            } }
        return FeatureCollection.fromFeatures(out) to count }
    private val shades = ArrayList<Feature>()
    fun shade(): FeatureCollection = FeatureCollection.fromFeatures(shades)
    private companion object { const val SHADE = PI / 6 }
    class Road(val pts: List<P>, val w: Double, val rank: Int, val mid: Boolean) { val x0 = pts.minOf { it.x }; val x1 = pts.maxOf { it.x }; val y0 = pts.minOf { it.y }; val y1 = pts.maxOf { it.y } }
    private fun turn(a: P, b: P, c: P): Double { val u = hypot(b.x - a.x, b.y - a.y); val v = hypot(c.x - b.x, c.y - b.y); return if (u < .01 || v < .01) 0.0 else acos((((b.x - a.x) * (c.x - b.x) + (b.y - a.y) * (c.y - b.y)) / (u * v)).coerceIn(-1.0, 1.0)) }
    /** A line without kinks: sharp corners get a small arc, all the rest one soft curve through the same points. */
    fun smooth(raw: List<P>, before: P? = null, after: P? = null): List<P> {
        val a = ArrayList<P>(); raw.forEach { if (a.isEmpty() || hypot(it.x - a.last().x, it.y - a.last().y) > .6) a += it }; if (a.size < 2) return raw
        val b = ArrayList<P>(); a.forEachIndexed { i, p -> if (i == 0 || i == a.size - 1 || turn(a[i - 1], p, a[i + 1]) < .75) b += p else { val q = a[i - 1]; val s = a[i + 1]; val u = hypot(p.x - q.x, p.y - q.y); val v = hypot(s.x - p.x, s.y - p.y); val d = minOf(9.0, u * .45, v * .45)
            val f = P(p.x + (q.x - p.x) * d / u, p.y + (q.y - p.y) * d / u); val g = P(p.x + (s.x - p.x) * d / v, p.y + (s.y - p.y) * d / v)
            for (k in 0..4) { val t = k / 4.0; b += P((1 - t) * (1 - t) * f.x + 2 * t * (1 - t) * p.x + t * t * g.x, (1 - t) * (1 - t) * f.y + 2 * t * (1 - t) * p.y + t * t * g.y) } } }
        fun unit(p: P, q: P): P { val l = hypot(q.x - p.x, q.y - p.y).coerceAtLeast(.001); return P((q.x - p.x) / l, (q.y - p.y) / l) }
        val dir = b.indices.map { i -> val q = if (i > 0) b[i - 1] else before; val s = if (i < b.size - 1) b[i + 1] else after; val p = b[i]
            if (q == null) unit(p, s!!) else if (s == null) unit(q, p) else { val u = unit(q, p); val v = unit(p, s); val l1 = hypot(p.x - q.x, p.y - q.y); val l2 = hypot(s.x - p.x, s.y - p.y); unit(P(0.0, 0.0), P(u.x * l2 + v.x * l1, u.y * l2 + v.y * l1)) } }
        val out = arrayListOf(b[0]); for (i in 0 until b.size - 1) { val p = b[i]; val q = b[i + 1]; val l = hypot(q.x - p.x, q.y - p.y); val n = ceil(l / 5).toInt().coerceIn(1, 40)
            for (k in 1..n) { val t = k.toDouble() / n; val h0 = 2 * t * t * t - 3 * t * t + 1; val h1 = t * t * t - 2 * t * t + t; val h2 = -2 * t * t * t + 3 * t * t; val h3 = t * t * t - t * t
                out += P(h0 * p.x + h1 * l * dir[i].x + h2 * q.x + h3 * l * dir[i + 1].x, h0 * p.y + h1 * l * dir[i].y + h2 * q.y + h3 * l * dir[i + 1].y) } }
        return out }
    /** [by] metres to the right of a line. */
    fun aside(l: List<P>, by: (Double) -> Double): List<P> { var s = 0.0; return l.indices.map { i -> val q = l[maxOf(0, i - 1)]; val n = l[minOf(l.size - 1, i + 1)]; val d = hypot(n.x - q.x, n.y - q.y).coerceAtLeast(.001); if (i > 0) s += hypot(l[i].x - q.x, l[i].y - q.y); val o = by(s); P(l[i].x + (n.y - q.y) / d * o, l[i].y - (n.x - q.x) / d * o) } }
    private fun lines(g: Geometry?): List<List<P>> = when (g) { is LineString -> listOf(g.coordinates()); is MultiLineString -> g.coordinates(); else -> emptyList() }.map { l -> l.map { m(it.latitude(), it.longitude()) } }
    fun roads(fs: List<Feature>): List<Road> { class Raw(val pts: List<P>, val w: Double, val rank: Int, val mid: Boolean)
        val raw = fs.flatMap { f -> val k = f.getStringProperty("class"); val one = f.getNumberProperty("oneway")?.toInt() ?: 0; val ramp = f.getNumberProperty("ramp")?.toInt() == 1
            val rank = listOf("service", "minor", "tertiary", "secondary", "primary", "trunk", "motorway").indexOf(if (k == "busway") "minor" else k)
            if (rank < 0 || f.getStringProperty("brunnel") == "tunnel") emptyList() else { val full = listOf(3.5, 5.5, 7.0, 9.5, 11.0, 11.0, 11.5)[rank]
                val w = if (ramp) 5.5 else if (one != 0 && rank in 1..4) minOf(full, 7.0) * .85 else full; lines(f.geometry()).filter { it.size > 1 }.map { Raw(it, w, rank, one == 0 && rank in 2..5 && !ramp) } } }
        fun key(p: P) = Math.round(p.x) * 1000003L + Math.round(p.y)
        val ends = HashMap<Long, MutableList<P>>(); raw.forEach { ends.getOrPut(key(it.pts[0])) { ArrayList() }.add(it.pts[1]); ends.getOrPut(key(it.pts.last())) { ArrayList() }.add(it.pts[it.pts.size - 2]) }
        fun next(end: P, from: P) = ends[key(end)].orEmpty().filter { hypot(it.x - from.x, it.y - from.y) > .5 }.minByOrNull { turn(from, end, it) }?.takeIf { turn(from, end, it) < .6 }
        // a piece cut at the edge of a map tile goes on to the next real point of its other half, so both draw the same curve
        fun on(r: Raw, l: List<P>): Pair<P, P?>? { val p = l.last(); val v = l[l.size - 2]; val u = hypot(p.x - v.x, p.y - v.y).coerceAtLeast(.01)
            raw.forEach { o -> if (o !== r && o.rank == r.rank && o.w == r.w) for (i in 0 until o.pts.size - 1) { val a = o.pts[i]; val b = o.pts[i + 1]; if (p.x < minOf(a.x, b.x) - 1 || p.x > maxOf(a.x, b.x) + 1 || p.y < minOf(a.y, b.y) - 1 || p.y > maxOf(a.y, b.y) + 1) continue
                val dx = b.x - a.x; val dy = b.y - a.y; val q = hypot(dx, dy).coerceAtLeast(.01); if (abs(dx * (p.y - a.y) - dy * (p.x - a.x)) / q > .7) continue
                val co = ((p.x - v.x) * dx + (p.y - v.y) * dy) / (u * q); if (abs(co) < .995) continue
                val t = if (co > 0) b else a; if (hypot(t.x - p.x, t.y - p.y) < .7) continue; return t to o.pts.getOrNull(if (co > 0) i + 2 else i - 1) } }
            return null }
        fun alone(p: P) = (ends[key(p)]?.size ?: 0) < 2
        return raw.map { r -> var l = r.pts; var after = next(l.last(), l[l.size - 2]); var before = next(l[0], l[1])
            if (alone(l.last())) on(r, l)?.let { (t, n) -> l = l.dropLast(1) + t; after = n }
            if (alone(l[0])) on(r, l.reversed())?.let { (t, n) -> l = listOf(t) + l.drop(1); before = n }
            Road(smooth(l, before, after), r.w, r.rank, r.mid) } }
    /** Two map tiles both hold what lies at their border: each stretch only once. */
    private fun once(rs: List<Road>): List<Road> { class S(val a: P, val b: P, val rank: Int, val w: Double); val grid = HashMap<Long, ArrayList<S>>(); fun cell(x: Int, y: Int) = x * 4000037L + y
        fun held(p: P, r: Road): Boolean { val i = floor(p.x / 12).toInt(); val j = floor(p.y / 12).toInt(); for (di in -1..1) for (dj in -1..1) grid[cell(i + di, j + dj)]?.forEach { s -> if (s.rank == r.rank && s.w == r.w) { val dx = s.b.x - s.a.x; val dy = s.b.y - s.a.y
            val t = (((p.x - s.a.x) * dx + (p.y - s.a.y) * dy) / (dx * dx + dy * dy).coerceAtLeast(.0001)).coerceIn(0.0, 1.0); if (hypot(s.a.x + dx * t - p.x, s.a.y + dy * t - p.y) < 3.0) return true } }; return false }
        return rs.sortedByDescending { it.pts.size }.flatMap { r -> val off = r.pts.map { held(it, r) }; val out = ArrayList<Road>(); var i = 0
            while (i < off.size) { if (off[i]) { i++; continue }; var j = i; while (j + 1 < off.size && !off[j + 1]) j++; val part = r.pts.subList(maxOf(0, i - 1), minOf(off.size, j + 2)).toList(); if (part.size > 1) out += Road(part, r.w, r.rank, r.mid); i = j + 1 }
            out.forEach { q -> q.pts.zipWithNext().forEach { (a, b) -> val s = S(a, b, r.rank, r.w); setOf(cell(floor(a.x / 12).toInt(), floor(a.y / 12).toInt()), cell(floor(b.x / 12).toInt(), floor(b.y / 12).toInt())).forEach { grid.getOrPut(it) { ArrayList() }.add(s) } } }
            out } }
    /** From one width to another along a line. */
    fun narrow(l: List<P>, from: Double, to: Double, over: Double): List<Road> { var s = 0.0; val out = ArrayList<Road>(); for (i in 0 until l.size - 1) { if (s >= over) break; out += Road(listOf(l[i], l[i + 1]), from + (to - from) * s / over, 6, false); s += hypot(l[i + 1].x - l[i].x, l[i + 1].y - l[i].y) }; return out }
    fun roadShapes(rs: List<Road>, lanes: List<List<P>>): FeatureCollection = FeatureCollection.fromFeatures(rs.map { r -> Feature.fromGeometry(LineString.fromLngLats(r.pts.map { it.g() })).apply { addNumberProperty("w", r.w); addNumberProperty("r", r.rank); addBooleanProperty("m", false) } } +
        once(rs.filter { it.mid }).map { r -> Feature.fromGeometry(LineString.fromLngLats(r.pts.map { it.g() })).apply { addNumberProperty("w", 0); addNumberProperty("r", 10); addBooleanProperty("m", true) } } +
        lanes.map { l -> Feature.fromGeometry(LineString.fromLngLats(l.map { it.g() })).apply { addNumberProperty("w", 0); addNumberProperty("r", 9); addBooleanProperty("m", false) } })
    fun offRoad(rs: List<Road>, x: Double, y: Double) = rs.none { r -> val far = r.w / 2 + 4; x > r.x0 - far && x < r.x1 + far && y > r.y0 - far && y < r.y1 + far && r.pts.zipWithNext().any { (a, b) -> val dx = b.x - a.x; val dy = b.y - a.y; val t = (((x - a.x) * dx + (y - a.y) * dy) / (dx * dx + dy * dy).coerceAtLeast(.0001)).coerceIn(0.0, 1.0); hypot(a.x + dx * t - x, a.y + dy * t - y) < far } }
    fun geo(p: P): Point = p.g()
    fun dense(way: List<P>, gap: Double) = way.zipWithNext().flatMap { (a, b) -> val l = hypot(b.x - a.x, b.y - a.y); val n = ceil(l / gap).toInt().coerceAtLeast(1); (0 until n).map { P(a.x + (b.x - a.x) * it / n, a.y + (b.y - a.y) * it / n) } }
}
