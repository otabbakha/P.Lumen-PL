package app.plumen.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.domain.ChargeSections
import app.plumen.ui.DarkPalette
import app.plumen.ui.Fmt
import app.plumen.ui.LightPalette

/** What the big picture shows, on the road with the average [speed], at a fast charger with the [curve]; the same content is not drawn twice. */
internal data class PictureOf(val dark: Boolean, val level: Double?, val limit: Int, val charging: Boolean, val route: AutoRoute?, val speed: String? = null, val curve: List<ChargeSections.Step> = emptyList())

/** The big picture of the car display: the battery, with a planned route also the way so far. Transparent, without any motion. */
internal class CarPicture(private val ctx: Context) {
    private var last: Pair<PictureOf, Bitmap>? = null

    fun get(of: PictureOf): Bitmap = last?.takeIf { it.first == of }?.second ?: draw(of).also { last = of to it }

    private fun draw(of: PictureOf): Bitmap {
        val b = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = if (of.dark) DarkPalette else LightPalette
        val accent = p.gold.toArgb()
        // Stronger than in the app: the car draws a grey background.
        val green = if (of.dark) p.green.toArgb() else 0xFF2A8F52.toInt()
        val track = if (of.dark) 0xFF5D6168.toInt() else 0xFFC2C6CC.toInt()
        val mark = if (of.dark) 0xFFA5ABB3.toInt() else 0xFF6B717A.toInt()
        val text = p.text.toArgb()
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        fun full(color: Int) = q.apply { reset(); isAntiAlias = true; this.color = color }
        val part = ((of.level ?: 0.0) / 100).toFloat().coerceIn(0f, 1f)
        val pct = Fmt.pct(of.level)
        val w = WIDTH.toFloat()

        /** The level in large letters from [x], or in the middle. */
        fun level(x: Float?, base: Float, size: Float) {
            full(green).apply { textSize = size; typeface = Typeface.DEFAULT_BOLD }
            c.drawText(pct, x ?: ((w - q.measureText(pct)) / 2), base, q)
        }

        if (of.charging && of.curve.isNotEmpty()) {
            // The level in the middle with a bolt, below it the power at every level so far.
            full(green).apply { textSize = 160f; typeface = Typeface.DEFAULT_BOLD }
            val x0 = (w - q.measureText(pct) - 130) / 2
            c.drawText(pct, x0 + 130, 175f, q)
            ContextCompat.getDrawable(ctx, R.drawable.ic_q_bolt)?.mutate()?.run { setTint(green); setBounds(x0.toInt(), 58, x0.toInt() + 120, 178); draw(c) }
            val left = 10f; val right = w - 10f; val high = 270f; val low = 670f
            val top = ChargeSections.top(of.curve.maxOf { it.kw })
            fun x(soc: Double) = (left + (right - left) * soc / 100).toFloat()
            fun y(kw: Double) = (low - (low - high) * kw / top).toFloat()
            full(track).strokeWidth = 5f
            for (part in 0..2) y(top * part / 2.0).let { c.drawLine(left, it, right, it, q) }
            // As in the app: from the first level over the middle of every piece to the last one.
            val first = of.curve.first(); val end = of.curve.last()
            val line = Path().apply { moveTo(x(first.levelFrom), y(first.kw)); of.curve.forEach { lineTo(x((it.levelFrom + it.levelTo) / 2), y(it.kw)) }; lineTo(x(end.levelTo), y(end.kw)) }
            full(green).alpha = 70
            c.drawPath(Path(line).apply { lineTo(x(end.levelTo), low); lineTo(x(first.levelFrom), low); close() }, q)
            full(green).apply { style = Paint.Style.STROKE; strokeWidth = 16f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            c.drawPath(line, q)
            full(green); c.drawCircle(x(end.levelTo), y(end.kw), 22f, q)
            of.limit.takeIf { it in 2..98 }?.let { full(accent); c.drawRoundRect(x(it.toDouble()) - 7, high - 10, x(it.toDouble()) + 7, low + 10, 7f, 7f, q) }
            full(if (of.dark) 0xFFB5BAC1.toInt() else 0xFF5C626B.toInt()).textSize = 62f
            c.drawText("0", left, 750f, q); c.drawText("50", x(50.0) - q.measureText("50") / 2, 750f, q)
            Fmt.pct(100.0).let { c.drawText(it, right - q.measureText(it), 750f, q) }
            return b
        }

        val route = of.route
        of.speed?.let {
            // As large and as grey as the values beside the picture. Never cut or smaller: too wide, it is left out.
            full(if (of.dark) 0xFFB5BAC1.toInt() else 0xFF5C626B.toInt()).textSize = 86f
            val wide = q.measureText(it)
            // Above the large capsule in the middle; with a route everything begins on the left.
            if (wide <= w) c.drawText(it, if (route == null) (w - wide) / 2 else 0f, 125f, q)
        }
        if (route == null) {
            // One capsule over the whole width, filled up to the level, with a line at the charge limit.
            val top = 180f; val h = 270f; val x = w * part
            c.save(); c.clipPath(Path().apply { addRoundRect(0f, top, w, top + h, h / 2, h / 2, Path.Direction.CW) })
            c.drawColor(track)
            full(green); c.drawRect(0f, top, x, top + h, q)
            of.limit.takeIf { it in 2..98 }?.let { full(accent); c.drawRect(w * it / 100 - 7, top, w * it / 100 + 7, top + h, q) }
            c.restore()
            if (of.charging) {
                // On the filled part when there is room, otherwise on the empty one.
                val inside = x >= 200f; val size = 170f
                val mid = if (inside) x / 2 else (x + w) / 2
                ContextCompat.getDrawable(ctx, R.drawable.ic_q_bolt)?.mutate()?.run {
                    setTint(if (inside) (if (of.dark) DarkPalette.background else LightPalette.card).toArgb() else green)
                    setBounds((mid - size / 2).toInt(), (top + (h - size) / 2).toInt(), (mid + size / 2).toInt(), (top + (h + size) / 2).toInt()); draw(c)
                }
            }
            level(null, 640f, 190f)
            return b
        }

        // With a destination: the level with a small capsule, below it the route.
        val cap = RectF(8f, 210f, 168f, 296f)
        q.apply { color = green; style = Paint.Style.STROKE; strokeWidth = 11f }; c.drawRoundRect(cap, 43f, 43f, q)
        val fill = RectF(cap).apply { inset(16f, 16f) }
        c.save(); c.clipPath(Path().apply { addRoundRect(fill, 27f, 27f, Path.Direction.CW) })
        full(green); c.drawRect(fill.left, fill.top, fill.left + fill.width() * part, fill.bottom, q); c.restore()
        level(204f, 310f, 160f)

        // In pieces between the charging stops, as everywhere in the app: a gap on both sides of an upright line that stands out.
        val y = 460f; val h = 38f; val gap = 20f; val end = w - 116f
        val stops = route.stops.mapIndexed { i, s -> (s.km / route.km.coerceAtLeast(1.0)).toFloat().coerceIn(0.05f, 0.95f) * end to if (i == route.target) accent else mark }
        val done = ((route.drivenKm ?: 0.0) / route.km.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f) * end
        (listOf(-gap) + stops.map { it.first }).zip(stops.map { it.first } + (end + gap)).forEach { (a, z) ->
            val x1 = a + gap; val x2 = z - gap
            if (x2 - x1 < 4f) return@forEach
            val r = minOf(h, (x2 - x1) / 2)
            full(track); c.drawRoundRect(x1, y - h, x2, y + h, r, r, q)
            // At the start a dot shows that the car stands there.
            val to = if (x1 == 0f) maxOf(done, 2 * r) else done
            if (to > x1) { full(accent); c.drawRoundRect(x1, y - h, minOf(maxOf(to, x1 + 2 * r), x2), y + h, r, r, q) }
        }
        stops.forEach { (x, color) -> full(color); c.drawRoundRect(x - 7, y - 62, x + 7, y + 62, 7f, 7f, q) }
        ContextCompat.getDrawable(ctx, R.drawable.ic_a_flag)?.mutate()?.run {
            setTint(if (route.target >= route.stops.size) accent else text); setBounds(WIDTH - 100, y.toInt() - 56, WIDTH, y.toInt() + 44); draw(c)
        }
        return b
    }

    companion object {
        /** The car gives this picture about 200 dp in width and 220 dp in height. */
        const val WIDTH = 720
        const val HEIGHT = 792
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
