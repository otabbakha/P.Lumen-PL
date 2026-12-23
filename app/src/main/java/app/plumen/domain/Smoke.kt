package app.plumen.domain

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import java.util.Random

/**
 * Smoke of a wind tunnel as two pictures that repeat from left to right without a seam: [streams], soft
 * and uneven, and [clouds], torn ones. How dense each place is, 0 to 1, row by row; the first row touches the car.
 */
object Smoke {
    /** One column more than the pattern: the last is the first again. */
    const val WIDTH = 513
    const val HEIGHT = 96
    private const val ROUND = WIDTH - 1

    val streams: FloatArray by lazy { picture { random -> streams(random) } }
    val clouds: FloatArray by lazy { picture { random -> clouds(random) } }

    private fun picture(make: (Random) -> (Int, Int) -> Float): FloatArray {
        val at = make(Random(7))
        return FloatArray(WIDTH * HEIGHT) { at(it % WIDTH % ROUND, it / WIDTH).coerceIn(0f, 1f) }
    }

    private fun ease(f: Float) = f.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    /** Soft random hills, [nx] along the pattern (which closes) and [ny] across. */
    private fun hills(random: Random, nx: Int, ny: Int): (Int, Int) -> Float {
        val g = Array(ny + 2) { FloatArray(nx) { random.nextFloat() } }
        return { x, y ->
            val u = x.toFloat() / ROUND * nx; val v = y.toFloat() / HEIGHT * ny
            val i = u.toInt(); val j = v.toInt()
            val f = ease(u - i); val e = ease(v - j)
            fun row(r: FloatArray) = r[i % nx] * (1 - f) + r[(i + 1) % nx] * f
            row(g[j]) * (1 - e) + row(g[j + 1]) * e
        }
    }

    /** Hills with finer and finer ones on them. */
    private fun rough(random: Random, nx: Int, ny: Int): (Int, Int) -> Float {
        val all = (0..3).map { hills(random, nx shl it, ny shl it) to 0.5f.pow(it) }
        val sum = all.sumOf { it.second.toDouble() }.toFloat()
        return { x, y -> all.sumOf { (h, w) -> (h(x, y) * w).toDouble() }.toFloat() / sum }
    }

    private class Stream(val middle: Float, val wide: Float, val dense: Float, val sway: (Int, Int) -> Float, val swell: (Int, Int) -> Float, val width: (Int, Int) -> Float)

    private fun streams(random: Random): (Int, Int) -> Float {
        val all = listOf(floatArrayOf(0.15f, 0.085f, 1f), floatArrayOf(0.38f, 0.09f, 0.9f), floatArrayOf(0.6f, 0.1f, 0.75f), floatArrayOf(0.8f, 0.1f, 0.5f))
            .map { (m, w, d) -> Stream(m, w, d, hills(random, 3, 1), hills(random, 5, 1), hills(random, 4, 1)) }
        val rough = rough(random, 6, 3)
        return { x, y ->
            val v = y.toFloat() / HEIGHT
            var sum = 0f
            for (s in all) {
                val off = (v - s.middle - (s.sway(x, 0) - 0.5f) * 0.14f) / (s.wide * (0.8f + 0.9f * s.width(x, 0)))
                sum += s.dense * (0.45f + 0.75f * s.swell(x, 0)) * exp(-off * off)
            }
            // Nothing reaches the edges, where the picture would be cut.
            sum * (0.55f + 0.7f * rough(x, y)) * ease(v / 0.06f) * ease((1 - v) / 0.1f)
        }
    }

    private fun clouds(random: Random): (Int, Int) -> Float {
        val rough = rough(random, 8, 3)
        return { x, y ->
            val v = y.toFloat() / HEIGHT
            (rough(x, y) - 0.34f) * 2.6f * ease(v / 0.1f) * ease((1 - v) / 0.25f)
        }
    }
}

/**
 * The way of the air over a car with its front on the left. [top]: its upper edge from front to back, as
 * fractions of its height. Everything is counted in lengths and heights of the car, downwards from its top.
 */
class AirFlow(top: List<Float>) {
    private val edge: List<Float>

    init {
        val n = top.size
        // The highest around each place, then evened out: antennas and rails make no bumps.
        val high = top.indices.map { i -> top.subList(maxOf(0, i - 2), minOf(n, i + 3)).min() }
        edge = high.indices.map { i -> high.subList(maxOf(0, i - 3), minOf(n, i + 4)).average().toFloat() }
    }

    private fun roof(t: Float): Float {
        val at = t.coerceIn(0f, 1f) * (edge.size - 1); val i = at.toInt().coerceAtMost(edge.size - 2)
        return edge[i] + (edge[i + 1] - edge[i]) * (at - i)
    }

    private val bonnet = roof(FRONT)
    private val tail = roof(END)

    /** The lower side of the air at [t] (0 front, 1 back of the car): from below up onto the bonnet, over the roof, down behind it. */
    fun inner(t: Float): Float = when {
        t < FRONT -> bonnet + 0.24f * before(t).pow(1.3f)
        t > END -> tail + 0.55f * ((t - END) / 0.3f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        else -> roof(t)
    }

    /** Its upper side. */
    fun outer(t: Float): Float = when {
        t < FRONT -> bonnet - 0.3f + 0.08f * before(t).pow(1.2f)
        t > END -> tail - 0.335f + 0.1f * ((t - END) / 0.24f).coerceIn(0f, 1f).pow(1.3f)
        else -> roof(t) - 0.3f - 0.035f * ((t - FRONT) / 0.25f).coerceIn(0f, 1f)
    }

    private fun before(t: Float) = ((FRONT - t) / 0.18f).coerceIn(0f, 1f)

    /** How far it swings up and down at [t], [round] times through its cycle; more behind the car. */
    fun swing(t: Float, round: Float): Float {
        val far = 0.006f + 0.03f * ((t - 0.3f) / 0.9f).coerceIn(0f, 1f)
        return far * (sin(2 * PI.toFloat() * (1.1f * t - round)) + 0.5f * sin(2 * PI.toFloat() * (2.2f * t - 2 * round) + 1))
    }

    private companion object {
        /** Where the air meets the bonnet and where it leaves the roof. */
        const val FRONT = 0.06f
        const val END = 0.93f
    }
}
