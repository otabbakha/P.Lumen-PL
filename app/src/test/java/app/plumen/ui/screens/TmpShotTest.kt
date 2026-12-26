package app.plumen.car
import android.graphics.*
import android.text.*
import android.text.style.*
import androidx.car.app.model.*
import androidx.car.app.testing.TestCarContext
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.domain.Stats
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.util.Base64
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TmpShotTest {
    private val all = mutableListOf<String>()
    private val S = 1.5f
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en") fun all() {
        val base = TestCarContext.createCarContext(RuntimeEnvironment.getApplication())
        val stops = List(2) { AutoStop("S", 1.0, 1.0, if (it == 0) 27.0 else 64.0, 38.0, 80.0, 20) }
        val route = AutoRoute(stops, "D", 1.0, 9.0, 100.0, 34.0, 0, 3.0)
        val last = AutoTrip(18.4, 1.02, 14.2, false, false, Stats.VsUsual(8.0))
        val run = AutoTrip(34.2, 1.67, 12.6, false, true, Stats.VsUsual(-8.0), true)
        val home = AutoHome(62.0, 210.0, 90, false, false, 50.0, 1893492000, 1893492000, last, null, run, false)
        for (lang in listOf("en", "de", "fr", "pt")) for (whole in listOf(true, false)) { val dark = true
            java.util.Locale.setDefault(java.util.Locale(lang))
            val c = base.createConfigurationContext(android.content.res.Configuration(base.resources.configuration).apply { setLocale(java.util.Locale(lang)) })
            fun page(n: String, d: AutoHome, a: Int, b: Int, ra: List<List<Part>>, rb: List<List<Part>>) {
                val bm = Bitmap.createBitmap((800 * S).toInt(), (330 * S).toInt(), Bitmap.Config.ARGB_8888); val g = Canvas(bm)
                g.drawColor(if (dark) 0xFF3B3D41.toInt() else 0xFFE3E5E8.toInt()); g.scale(S, S)
                val names = listOf(a, b); var y = 92f
                CarText.lines(c, listOf(ra, rb), 36f).forEachIndexed { i, lines ->
                    val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f; typeface = Typeface.create("sans-serif-medium", 0); color = if (dark) -1 else 0xFF16181C.toInt() }
                    g.drawText(c.getString(names[i]), 24f, y + 28, p); y += 38
                    lines.forEach { l ->
                        val o = SpannableStringBuilder(l); val sp = l as Spanned
                        sp.getSpans(0, l.length, ForegroundCarColorSpan::class.java).forEach { s ->
                            val k = s.color; val col = when (k.type) { CarColor.TYPE_GREEN -> if (dark) 0xFF4ADE80 else 0xFF2A8F52; CarColor.TYPE_YELLOW -> 0xFFF0C04A; CarColor.TYPE_BLUE -> 0xFF3D8FE0; else -> if (dark) 0xFFA5ABB3 else 0xFF5D636D }.toInt()
                            o.setSpan(ForegroundColorSpan(col), sp.getSpanStart(s), sp.getSpanEnd(s), 33) }
                        sp.getSpans(0, l.length, CarIconSpan::class.java).forEach { s ->
                            val r = ContextCompat.getDrawable(c, s.icon!!.icon!!.resId)!!.mutate(); r.setTint(if (dark) 0xFFF0C04A.toInt() else 0xFF3D8FE0.toInt()); r.setBounds(0, 0, 36, 36)
                            o.setSpan(ImageSpan(r, ImageSpan.ALIGN_CENTER), sp.getSpanStart(s), sp.getSpanEnd(s), 33) }
                        val tp = TextPaint(if (whole) Paint.ANTI_ALIAS_FLAG else Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { textSize = 36f; color = if (dark) 0xFFB5BAC1.toInt() else 0xFF5C626B.toInt() }
                        val sl = StaticLayout.Builder.obtain(o, 0, o.length, tp, 792).build(); g.save(); g.scale(1 / S, 1 / S); g.translate(36f, Math.round(y * S).toFloat()); sl.draw(g)
                        val at = l.toString().indexOf("|"); if (at >= 0) all += "BAR|${lang}|${if (whole) "whole" else "exact"}|$n|${sl.getPrimaryHorizontal(at) + 36}|${sl.lineCount}"
                        g.restore(); y += sl.height / S + 4
                    }
                    y += 6
                }
                g.drawBitmap(CarPicture(c).get(PictureOf(dark, d.level, d.limit, d.charging, d.route)), null, RectF(576f, 92f, 776f, 312f), Paint(Paint.FILTER_BITMAP_FLAG))
                val o = java.io.ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.PNG, 100, o)
                Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|aa_${lang}_${if (whole) "w" else "x"}_$n|$i|$s" }
            }
            try {
                page("1park", home, R.string.aa_range, R.string.aa_last_trip, CarText.range(home, true), CarText.trip(c, last, dark))
                page("2drive", home, R.string.aa_range, R.string.aa_trip, CarText.range(home, true), CarText.trip(c, run, dark))
                home.copy(route = route).let { page("3route", it, R.string.aa_range, R.string.aa_trip, CarText.range(it, true), CarText.trip(c, run, dark)) }
                home.copy(level = 54.0, limit = 80, charging = true).let { page("4charge", it, R.string.state_charging, R.string.aa_last_trip, CarText.charging(c, it), CarText.chargingTrip(last)) }
            } catch (e: Throwable) { all += "ERR|" + e.stackTraceToString().take(1500).replace("\n", " ~ ") }
        }
        File("build/reports/shots").mkdirs(); File("build/reports/shots/x.txt").writeText(all.joinToString("\n")); org.junit.Assert.fail("pictures ready")
    }
}
