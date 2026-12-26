package app.plumen.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A plain car of a few soft faces for the tilted map, in the colours of the real one. The map library
 * cannot show models, so the car is drawn as a picture for each view: no files, and any colour.
 *
 * Sizes are in metres: x to the front, y up, z to the right, the ground below the middle at 0.
 */
internal object Car3D {
    private class V(val x: Double, val y: Double, val z: Double)

    private enum class Part { BODY, ROOF, GLASS, DARK, TYRE, RIM, TAIL, HEAD }

    /** A flat face; [normal] points out of the car. */
    private class Face(val part: Part, val points: List<V>, inside: V) {
        val normal: V

        init {
            // Newell's way also takes hollow shapes such as the side with its wheel arches.
            var x = 0.0; var y = 0.0; var z = 0.0
            for (i in points.indices) {
                val a = points[i]; val b = points[(i + 1) % points.size]
                x += (a.y - b.y) * (a.z + b.z); y += (a.z - b.z) * (a.x + b.x); z += (a.x - b.x) * (a.y + b.y)
            }
            val out = if (x * (points[0].x - inside.x) + y * (points[0].y - inside.y) + z * (points[0].z - inside.z) < 0) -1 else 1
            val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-9) * out
            normal = V(x / l, y / l, z / l)
        }
    }

    private const val HALF = 0.83
    private const val REAR_WHEEL = -1.08
    private const val FRONT_WHEEL = 1.12

    private val faces: List<Face> by lazy { build() }

    private fun build(): List<Face> {
        val out = mutableListOf<Face>()
        val middle = V(0.0, 0.8, 0.0)
        fun add(part: Part, vararg p: V, inside: V = middle) { out += Face(part, p.toList(), inside) }

        /** [outline] as wide as twice [half], its edges broken by [bevel]; [dark] sides belong to the wheel arches. */
        fun solid(outline: List<Pair<Double, Double>>, half: Double, bevel: Double, part: Part, dark: (Int) -> Boolean = { false }) {
            val wide = grow(outline, bevel)
            for (side in listOf(-1, 1)) out += Face(part, outline.map { V(it.first, it.second, side * (half + bevel)) }, middle)
            for (i in outline.indices) {
                val j = (i + 1) % outline.size
                val (ax, ay) = wide[i]; val (bx, by) = wide[j]
                val l = hypot(bx - ax, by - ay).coerceAtLeast(1e-9)
                // Where the outline runs against the clock, outside is to its right.
                val behind = V((ax + bx) / 2 - (by - ay) / l, (ay + by) / 2 + (bx - ax) / l, 0.0)
                val p = if (dark(i)) Part.DARK else part
                add(p, V(ax, ay, -half), V(bx, by, -half), V(bx, by, half), V(ax, ay, half), inside = behind)
                for (side in listOf(-1, 1)) {
                    val (cx, cy) = outline[i]; val (dx, dy) = outline[j]
                    add(p, V(ax, ay, side * half), V(bx, by, side * half), V(dx, dy, side * (half + bevel)), V(cx, cy, side * (half + bevel)), inside = behind)
                }
            }
        }

        // The arches run from the back to the front over the wheel, the rest goes against the clock.
        fun arch(x: Double) = (0..STEPS).map { i -> (PI - PI * i / STEPS).let { x + 0.5 * cos(it) to 0.4 + 0.5 * sin(it) } }
        val body = listOf(-1.72 to 0.4) + arch(REAR_WHEEL) + arch(FRONT_WHEEL) +
            listOf(1.74 to 0.4, 1.8 to 0.62, 1.76 to 0.9, 1.5 to 1.0, 0.72 to 1.08, -1.66 to 1.1, -1.74 to 0.8)
        solid(body, HALF, 0.08, Part.BODY) { it in 1..STEPS || it in STEPS + 2..2 * STEPS + 1 }
        solid(listOf(0.74 to 1.05, 0.3 to 1.66, -1.36 to 1.68, -1.62 to 1.08), HALF - 0.1, 0.07, Part.ROOF)

        for (side in listOf(-1, 1)) {
            val z = side * (HALF - 0.1 + 0.075)
            add(Part.GLASS, V(0.58, 1.12, z), V(0.24, 1.58, z), V(-0.42, 1.59, z), V(-0.42, 1.12, z))
            add(Part.GLASS, V(-0.54, 1.12, z), V(-0.54, 1.59, z), V(-1.3, 1.6, z), V(-1.5, 1.13, z))
        }
        /** A window across the car on the slope from [a] to [b], with [free] of it left at both ends. */
        fun across(a: Pair<Double, Double>, b: Pair<Double, Double>, wide: Double, free: Double) {
            val dx = b.first - a.first; val dy = b.second - a.second; val l = hypot(dx, dy)
            val nx = (if (a.first > 0) 1 else -1) * abs(dy / l) * 0.076; val ny = abs(dx / l) * 0.076
            fun at(t: Double, z: Double) = V(a.first + dx * t + nx, a.second + dy * t + ny, z)
            val t = free / l
            add(Part.GLASS, at(t, -wide), at(1 - t, -wide), at(1 - t, wide), at(t, wide))
        }
        across(0.74 to 1.05, 0.3 to 1.66, 0.62, 0.07)
        across(-1.62 to 1.08, -1.36 to 1.68, 0.6, 0.08)

        for (side in listOf(-1, 1)) {
            fun lamp(part: Part, x: Double, y: Double, z: Double) =
                add(part, V(x, y - 0.065, z - 0.18), V(x, y + 0.065, z - 0.18), V(x, y + 0.065, z + 0.18), V(x, y - 0.065, z + 0.18))
            lamp(Part.TAIL, -1.83, 0.92, side * 0.56)
            lamp(Part.HEAD, 1.885, 0.78, side * 0.54)
            for (x in listOf(REAR_WHEEL, FRONT_WHEEL)) {
                fun ring(r: Double, z: Double) = (0 until 24).map { V(x + r * cos(it * PI / 12), 0.42 + r * sin(it * PI / 12), z) }
                val outer = side * (HALF + 0.06); val inner = side * (HALF - 0.18)
                val hub = V(x, 0.42, side * (HALF - 0.06))
                val a = ring(0.4, outer); val b = ring(0.4, inner)
                out += Face(Part.TYRE, a, hub)
                out += Face(Part.RIM, ring(0.23, outer + side * 0.005), hub)
                for (i in a.indices) { val j = (i + 1) % a.size; add(Part.TYRE, a[i], a[j], b[j], b[i], inside = hub) }
            }
        }
        return out
    }

    private const val STEPS = 10

    /** An outline that runs against the clock, [by] wider on all sides. */
    private fun grow(p: List<Pair<Double, Double>>, by: Double) = p.indices.map { i ->
        val a = p[(i + p.size - 1) % p.size]; val b = p[i]; val c = p[(i + 1) % p.size]
        val l1 = hypot(b.first - a.first, b.second - a.second).coerceAtLeast(1e-9); val l2 = hypot(c.first - b.first, c.second - b.second).coerceAtLeast(1e-9)
        val nx = (b.second - a.second) / l1 + (c.second - b.second) / l2; val ny = -(b.first - a.first) / l1 - (c.first - b.first) / l2
        val s = by * 2 / max(nx * nx + ny * ny, 1.0)
        b.first + nx * s to b.second + ny * s
    }

    /**
     * The car as [size] by [size] pixels (ARGB), its place on the ground in the middle; one metre is [scale]
     * pixels. [turn]: degrees to the right of "away from the viewer". [tilt]: 0 is from above, 90 from the side.
     * [rough]: four times as quick, with hard edges.
     */
    fun draw(size: Int, scale: Double, turn: Double, tilt: Double, body: Int, roof: Int, rough: Boolean = false): IntArray {
        // Else drawn at twice the size, so that the edges are smooth.
        val fine = if (rough) 1 else 2
        val n = size * fine
        val color = IntArray(n * n); val depth = FloatArray(n * n) { Float.NEGATIVE_INFINITY }
        val a = turn * PI / 180; val t = tilt * PI / 180
        val ca = cos(a); val sa = sin(a); val ct = cos(t); val st = sin(t); val s = scale * fine
        fun right(v: V) = v.x * sa + v.z * ca
        fun away(v: V) = v.x * ca - v.z * sa
        for (f in faces) {
            // Towards the viewer, else it is hidden by the car itself.
            val nr = right(f.normal); val nu = away(f.normal) * ct + f.normal.y * st; val nd = f.normal.y * ct - away(f.normal) * st
            if (nd < 0.02) continue
            val xs = DoubleArray(f.points.size) { n / 2.0 + right(f.points[it]) * s }
            val ys = DoubleArray(f.points.size) { n / 2.0 - (away(f.points[it]) * ct + f.points[it].y * st) * s }
            val d0 = f.points[0].let { it.y * ct - away(it) * st } * s
            val paint = shade(f, nr, nu, body, roof)
            val cross = DoubleArray(xs.size)
            for (y in max(0, floor(ys.min()).toInt())..min(n - 1, ceil(ys.max()).toInt())) {
                val yy = y + 0.5
                var k = 0
                for (i in xs.indices) {
                    val j = if (i + 1 == xs.size) 0 else i + 1
                    if (ys[i] <= yy != ys[j] <= yy) cross[k++] = xs[i] + (yy - ys[i]) / (ys[j] - ys[i]) * (xs[j] - xs[i])
                }
                cross.sort(0, k)
                for (i in 0 until k - 1 step 2) for (x in max(0, ceil(cross[i] - 0.5).toInt())..min(n - 1, floor(cross[i + 1] - 0.5).toInt())) {
                    // The plane of the face: nr·x + nu·y + nd·d stays the same.
                    val d = (d0 - (nr * (x + 0.5 - xs[0]) - nu * (yy - ys[0])) / nd).toFloat()
                    val at = y * n + x
                    if (d > depth[at]) { depth[at] = d; color[at] = paint }
                }
            }
        }
        if (rough) return color
        return IntArray(size * size) { i ->
            val at = i / size * 2 * n + i % size * 2
            mean(color[at], color[at + 1], color[at + n], color[at + n + 1])
        }
    }

    /** Light from the sky, a little more from the upper left of the viewer; lamps shine by themselves. */
    private fun shade(f: Face, nr: Double, nu: Double, body: Int, roof: Int): Int {
        val base = when (f.part) {
            Part.BODY -> body
            Part.ROOF -> roof
            Part.GLASS -> 0xFF14202E.toInt()
            Part.DARK -> 0xFF0B0C0E.toInt()
            Part.TYRE -> 0xFF2A2C30.toInt()
            Part.RIM -> 0xFFC4C9D0.toInt()
            Part.TAIL -> return 0xFFFF4A3C.toInt()
            Part.HEAD -> return 0xFFFFF6E0.toInt()
        }
        val sky = f.normal.y.coerceAtLeast(0.0)
        val light = 0.68 + 0.26 * sky + 0.12 * (nu * 0.6 - nr * 0.8)
        // Also black paint shines a little.
        val shine = if (f.part == Part.DARK) 0.0 else 12 + 26 * sky + 10 * (-nr).coerceAtLeast(0.0)
        fun part(shift: Int) = ((base shr shift and 255) * light + shine).toInt().coerceIn(0, 255)
        return 0xFF shl 24 or (part(16) shl 16) or (part(8) shl 8) or part(0)
    }

    private fun mean(a: Int, b: Int, c: Int, d: Int): Int {
        val solid = (a ushr 24 and 1) + (b ushr 24 and 1) + (c ushr 24 and 1) + (d ushr 24 and 1)
        if (solid == 0) return 0
        fun part(s: Int) = ((a shr s and 255) + (b shr s and 255) + (c shr s and 255) + (d shr s and 255)) / solid
        return (255 * solid / 4 shl 24) or (part(16) shl 16) or (part(8) shl 8) or part(0)
    }
}
