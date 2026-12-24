package app.plumen.domain

import kotlin.math.abs

/**
 * What is needed to compare two pictures of the car: a tiny copy, its shape and how solid its lower edge is.
 * [frontLeft]: which way the car looks, known only when it is seen from the side.
 */
class PictureLook(private val cells: IntArray, val ratio: Float, val floor: Float, val frontLeft: Boolean? = null) {

    /** The same view, apart from what a slightly different file makes of it. */
    fun like(o: PictureLook): Boolean =
        abs(ratio / o.ratio - 1) < 0.03f && cells.indices.sumOf { abs(cells[it] - o.cells[it]) } / cells.size.toDouble() < SAME

    companion object {
        private const val W = 32
        private const val H = 18
        /** Mean difference of 255. Copies of one view stay below 1, different views of one car are above 30. */
        private const val SAME = 6.0
        private const val SOLID = 230

        /** From the picture without its empty border. */
        fun of(px: IntArray, w: Int, h: Int): PictureLook {
            val cells = IntArray(W * H * 3)
            for (cy in 0 until H) for (cx in 0 until W) {
                val x0 = cx * w / W; val x1 = maxOf(x0 + 1, (cx + 1) * w / W)
                val y0 = cy * h / H; val y1 = maxOf(y0 + 1, (cy + 1) * h / H)
                var r = 0L; var g = 0L; var b = 0L
                for (y in y0 until minOf(y1, h)) for (x in x0 until minOf(x1, w)) {
                    // On grey, so that what is behind a see-through part does not count.
                    val c = px[y * w + x]; val a = c ushr 24
                    r += ((c shr 16 and 255) * a + 128 * (255 - a)) / 255
                    g += ((c shr 8 and 255) * a + 128 * (255 - a)) / 255
                    b += ((c and 255) * a + 128 * (255 - a)) / 255
                }
                val n = ((minOf(y1, h) - y0) * (minOf(x1, w) - x0)).coerceAtLeast(1)
                val i = (cy * W + cx) * 3
                cells[i] = (r / n).toInt(); cells[i + 1] = (g / n).toInt(); cells[i + 2] = (b / n).toInt()
            }
            // A little above the very edge, which can be soft.
            val row = (h - 1 - h / 60).coerceAtLeast(0) * w
            val ratio = w.toFloat() / h
            val top = if (ratio >= CarSide.RATIO) CarSide.outline(px, w, h) else emptyList()
            return PictureLook(cells, ratio, (0 until w).count { (px[row + it] ushr 24) >= SOLID } / w.toFloat(), if (top.isEmpty()) null else CarSide.frontLeft(px, w, h, top))
        }
    }
}

/** The pictures of the car in order: [exterior] to choose from, [interior] to look at, and how many look like another one. */
data class PictureViews(val exterior: List<Int>, val interior: List<Int>, val hidden: Int) {
    companion object {
        /** A car stands on its tyres; a picture from inside fills its lower edge. */
        private const val INSIDE = 0.6f

        /**
         * [looks] in the order of the account, null while a picture is not loaded: it stays among the
         * exterior ones. Of pictures that look the same the first stays, or the one [selected].
         */
        fun of(looks: List<PictureLook?>, selected: Int = -1): PictureViews {
            fun fills(l: PictureLook) = l.floor >= INSIDE
            // Pictures with a background fill their edges too: then nothing tells inside from outside.
            val cutOut = looks.any { it != null && !fills(it) }
            val (inside, outside) = looks.indices.partition { i -> looks[i]?.let { cutOut && fills(it) } == true }
            fun once(all: List<Int>): List<Int> {
                val kept = mutableListOf<Int>()
                for (i in all) {
                    val at = kept.indexOfFirst { k -> looks[k]?.let { a -> looks[i]?.like(a) } == true }
                    if (at < 0) kept += i else if (i == selected) kept[at] = i
                }
                return kept
            }
            val exterior = once(outside); val interior = once(inside)
            return PictureViews(exterior, interior, looks.size - exterior.size - interior.size)
        }

        /**
         * The view [among] these that shows the car most from the side; null as long as none is known.
         * [frontLeft]: rather one on which the car looks that way, so that its left side is seen.
         */
        fun side(looks: List<PictureLook?>, among: List<Int>, frontLeft: Boolean? = null): Int? {
            val known = among.filter { looks[it] != null }
            val longest = known.filter { looks[it]!!.ratio >= CarSide.RATIO }.ifEmpty { known }
            return (longest.filter { frontLeft != null && looks[it]!!.frontLeft == frontLeft }.ifEmpty { longest }).maxByOrNull { looks[it]!!.ratio }
        }
    }
}
