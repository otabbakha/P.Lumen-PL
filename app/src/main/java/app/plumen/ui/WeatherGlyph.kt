package app.plumen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos

/**
 * Animated weather symbol, the same design and motion as the SMT dashboard ("full" level):
 * sun with glow and slowly turning rays, rocking moon, two drifting cloud layers, falling drops,
 * swaying snowflakes, lightning with a sky flash, fog with haze and three drifting waves.
 * Drawn on a 64-unit grid; [code] is the WMO weather code from Open-Meteo.
 */
@Composable
fun WeatherGlyph(code: Int, day: Boolean, modifier: Modifier = Modifier, size: Dp = 26.dp, description: String? = null) {
    val p = P.c
    val time by produceState(0L) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { value = it - start }
    }
    val paths = remember { GlyphPaths() }
    Canvas(modifier.size(size).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val u = this.size.width / 64f
        val t = time / 1000f
        val c = Colors(yellow = p.yellow, blue = p.blue, text = p.text, dim = p.muted, fill = p.background)
        scale(u, u, pivot = Offset.Zero) {
            val sw = 1.7.dp.toPx() / u
            draw(this, paths, c, code, day, t, sw)
        }
    }
}

private data class Colors(val yellow: Color, val blue: Color, val text: Color, val dim: Color, val fill: Color)

private class GlyphPaths {
    private val cache = HashMap<String, Path>()
    fun of(d: String): Path = cache.getOrPut(d) { PathParser().parsePathString(d).toPath() }
}

/** 0 → 1 → 0 smoothly over one period (like an ease-in-out 0 %/50 %/100 % keyframe pair). */
private fun wave(t: Float, period: Float, delay: Float = 0f): Float {
    val f = (((t - delay) / period) % 1f + 1f) % 1f
    return ((1 - cos(2 * PI * f)) / 2).toFloat()
}

private fun phase(t: Float, period: Float, delay: Float = 0f): Float = (((t - delay) / period) % 1f + 1f) % 1f

private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

private fun draw(s: DrawScope, P: GlyphPaths, c: Colors, code: Int, day: Boolean, t: Float, sw: Float) = with(s) {
    val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

    // small = the sun/moon behind a cloud: translate(9,-8) scale(.8)
    fun small(sm: Boolean, block: DrawScope.() -> Unit) {
        if (!sm) block() else withTransform({ translate(9f, -8f); scale(0.8f, 0.8f, pivot = Offset.Zero) }) { block() }
    }

    fun sun(col: Color, sm: Boolean) = small(sm) {
        val g = wave(t, 3.2f)
        val k = lerp(1f, 1.09f, g)
        scale(k, k, pivot = Offset(32f, 32f)) { drawCircle(col.copy(alpha = 0.16f * lerp(0.55f, 1f, g)), 13f, Offset(32f, 32f)) }
        drawCircle(col, 9f, Offset(32f, 32f), style = stroke)
        rotate(phase(t, 18f) * 360f, pivot = Offset(32f, 32f)) {
            for (a in 0 until 8) rotate(a * 45f, pivot = Offset(32f, 32f)) {
                drawLine(col, Offset(32f, 14f), Offset(32f, 9f), sw, StrokeCap.Round)
            }
        }
    }

    fun moon(col: Color, sm: Boolean) = small(sm) {
        rotate(lerp(-6f, 6f, wave(t, 6f)), pivot = Offset(32f, 32f)) {
            drawPath(P.of("M41 39a14 14 0 0 1-15-21 14 14 0 1 0 15 21z"), col, style = stroke)
        }
    }

    fun cloud(col: Color, y: Int) {
        // back layer, half transparent, drifting the other way
        val b = wave(t, 9f)
        translate(lerp(2.56f, -3.84f, b), lerp(0f, 0.64f, b)) {
            val path = P.of("M33 ${33 + y}h15a6 6 0 0 0 0-12 9 9 0 0 0-17 2 5 5 0 0 0 2 10z")
            drawPath(path, c.fill.copy(alpha = 0.5f))
            drawPath(path, col.copy(alpha = 0.5f), style = stroke)
        }
        val f = wave(t, 7f)
        translate(lerp(-2.56f, 3.2f, f), 0f) {
            val path = P.of("M20 ${46 + y}h25a9 9 0 0 0 0-18 13 13 0 0 0-25 3 7.5 7.5 0 0 0 0 15z")
            drawPath(path, c.fill)
            drawPath(path, col, style = stroke)
        }
    }

    fun drops(col: Color) {
        val xs = floatArrayOf(19f, 25f, 31f, 37f, 43f, 28f)
        val delays = floatArrayOf(0f, .55f, .2f, .75f, .4f, .95f)
        val durs = floatArrayOf(1.1f, 1f, 1.2f, 1.05f, .95f, 1.15f)
        for (i in xs.indices) {
            if (t < delays[i]) continue
            val f = phase(t, durs[i], delays[i])
            val a = if (f < 0.2f) f / 0.2f else 1f - (f - 0.2f) / 0.8f
            translate(0f, lerp(-4f, 12f, f)) {
                val x = xs[i]
                val d = P.of("M$x 49q-1.6 3 0 4.4q1.6-1.4 0-4.4z")
                drawPath(d, col.copy(alpha = a))
                drawPath(d, col.copy(alpha = a), style = Stroke(sw * 0.55f, join = StrokeJoin.Round))
            }
        }
    }

    fun flakes(col: Color) {
        val xs = floatArrayOf(20f, 27f, 34f, 41f, 46f, 30f)
        val delays = floatArrayOf(0f, 1.1f, .5f, 1.6f, .8f, 2f)
        // keyframes of the dashboard's swaying snow: (time, dx, dy)
        val kf = arrayOf(floatArrayOf(0f, 0f, -4f), floatArrayOf(.35f, 1.6f, .64f), floatArrayOf(.65f, -1.28f, 5.76f), floatArrayOf(1f, .96f, 12f))
        for (i in xs.indices) {
            if (t < delays[i]) continue
            val f = phase(t, 3.2f, delays[i])
            val a = if (f < 0.2f) f / 0.2f else 1f - (f - 0.2f) / 0.8f
            var k = 0
            while (k < kf.size - 2 && f > kf[k + 1][0]) k++
            val g = ((f - kf[k][0]) / (kf[k + 1][0] - kf[k][0])).coerceIn(0f, 1f)
            translate(lerp(kf[k][1], kf[k + 1][1], g), lerp(kf[k][2], kf[k + 1][2], g)) {
                val x = xs[i]
                val cc = col.copy(alpha = a)
                val w = sw * 0.6f
                drawLine(cc, Offset(x - 2.6f, 52f), Offset(x + 2.6f, 52f), w)
                drawLine(cc, Offset(x - 1.3f, 49.75f), Offset(x + 1.3f, 54.25f), w)
                drawLine(cc, Offset(x + 1.3f, 49.75f), Offset(x - 1.3f, 54.25f), w)
            }
        }
    }

    fun bolt(col: Color) {
        // sky flash: 0 until 40 %, .28 at 44 %, .06 at 47 %, .2 at 49 %, 0 from 52 %
        val f = phase(t, 4.8f)
        val sky = when {
            f < .40f || f > .52f -> 0f
            f < .44f -> lerp(0f, .28f, (f - .40f) / .04f)
            f < .47f -> lerp(.28f, .06f, (f - .44f) / .03f)
            f < .49f -> lerp(.06f, .2f, (f - .47f) / .02f)
            else -> lerp(.2f, 0f, (f - .49f) / .03f)
        }
        if (sky > 0f) drawOval(col.copy(alpha = sky), Offset(8f, 20f), Size(48f, 36f))
        val b = phase(t, 2.4f)
        val o = when {
            b < .40f || b > .60f -> 1f
            b < .45f -> lerp(1f, .15f, (b - .40f) / .05f)
            b < .55f -> .15f
            else -> lerp(.15f, 1f, (b - .55f) / .05f)
        }
        drawPath(P.of("M34 46l-5 8h5l-3 7"), col.copy(alpha = o), style = stroke)
    }

    fun fog(col: Color) {
        val h = wave(t, 6f)
        translate(lerp(-1.92f, 1.92f, h), 0f) {
            val a = lerp(.75f, 1f, h)
            drawRoundRect(col.copy(alpha = .10f * a), Offset(5f, 37f), Size(54f, 22f), CornerRadius(11f))
            drawRoundRect(col.copy(alpha = .16f * a), Offset(8f, 40f), Size(48f, 16f), CornerRadius(8f))
        }
        val lines = arrayOf(floatArrayOf(11f, 46f, 0f, 4.5f, 1f), floatArrayOf(15f, 52f, -2f, 6f, .8f), floatArrayOf(9f, 58f, -1f, 7.5f, .6f))
        for (l in lines) {
            translate(lerp(-3f, 3f, wave(t, l[3], l[2])), 0f) {
                drawPath(P.of("M${l[0]} ${l[1]}q4-2.6 8 0t8 0t8 0t8 0t8 0"), col.copy(alpha = l[4]), style = stroke)
            }
        }
    }

    val g: () -> Unit = { if (day) sun(c.yellow, true) else moon(c.dim, true) }
    when {
        code == 0 -> if (day) sun(c.yellow, false) else moon(c.text, false)
        code <= 2 -> { g(); cloud(c.text, 0) }
        code == 3 -> cloud(c.text, 0)
        code <= 48 -> { cloud(c.text, -6); fog(c.dim) }
        code <= 67 || code in 80..82 -> { if (code >= 80) g(); cloud(c.text, -4); drops(c.blue) }
        code <= 77 || code == 85 || code == 86 -> { cloud(c.text, -4); flakes(c.blue) }
        else -> { cloud(c.text, -6); bolt(c.yellow); drops(c.blue) }
    }
}
