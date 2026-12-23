package app.plumen.domain

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A rim on a car picture: [x] and [r] as fractions of the width, [y] of the height. */
data class Wheel(val x: Float, val y: Float, val r: Float) {
    companion object {
        /** "x,y,r;x,y,r"; anything else = none. */
        fun parse(s: String): List<Wheel> = s.split(';').mapNotNull { p ->
            val v = p.split(',').mapNotNull { it.trim().toFloatOrNull() }
            if (v.size == 3 && v[0] in 0f..1f && v[1] in 0f..1f && v[2] in 0.01f..0.2f) Wheel(v[0], v[1], v[2]) else null
        }.takeIf { it.size == 2 }.orEmpty()

        fun text(wheels: List<Wheel>) = wheels.joinToString(";") { "%.4f,%.4f,%.4f".format(Locale.US, it.x, it.y, it.r) }
    }
}

/** What can be read from a car picture that is cut out and trimmed; pixels as ARGB. */
object CarSide {
    /** Seen from the side a car is at least this much longer than high. */
    const val RATIO = 2.1f

    /** Where wheels are when they were not found; the user moves them. */
    val USUAL = listOf(Wheel(0.18f, 0.78f, 0.06f), Wheel(0.8f, 0.78f, 0.06f))

    private fun lum(c: Int) = 0.3f * (c shr 16 and 255) + 0.59f * (c shr 8 and 255) + 0.11f * (c and 255)

    /**
     * Both rims of a side view: circles that are bright inside and evenly dark around (the tyre), of
     * the same size and at nearly the same height. Null when nothing fits. Best at about 360 pixels width.
     */
    fun wheels(px: IntArray, w: Int, h: Int): List<Wheel>? {
        if (h < 60 || w < h * RATIO) return null
        // What is not car counts as dark as a tyre: its edge is no rim.
        val light = FloatArray(px.size) { if ((px[it] ushr 24) > 200) lum(px[it]) else 0f }
        val n = 48
        val co = FloatArray(n) { cos(it * 2 * PI / n).toFloat() }; val si = FloatArray(n) { sin(it * 2 * PI / n).toFloat() }
        fun at(x: Float, y: Float) = light[(y + 0.5f).toInt().coerceIn(0, h - 1) * w + (x + 0.5f).toInt().coerceIn(0, w - 1)]
        fun score(cx: Int, cy: Int, r: Int): Float {
            var edge = 0f; var sum = 0f; var squares = 0f
            for (i in 0 until n) {
                edge += (at(cx + co[i] * (r - 2), cy + si[i] * (r - 2)) - at(cx + co[i] * (r + 2), cy + si[i] * (r + 2))).coerceIn(-20f, 60f)
                val out = at(cx + co[i] * (r + 3), cy + si[i] * (r + 3))
                sum += out; squares += out * out
            }
            val mean = sum / n
            return edge / n - 0.3f * sqrt((squares / n - mean * mean).coerceAtLeast(0f))
        }
        class Hit(val score: Float, val x: Int, val y: Int)
        fun best(from: Float, to: Float, r: Int, rows: IntRange): Hit {
            var hit = Hit(Float.NEGATIVE_INFINITY, 0, 0)
            for (x in (from * w).toInt()..(to * w).toInt()) for (y in rows) score(x, y, r).let { if (it > hit.score) hit = Hit(it, x, y) }
            return hit
        }
        var found: Triple<Int, Hit, Hit>? = null
        for (r in (0.09f * h).toInt()..(0.24f * h).toInt()) {
            val a = best(0.08f, 0.3f, r, (0.65f * h).toInt()..(0.9f * h).toInt())
            val slack = (0.05f * h).toInt()
            val b = best(0.7f, 0.92f, r, (a.y - slack)..(a.y + slack))
            if (found == null || a.score + b.score > found.second.score + found.third.score) found = Triple(r, a, b)
        }
        val (r, a, b) = found ?: return null
        if (minOf(a.score, b.score) < CLEAR) return null
        return listOf(a, b).map { Wheel(it.x.toFloat() / w, it.y.toFloat() / h, r.toFloat() / w) }
    }

    /** How clear a rim has to stand out from its tyre. */
    private const val CLEAR = 10f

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
