package app.plumen.domain

/** Colours of a car's body and roof as ARGB. */
data class CarColors(val body: Int, val roof: Int) {
    companion object {
        /** From here on a pixel belongs to the car and not to its shadow. */
        private const val SOLID = 230
        /** A car seen from the side is at least this much longer than high. */
        private const val SIDE = 2.1f
        /** Light and reflections make the roof look a little different; only more than this is another colour. */
        private const val OTHER = 70

        /**
         * Reads both from a side view that is cut out and trimmed: the body from the lower half of the
         * doors, the roof from a strip under its upper edge, above the windows. Null when it is no side view.
         */
        fun measure(px: IntArray, w: Int, h: Int): CarColors? {
            if (h < 40 || w < h * SIDE) return null
            fun solid(x: Int, y: Int) = (px[y * w + x] ushr 24) >= SOLID
            fun part(size: Int, from: Double, to: Double) = (size * from).toInt() until (size * to).toInt()
            val doors = part(h, 0.54, 0.68).flatMap { y -> part(w, 0.36, 0.64).filter { x -> solid(x, y) }.map { x -> px[y * w + x] } }
            val body = median(doors) ?: return null
            val top = part(w, 0.46, 0.58).flatMap { x ->
                val edge = (0 until h / 3).firstOrNull { solid(x, it) } ?: return@flatMap emptyList()
                (edge + (h * 0.035).toInt()..edge + (h * 0.07).toInt()).filter { solid(x, it) }.map { px[it * w + x] }
            }
            val roof = median(top) ?: body
            return CarColors(body, if (distance(body, roof) > OTHER) roof else body)
        }

        private fun channels(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)

        private fun median(colors: List<Int>): Int? {
            if (colors.size < 20) return null
            val (r, g, b) = (0..2).map { i -> colors.map { channels(it)[i] }.sorted()[colors.size / 2] }
            return (255 shl 24) or (r shl 16) or (g shl 8) or b
        }

        private fun distance(a: Int, b: Int) = kotlin.math.sqrt(channels(a).zip(channels(b)) { x, y -> ((x - y) * (x - y)).toDouble() }.sum())
    }
}
