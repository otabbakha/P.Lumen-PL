package app.plumen.domain

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** A place on a picture, as fractions of its width and height. */
data class Spot(val x: Float, val y: Float)

/**
 * A rim on a car picture, an oval when seen at an angle: middle at [x], [y] (fractions of width and
 * height), half as high as [r] (fraction of the width), [slim] times as wide as high, turned by [tilt] radians.
 */
data class Wheel(val x: Float, val y: Float, val r: Float, val slim: Float = 1f, val tilt: Float = 0f) {
    /** [n] places on the edge, [grow] times as far out; [ratio]: width by height of the picture. */
    fun edge(n: Int, ratio: Float, grow: Float = 1f): List<Spot> = (0 until n).map {
        val a = (it + 0.5) * 2 * PI / n
        val u = grow * r * slim * cos(a).toFloat(); val v = grow * r * sin(a).toFloat()
        Spot(x + u * cos(tilt) - v * sin(tilt), y + (u * sin(tilt) + v * cos(tilt)) * ratio)
    }

    companion object {
        const val MIN_SPOTS = 4
        const val MAX_SPOTS = 16

        /** The points on the edge of both rims, "x,y;x,y;…|x,y;x,y;…"; anything else = none. */
        fun parse(s: String): List<List<Spot>> = s.split('|').map { rim ->
            rim.split(';').mapNotNull { p ->
                val v = p.split(',').mapNotNull { it.trim().toFloatOrNull() }
                if (v.size == 2 && v[0] in 0f..1f && v[1] in 0f..1f) Spot(v[0], v[1]) else null
            }
        }.takeIf { rims -> rims.size == 2 && rims.all { it.size in MIN_SPOTS..MAX_SPOTS } }.orEmpty()

        fun text(rims: List<List<Spot>>) = rims.joinToString("|") { rim -> rim.joinToString(";") { "%.4f,%.4f".format(Locale.US, it.x, it.y) } }

        /**
         * The oval that fits [spots] on the edge of a rim best (least squares); null when they make none.
         * Four leave open how far it is tilted, so a tilt has to be worth it.
         */
        fun through(spots: List<Spot>, ratio: Float): Wheel? {
            if (spots.size < MIN_SPOTS || ratio <= 0f) return null
            // In widths of the picture, around the middle of the spots and about 1 in size.
            val mx = spots.sumOf { it.x.toDouble() } / spots.size; val my = spots.sumOf { it.y.toDouble() / ratio } / spots.size
            val size = spots.sumOf { hypot(it.x - mx, it.y / ratio - my) } / spots.size
            if (size < 1e-4) return null
            // a·u² + b·v² + c·u·v + d·u + e·v = 1
            val m = Array(5) { DoubleArray(6) }
            for (s in spots) {
                val u = (s.x - mx) / size; val v = (s.y / ratio - my) / size
                val row = doubleArrayOf(u * u, v * v, u * v, u, v, 1.0)
                for (i in 0 until 5) for (j in 0 until 6) m[i][j] += row[i] * row[j]
            }
            m[2][2] += 0.01
            val (a, b, c, d, e) = solve(m) ?: return null
            val det = 4 * a * b - c * c
            if (a <= 0 || b <= 0 || det <= 1e-6) return null
            val u = (c * e - 2 * b * d) / det; val v = (c * d - 2 * a * e) / det
            val scale = 1 + a * u * u + b * v * v + c * u * v
            val half = hypot(a - b, c) / 2; val mid = (a + b) / 2
            if (scale <= 0 || mid - half <= 0) return null
            val short = sqrt(scale / (mid + half)); val long = sqrt(scale / (mid - half))
            // The short axis lies at this angle; the tilt is counted from the axis that is closer to level.
            val angle = atan2(c, a - b) / 2
            val level = abs(angle) <= PI / 4
            val wide = if (level) short else long; val high = if (level) long else short
            val tilt = if (level) angle else if (angle > 0) angle - PI / 2 else angle + PI / 2
            val w = Wheel((mx + u * size).toFloat(), ((my + v * size) * ratio).toFloat(), (high * size).toFloat(), (wide / high).toFloat(), tilt.toFloat())
            return w.takeIf { it.x in 0f..1f && it.y in 0f..1f && it.r in 0.01f..0.2f && it.slim in 0.2f..2f }
        }

        /** Gauss with pivots; the last column is the right side. Null when there is no single answer. */
        private fun solve(m: Array<DoubleArray>): DoubleArray? {
            val n = m.size
            for (i in 0 until n) {
                val p = (i until n).maxBy { abs(m[it][i]) }
                if (abs(m[p][i]) < 1e-9) return null
                val t = m[i]; m[i] = m[p]; m[p] = t
                for (k in 0 until n) if (k != i) {
                    val f = m[k][i] / m[i][i]
                    for (j in i..n) m[k][j] -= f * m[i][j]
                }
            }
            return DoubleArray(n) { m[it][n] / m[it][it] }
        }
    }
}

/** What can be read from a car picture that is cut out and trimmed; pixels as ARGB. */
object CarSide {
    /** Seen from the side a car is at least this much longer than high. */
    const val RATIO = 2.1f

    /** Where to look for wheels that were not found. */
    val USUAL = listOf(Spot(0.18f, 0.72f), Spot(0.75f, 0.76f))

    private fun lum(c: Int) = 0.3f * (c shr 16 and 255) + 0.59f * (c shr 8 and 255) + 0.11f * (c and 255)

    /**
     * Both rims of a car seen from the side or at a slight angle: ovals that are bright inside and evenly
     * dark around (the tyre), of about the same size. Null when nothing fits. Best at about 360 pixels width.
     */
    fun wheels(px: IntArray, w: Int, h: Int): List<Wheel>? {
        if (h < 60 || w < h * RATIO) return null
        // What is not car counts as dark as a tyre: its edge is no rim.
        val light = FloatArray(px.size) { if ((px[it] ushr 24) > 200) lum(px[it]) else 0f }
        val n = 48
        val co = FloatArray(n) { cos(it * 2 * PI / n).toFloat() }; val si = FloatArray(n) { sin(it * 2 * PI / n).toFloat() }
        class Oval(val x: Float, val y: Float, val r: Float, val slim: Float, val tilt: Float) {
            val score: Float
            init {
                val ct = cos(tilt); val st = sin(tilt)
                fun at(i: Int, out: Float): Float {
                    val u = (r * slim + out * maxOf(slim, 0.6f)) * co[i]; val v = (r + out) * si[i]
                    return light[(y + u * st + v * ct + 0.5f).toInt().coerceIn(0, h - 1) * w + (x + u * ct - v * st + 0.5f).toInt().coerceIn(0, w - 1)]
                }
                var edge = 0f; var sum = 0f; var squares = 0f
                for (i in 0 until n) {
                    edge += (at(i, -2f) - at(i, 2f)).coerceIn(-20f, 60f)
                    // Twice, as a tyre is wide: the edge of the tyre itself is no rim.
                    for (o in 3..6 step 3) { val c = at(i, o.toFloat()); sum += c; squares += c * c }
                }
                val mean = sum / (2 * n)
                score = edge / n - 0.3f * sqrt((squares / (2 * n) - mean * mean).coerceAtLeast(0f))
            }
        }
        fun best(from: Float, to: Float, r: Int): Oval {
            var top: Oval? = null
            for (slim in 5..10) for (x in (from * w).toInt()..(to * w).toInt() step 2) for (y in h / 2..(0.88f * h).toInt() step 2) {
                val o = Oval(x.toFloat(), y.toFloat(), r.toFloat(), slim / 10f, 0f)
                if (top == null || o.score > top.score) top = o
            }
            // From there in smaller and smaller steps, now also tilted.
            var o = top!!
            var step = 1f
            repeat(3) {
                for (turn in 0 until 40) {
                    val near = listOf(-step, step).flatMap { d ->
                        listOf(
                            Oval(o.x + d, o.y, o.r, o.slim, o.tilt), Oval(o.x, o.y + d, o.r, o.slim, o.tilt), Oval(o.x, o.y, o.r + d, o.slim, o.tilt),
                            Oval(o.x, o.y, o.r, (o.slim + d * 0.05f).coerceIn(0.4f, 1.05f), o.tilt), Oval(o.x, o.y, o.r, o.slim, (o.tilt + d * 0.08f).coerceIn(-0.35f, 0.35f)),
                        )
                    }.maxBy { it.score }
                    if (near.score <= o.score + 1e-4f) break
                    o = near
                }
                step /= 2
            }
            return o
        }
        val sizes = (0.12f * h).toInt()..(0.2f * h).toInt()
        val left = sizes.map { best(0.04f, 0.48f, it) }.filter { it.score >= CLEAR }
        val right = sizes.map { best(0.52f, 0.96f, it) }.filter { it.score >= CLEAR }
        // The nearer wheel looks bigger, but not by much.
        return left.flatMap { a -> right.filter { it.x - a.x >= 0.42f * w }.map { a to it } }
            .maxByOrNull { (a, b) -> a.score + b.score - 200 * (abs(ln(a.r / b.r)) - 0.18f).coerceAtLeast(0f) }
            ?.toList()?.map { Wheel(it.x / w, it.y / h, it.r / w, it.slim, it.tilt) }
    }

    /** How clear a rim has to stand out from its tyre. */
    private const val CLEAR = 25f

    /**
     * The charging flap around the tapped place, as 8 points on its edge. The gap around it is looked for in
     * all directions, then again from the middle of what was found, as a finger is never quite in the middle.
     * Without a clear edge (black cars) it is a flap of the usual size where the tap was.
     */
    fun flap(px: IntArray, w: Int, h: Int, x: Float, y: Float): List<Spot> {
        val usual = 0.021f * w
        fun light(fx: Float, fy: Float): Float {
            val xi = fx.toInt(); val yi = fy.toInt()
            return if (xi in 0 until w && yi in 0 until h && (px[yi * w + xi] ushr 24) > 200) lum(px[yi * w + xi]) else 0f
        }
        val n = 48
        var cx = x * w; var cy = y * h; var hw = usual; var hh = usual
        var clear = true
        for (round in 0 until 4) {
            val away = FloatArray(n) { i ->
                val c = cos(i * 2 * PI / n).toFloat(); val s = sin(i * 2 * PI / n).toFloat()
                var best = 6f; var at = -1f; var r = 0.008f * w
                while (r < 0.055f * w) {
                    val step = abs(light(cx + c * (r + 1.5f), cy + s * (r + 1.5f)) - light(cx + c * (r - 1.5f), cy + s * (r - 1.5f)))
                    // Further out only for something much clearer: behind the gap comes the end of the panel.
                    if (step > best * 1.15f + 2f) { best = step; at = r + 1.5f }
                    r += 0.5f
                }
                at
            }
            // How far it is to each of the four sides, from the directions that meet it nearly straight.
            fun side(middle: Int): Float? {
                val hits = (-n / 12..n / 12).mapNotNull { d -> away[(middle + d + n) % n].takeIf { it > 0 }?.let { it * cos(d * 2 * PI / n).toFloat() } }.sorted()
                return if (hits.size > n / 12) hits[hits.size / 2] else null
            }
            val right = side(0); val down = side(n / 4); val left = side(n / 2); val up = side(3 * n / 4)
            if (right == null || down == null || left == null || up == null) { clear = false; break }
            cx += (right - left) / 2; cy += (down - up) / 2
            hw = (right + left) / 2; hh = (down + up) / 2
        }
        val fits = clear && hw in 0.011f * w..0.045f * w && hh in 0.011f * w..0.045f * w && hw / hh in 0.55f..1.8f &&
            hypot(cx - x * w, cy - y * h) < 0.04f * w
        if (!fits) { cx = x * w; cy = y * h; hw = usual; hh = usual }
        return listOf(-1f to -CORNER, -CORNER to -1f, CORNER to -1f, 1f to -CORNER, 1f to CORNER, CORNER to 1f, -CORNER to 1f, -1f to CORNER)
            .map { (u, v) -> Spot(((cx + u * hw) / w).coerceIn(0f, 1f), ((cy + v * hh) / h).coerceIn(0f, 1f)) }
    }

    /** Where the straight part of a flap's side ends, as a part of its half length. */
    private const val CORNER = 0.6f

    /** The upper edge of the car at [n] places from left to right, as fractions of the height; empty when there is no car. */
    fun outline(px: IntArray, w: Int, h: Int, n: Int = 41): List<Float> {
        val edge = (0 until n).map { i ->
            val x = (i * (w - 1f) / (n - 1)).toInt()
            (0 until h).firstOrNull { (px[it * w + x] ushr 24) > 200 }?.let { it.toFloat() / h }
        }
        val known = edge.indices.filter { edge[it] != null }
        if (known.size < n / 2) return emptyList()
        return edge.indices.map { i -> edge[i] ?: edge[known.minBy { abs(it - i) }]!! }
    }

    /**
     * True when the front is on the left. Red lights are at the back; without them on one side only,
     * the lower end is the front, as the bonnet is lower than the tail.
     */
    fun frontLeft(px: IntArray, w: Int, h: Int, outline: List<Float>): Boolean {
        fun red(columns: IntRange) = columns.sumOf { x ->
            ((h * 0.15f).toInt() until (h * 0.65f).toInt()).count { y ->
                val c = px[y * w + x]
                val r = c shr 16 and 255
                (c ushr 24) > 200 && r > 110 && r > 2 * (c shr 8 and 255) && r > 2 * (c and 255)
            }
        }
        val part = w * 15 / 100
        val left = red(0 until part); val right = red(w - part until w)
        val enough = w * h / 4000
        if (right > enough && right > 3 * left) return true
        if (left > enough && left > 3 * right) return false
        val end = outline.size / 5
        return outline.take(end).sum() >= outline.takeLast(end).sum()
    }
}
