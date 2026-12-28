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
    fun walls(hs: List<House>): FeatureCollection = FeatureCollection.fromFeatures(hs.map { h -> Feature.fromGeometry(poly(h.rings.map { round(it, 1.1) })).apply { addNumberProperty("h", h.h); addNumberProperty("b", h.base); addNumberProperty("k", h.kind); addBooleanProperty("s", h.hides) } })

    /** A row of windows for each floor, none closer than 1.3 m to a corner, the ground or the roof. */
    fun windows(hs: List<House>, from: P, within: Double): Pair<FeatureCollection, Int> { var count = 0
        val out = hs.filter { it.h - it.base >= 6 && hypot((it.x0 + it.x1) / 2 - from.x, (it.y0 + it.y1) / 2 - from.y) < within }.flatMap { h ->
            val floors = floor((h.h - h.base - 1.4) / 3.0).toInt().coerceAtLeast(1); val step = (h.h - h.base - 1.4) / floors
            val boxes = h.rings.flatMapIndexed { ri, r -> val way = if ((area(r) > 0) == (ri == 0)) 1 else -1
                r.indices.flatMap { i -> val a = r[i]; val b = r[(i + 1) % r.size]; val l = hypot(b.x - a.x, b.y - a.y); val n = floor((l - 2.0) / 3.0).toInt()
                    if (n < 1) emptyList() else { val ux = (b.x - a.x) / l; val uy = (b.y - a.y) / l; val nx = uy * way; val ny = -ux * way; val d = (l - 2.0) / n
                        (0 until n).map { k -> val c = 1.0 + d * (k + .5); fun q(t: Double, o: Double) = P(a.x + ux * t + nx * o, a.y + uy * t + ny * o)
                            listOf(q(c - .72, -.12), q(c - .72, .07), q(c + .72, .07), q(c + .72, -.12)).let { if (way > 0) it else it.reversed() } } } } }
            (0 until floors).flatMap { f -> val z = h.base + .7 + step * f + (step - 1.65) / 2
                listOf(false, true).mapNotNull { lit -> val some = boxes.filterIndexed { i, _ -> (((i * 73856093) xor (f * 19349663) xor (h.x0 * 31).toInt()).let { (it xor (it ushr 11)) and 0x7fffffff } % 10 == 0) == lit }; count += some.size
                    if (some.isEmpty()) null else Feature.fromGeometry(MultiPolygon.fromPolygons(some.map { poly(listOf(it)) })).apply { addNumberProperty("b", z); addNumberProperty("h", z + 1.65); addBooleanProperty("l", lit); addBooleanProperty("s", h.hides) } } } }
        return FeatureCollection.fromFeatures(out) to count }

    /** Trees on green ground, ahead only: none close to the car, the way or a house. [near] ones are half gone. */
    fun trees(green: List<Feature>, hs: List<House>, way: List<P>, car: P, from: P, within: Double): Pair<FeatureCollection, Int> { val out = ArrayList<Feature>(); var count = 0; val seen = HashSet<Pair<Int, Int>>()
        green.flatMap { rings(it.geometry()) }.forEach { r -> val o = r[0]; val g = 17.0
            for (i in floor(o.minOf { it.x } / g).toInt()..ceil(o.maxOf { it.x } / g).toInt()) for (j in floor(o.minOf { it.y } / g).toInt()..ceil(o.maxOf { it.y } / g).toInt()) {
                val a = ((i * 73856093) xor (j * 19349663)).let { it xor (it ushr 13) } and 0xffff; if (a % 5 > 2) continue
                val x = (i + (a % 89) / 89.0 * .8) * g; val y = (j + (a % 97) / 97.0 * .8) * g
                if (hypot(x - from.x, y - from.y) > within || !inside(o, x, y) || r.drop(1).any { inside(it, x, y) } || !seen.add(i to j)) continue
                if (hs.any { x > it.x0 - 4 && x < it.x1 + 4 && y > it.y0 - 4 && y < it.y1 + 4 && (it.has(x, y) || (0..7).any { k -> it.has(x + 4 * cos(k * PI / 4), y + 4 * sin(k * PI / 4)) }) }) continue
                val d = hypot(x - car.x, y - car.y); if (d < 40 || way.any { hypot(it.x - x, it.y - y) < 11 }) continue
                val s = .8 + (a % 31) / 70.0; count++
                fun disc(rad: Double, z0: Double, z1: Double, part: Int) = out.add(Feature.fromGeometry(poly(listOf((0 until 10).map { k -> P(x + rad * s * cos(k * PI / 5), y + rad * s * sin(k * PI / 5)) }))).apply { addNumberProperty("b", z0 * s); addNumberProperty("h", z1 * s); addNumberProperty("p", part); addBooleanProperty("n", d < 65) })
                disc(.42, 0.0, 2.9, 0); disc(1.35, 2.5, 3.1, 1); disc(1.95, 3.1, 4.6, 1); disc(1.35, 4.6, 5.7, 2)
                // the shadow starts at the foot of the trunk and runs away from the sun
                val sx = sin(SHADE); val sy = cos(SHADE); val long = 4.2 * s
                val dark = (0..6).map { k -> val t = SHADE + PI / 2 + k * PI / 6; P(x + .5 * s * sin(t), y + .5 * s * cos(t)) } + (0..10).map { k -> val t = SHADE - PI / 2 + k * PI / 10; P(x + sx * long + 1.7 * s * sin(t), y + sy * long + 1.7 * s * cos(t)) }
                shades.add(Feature.fromGeometry(poly(listOf(dark))).apply { addBooleanProperty("n", d < 65) })
            } }
        return FeatureCollection.fromFeatures(out) to count }
    private val shades = ArrayList<Feature>()
    fun shade(): FeatureCollection = FeatureCollection.fromFeatures(shades)
    private companion object { const val SHADE = PI / 6 }
    fun dense(way: List<P>, gap: Double) = way.zipWithNext().flatMap { (a, b) -> val l = hypot(b.x - a.x, b.y - a.y); val n = ceil(l / gap).toInt().coerceAtLeast(1); (0 until n).map { P(a.x + (b.x - a.x) * it / n, a.y + (b.y - a.y) * it / n) } }
}
