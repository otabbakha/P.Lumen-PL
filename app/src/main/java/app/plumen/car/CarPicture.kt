package app.plumen.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.ui.DarkPalette
import app.plumen.ui.Fmt
import app.plumen.ui.LightPalette

/** What the big picture shows; the same content is not drawn twice. */
internal data class PictureOf(val dark: Boolean, val level: Double?, val limit: Int, val driving: Boolean, val route: AutoRoute?, val car: Bitmap?)

/** The big picture of the car display: the car in its frame, below it the battery or the route. Transparent, without any motion. */
internal class CarPicture(private val ctx: Context) {
    private var last: Pair<PictureOf, Bitmap>? = null

    fun get(of: PictureOf): Bitmap = last?.takeIf { it.first == of }?.second ?: draw(of).also { last = of to it }

    private fun draw(of: PictureOf): Bitmap {
        val b = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = if (of.dark) DarkPalette else LightPalette
        val accent = p.gold.toArgb(); val green = p.green.toArgb(); val text = p.text.toArgb(); val muted = p.muted.toArgb()
        // Lighter than in the app: the background of the car display is not known.
        val track = if (of.dark) 0xFF3A3F46.toInt() else 0xFFD5D9DF.toInt()
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        fun line(color: Int, width: Float) = q.apply { reset(); isAntiAlias = true; this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND }
        fun full(color: Int) = q.apply { reset(); isAntiAlias = true; this.color = color; style = Paint.Style.FILL }
        fun icon(res: Int, x: Float, y: Float, size: Float, color: Int) = ContextCompat.getDrawable(ctx, res)?.mutate()?.run {
            setTint(color); setBounds((x - size / 2).toInt(), (y - size / 2).toInt(), (x + size / 2).toInt(), (y + size / 2).toInt()); draw(c)
        }

        // The glow lies outside of the frame only.
        val outline = Path().apply { addRoundRect(FRAME, ROUND, ROUND, Path.Direction.CW) }
        c.save(); c.clipOutPath(outline)
        line(accent, 12f).apply { maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL); alpha = 190 }
        c.drawRoundRect(FRAME, ROUND, ROUND, q)
        c.restore()
        line(if (of.dark) 0xFF6B7179.toInt() else 0xFF2A2E34.toInt(), 4f)
        c.drawRoundRect(FRAME, ROUND, ROUND, q)

        of.car?.let { car ->
            val f = minOf(FRAME.width() * 0.74f / car.width, FRAME.height() * 0.78f / car.height)
            val w = car.width * f; val h = car.height * f
            c.drawBitmap(car, null, RectF(FRAME.centerX() - w / 2, FRAME.centerY() - h / 2, FRAME.centerX() + w / 2, FRAME.centerY() + h / 2), full(-1).apply { isFilterBitmap = true })
        }
        if (of.driving) {
            line(p.silver.toArgb(), 5f)
            listOf(Triple(18f, 58f, -18f), Triple(28f, 68f, 0f), Triple(18f, 54f, 18f)).forEach { (from, to, y) -> c.drawLine(FRAME.left + from, FRAME.centerY() + y, FRAME.left + to, FRAME.centerY() + y, q) }
        }

        // Battery: a round capsule and the level, the same with and without a route.
        val left = FRAME.left; val right = FRAME.right
        val part = ((of.level ?: 0.0) / 100).toFloat().coerceIn(0f, 1f)
        line(green, 4f); c.drawRoundRect(left + 2, BAR_Y - 14, left + 56, BAR_Y + 14, 14f, 14f, q)
        if (part > 0) {
            c.save(); c.clipPath(Path().apply { addRoundRect(left + 7, BAR_Y - 9, left + 51, BAR_Y + 9, 9f, 9f, Path.Direction.CW) })
            full(green); c.drawRect(left + 7, BAR_Y - 9, left + 7 + 44 * part, BAR_Y + 9, q); c.restore()
        }
        val pct = Fmt.pct(of.level)
        full(green).apply { textSize = 34f; typeface = Typeface.DEFAULT_BOLD }
        c.drawText(pct, left + 68, BAR_Y + 12, q)
        val from = left + 68 + q.measureText(pct) + 20

        /** The bar in pieces between [marks] (0 to 1 and colour), as everywhere in the app: a gap on both sides of an upright line that stands out. */
        fun bar(from: Float, to: Float, fill: Float, color: Int, marks: List<Pair<Float, Int>>) {
            val h = 10f; val gap = 11f; val w = to - from
            val at = marks.map { from + w * it.first }
            val fillTo = from + w * fill.coerceIn(0f, 1f)
            (listOf(from - gap) + at).zip(at + (to + gap)).forEach { (a, z) ->
                val x1 = a + gap; val x2 = z - gap
                if (x2 - x1 < 2f) return@forEach
                val r = minOf(h, (x2 - x1) / 2)
                full(track); c.drawRoundRect(x1, BAR_Y - h, x2, BAR_Y + h, r, r, q)
                val end = minOf(fillTo, x2)
                if (fill > 0 && end > x1) { full(color); c.drawRoundRect(x1, BAR_Y - h, maxOf(end, minOf(x1 + 2 * r, x2)), BAR_Y + h, r, r, q) }
            }
            marks.zip(at).forEach { (m, x) -> full(m.second); c.drawRoundRect(x - 2.5f, BAR_Y - 17, x + 2.5f, BAR_Y + 17, 2.5f, 2.5f, q) }
        }

        val route = of.route
        if (route == null) {
            val limit = of.limit.takeIf { it in 2..98 }
            bar(from, right, part, green, listOfNotNull(limit?.let { it / 100f to accent }))
            // End dot, as on every bar.
            if (part < 0.95f) { full(accent); c.drawCircle(right - 10, BAR_Y, 4f, q) }
        } else {
            line(accent, 5f); c.drawCircle(from + 10, BAR_Y, 10f, q)
            val done = ((route.drivenKm ?: 0.0) / route.km.coerceAtLeast(1.0)).toFloat()
            bar(from + 30, right - 42, done, accent, route.stops.mapIndexed { i, s ->
                (s.km / route.km.coerceAtLeast(1.0)).toFloat().coerceIn(0.03f, 0.97f) to if (i == route.target) accent else muted
            })
            icon(R.drawable.ic_a_flag, right - 14, BAR_Y - 3, 34f, if (route.target >= route.stops.size) accent else text)
        }
        return b
    }

    companion object {
        const val WIDTH = 720
        const val HEIGHT = 480
        private val FRAME = RectF(30f, 30f, WIDTH - 30f, 366f)
        private const val ROUND = 30f
        private const val BAR_Y = 430f
        private const val PIN = 72

        /** Round marker of a place with its [label] or, without one, the flag: filled for the [next] one, otherwise only a ring. */
        fun pin(ctx: Context, label: String?, next: Boolean, dark: Boolean): Bitmap {
            val b = Bitmap.createBitmap(PIN, PIN, Bitmap.Config.ARGB_8888); val c = Canvas(b)
            val p = if (dark) DarkPalette else LightPalette
            val q = Paint(Paint.ANTI_ALIAS_FLAG); val m = PIN / 2f
            q.color = (if (next) p.gold else p.card).toArgb(); c.drawCircle(m, m, m - 4, q)
            q.style = Paint.Style.STROKE; q.strokeWidth = 5f; q.color = p.gold.toArgb(); c.drawCircle(m, m, m - 5, q)
            val ink = if (!next) p.gold.toArgb() else if (dark) DarkPalette.background.toArgb() else LightPalette.card.toArgb()
            if (label == null) ContextCompat.getDrawable(ctx, R.drawable.ic_a_flag)?.mutate()?.run { setTint(ink); setBounds(20, 18, 54, 52); draw(c) }
            else {
                q.style = Paint.Style.FILL; q.color = ink; q.textAlign = Paint.Align.CENTER; q.typeface = Typeface.DEFAULT_BOLD; q.textSize = if (label.length > 1) 32f else 38f
                c.drawText(label, m, m - (q.ascent() + q.descent()) / 2, q)
            }
            return b
        }
    }
}
