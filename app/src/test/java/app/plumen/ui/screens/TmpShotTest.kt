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
    private val S = 2f
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en") fun all() {
        val base = TestCarContext.createCarContext(RuntimeEnvironment.getApplication())

        fun rows(c: android.content.Context, dark: Boolean, name: String, t: List<Pair<String, List<CharSequence>>>, speed: String? = null, high: Boolean = false, route: AutoRoute? = null) {
            val bm = Bitmap.createBitmap((800 * S).toInt(), (400 * S).toInt(), Bitmap.Config.ARGB_8888); val g = Canvas(bm)
            g.drawColor(if (dark) 0xFF3B3D41.toInt() else 0xFFE3E5E8.toInt()); g.scale(S, S)
            var y = 92f
            t.forEach { (title, lines) ->
                g.drawText(title, 24f, y + 28, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f; typeface = Typeface.create("sans-serif-medium", 0); color = if (dark) -1 else 0xFF16181C.toInt() }); y += 38
                lines.forEach { l ->
                    val o = SpannableStringBuilder(l); val sp = l as Spanned
                    sp.getSpans(0, l.length, ForegroundCarColorSpan::class.java).forEach { s -> val col = when (s.color.type) { CarColor.TYPE_GREEN -> if (dark) 0xFF4ADE80 else 0xFF2A8F52; CarColor.TYPE_YELLOW -> 0xFFF0C04A; CarColor.TYPE_BLUE -> 0xFF3D8FE0; else -> if (dark) 0xFFA5ABB3 else 0xFF5D636D }.toInt()
                        o.setSpan(ForegroundColorSpan(col), sp.getSpanStart(s), sp.getSpanEnd(s), 33) }
                    sp.getSpans(0, l.length, CarIconSpan::class.java).forEach { s -> val r = ContextCompat.getDrawable(c, s.icon!!.icon!!.resId)!!.mutate(); r.setTint(if (dark) 0xFFF0C04A.toInt() else 0xFF3D8FE0.toInt()); r.setBounds(0, 0, 24, 24); o.setSpan(ImageSpan(r, ImageSpan.ALIGN_CENTER), sp.getSpanStart(s), sp.getSpanEnd(s), 33) }
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = 24f; color = if (dark) 0xFFB5BAC1.toInt() else 0xFF5C626B.toInt() }
                    val sl = StaticLayout.Builder.obtain(o, 0, o.length, tp, 528).build(); g.save(); g.translate(24f, y); sl.draw(g); g.restore(); y += sl.height + 4
                    all += "RES|$name|lines ${sl.lineCount}|width ${StaticLayout.getDesiredWidth(o, tp).toInt()} of 528|${l.toString().replace('\u2007', ' ')}"
                }
                y += 6
            }
            all += "RES|$name|rows end at ${y.toInt() - 6}, buttons begin at 323"
            g.drawBitmap(CarPicture(c).get(PictureOf(dark, 62.0, 90, false, route)).copy(Bitmap.Config.ARGB_8888, true).also { b -> speed?.let { v -> Paint(Paint.ANTI_ALIAS_FLAG).run { textSize = 86f; color = if (dark) 0xFFB5BAC1.toInt() else 0xFF5C626B.toInt(); val w = measureText(v); all += "RES|$name|speed ${w.toInt()} of 720"; android.graphics.Canvas(b).drawText(v, (720 - w) / 2, if (high) 125f else 755f, this) } } }, null, RectF(576f, 92f, 776f, 312f), Paint(Paint.FILTER_BITMAP_FLAG))
            // The place of the two buttons.
            val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) 0xFF55585E.toInt() else 0xFFCFD3D8.toInt() }; g.drawRoundRect(24f, 323f, 394f, 387f, 32f, 32f, q); q.color = 0xFFF0C04A.toInt(); g.drawRoundRect(406f, 323f, 776f, 387f, 32f, 32f, q)
            shot(name, bm)
        }
        fun third(c: android.content.Context, l: CharSequence, text: String): CharSequence {
            // The same bar, blanks and symbol as in the app, taken from a line made there.
            val x = CarText.lines(TestCarContext.createCarContext(RuntimeEnvironment.getApplication()), listOf(listOf(listOf(Part(R.drawable.ic_a_average, ""), Part(R.drawable.ic_a_average, text)))))[0][0]
            val at = x.toString().indexOf('|'); return SpannableStringBuilder(l).append("\u2007").append(x.subSequence(at, x.length))
        }
        for (lang in listOf("de", "en")) for (dark in listOf(true, false)) {
            java.util.Locale.setDefault(java.util.Locale(lang))
            val c = base.createConfigurationContext(android.content.res.Configuration(base.resources.configuration).apply { setLocale(java.util.Locale(lang)) })
            val de = lang == "de"; val m = if (dark) "dunkel" else "hell"
            val cost = R.drawable.ic_a_euro; val road = R.drawable.ic_a_road; val g = CarColor.GREEN
            class Case(val n: String, val km: String, val money: String, val coin: Int, val speed: String, val use: String, val range: String)
            val cases = listOf(
                Case("lang", if (de) "≈ 1.024 km" else "≈ 1,024 km", if (de) "≈ 102,40 €" else "≈ 102.40 €", cost, "≈ 104 km/h", if (de) "≈ 17,4 kWh/100 km" else "≈ 17.4 kWh/100 km", "210 km"),
                Case("normal", "≈ 212 km", if (de) "≈ 18,40 €" else "≈ 18.40 €", cost, "≈ 96 km/h", if (de) "≈ 17,4 kWh/100 km" else "≈ 17.4 kWh/100 km", "210 km"),
                Case("mph", if (de) "≈ 1.024 mi" else "≈ 1,024 mi", if (de) "≈ 102,40 £" else "≈ £102.40", R.drawable.ic_a_pound, "≈ 104 mph", if (de) "≈ 3,6 mi/kWh" else "≈ 3.6 mi/kWh", "130 mi"))
            try { for (k in cases) {
                val vs = Part(R.drawable.ic_a_down, if (de) "−8 %" else c.getString(R.string.aa_less, "8 %"), g)
                val r1 = listOf(Part(R.drawable.ic_a_gauge, k.range, g)); val t1 = listOf(Part(road, k.km), Part(k.coin, k.money)); val t2 = listOf(vs, Part(R.drawable.ic_a_average, k.use))
                val names = listOf(c.getString(R.string.aa_range), c.getString(R.string.aa_trip)); val sp = if (de) "Ø Geschwindigkeit" else "Ø speed"
                val a = CarText.lines(c, listOf(listOf(r1), listOf(t1, t2)))
                if (false) rows(c, dark, "A_${k.n}_${lang}_$m", listOf(names[0] to a[0], names[1] to listOf(third(c, a[1][0], k.speed), a[1][1])))
                val o = listOf(names[0] to a[0], names[1] to a[1]); val v = "Ø " + k.speed
                rows(c, dark, "D1_${k.n}_${lang}_$m", o, v)
                rows(c, dark, "D2_${k.n}_${lang}_$m", o, v, high = true)
                if (k.n == "normal") rows(c, dark, "D2_route_${lang}_$m", o, v, high = true, route = AutoRoute(List(2) { AutoStop("S", 1.0, 1.0, if (it == 0) 27.0 else 64.0, 38.0, 80.0, 20) }, "D", 1.0, 9.0, 100.0, 34.0, 0, 3.0))
            } } catch (e: Throwable) { all += "ERR|" + e.stackTraceToString().take(1500).replace("\n", " ~ ") }
        }
        try {
            java.util.Locale.setDefault(java.util.Locale.ENGLISH); val c = base
            val r = AutoRoute(listOf(AutoStop("EnBW Musterstadt Ost", 1.0, 1.0, 150.0, 21.0, 80.0, 28), AutoStop("EnBW Rosenau", 1.0, 2.0, 305.0, 19.0, 72.0, 25)), "Musterhafen", 1.0, 9.0, 431.0, 23.0, 1, 200.0)
            val list = routeRows(c, r, 6) { _, _, _ -> }.drop(1)
            val bm = Bitmap.createBitmap((800 * S).toInt(), (400 * S).toInt(), Bitmap.Config.ARGB_8888); val g = Canvas(bm); g.drawColor(0xFF22262C.toInt()); g.scale(S, S)
            g.drawRoundRect(12f, 12f, 392f, 388f, 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3B3D41.toInt() })
            val tp = { size: Float, col: Int -> TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = col } }
            g.drawText("←  " + c.getString(R.string.aa_route_title, "km"), 28f, 52f, tp(22f, -1)); var y = 80f
            list.forEachIndexed { i, row ->
                val pin = CarPicture.pin(c, if (i == 0) "2" else null, i == 0, true); g.drawBitmap(pin, null, RectF(28f, y + 6, 64f, y + 42), Paint(Paint.FILTER_BITMAP_FLAG))
                (listOf<CharSequence>(row.title.toString()) + row.texts.map { it.toString().let { t -> if (t.startsWith(" ")) (if (i == 0) "305 km" else "431 km") + t.drop(1) else t } }).forEachIndexed { k, t ->
                    val sl = StaticLayout.Builder.obtain(t, 0, t.length, tp(if (k == 0) 24f else 20f, if (k == 0) -1 else if (t.startsWith("Charge")) 0xFF4ADE80.toInt() else 0xFFB5BAC1.toInt()), 300).build(); g.save(); g.translate(80f, y); sl.draw(g); g.restore(); y += sl.height + 2 }
                y += 16
            }
            shot("route_erledigt_en_dunkel", bm)
        } catch (e: Throwable) { all += "ERR|" + e.stackTraceToString().take(1500).replace("\n", " ~ ") }
        File("build/reports/shots").mkdirs(); File("build/reports/shots/x.txt").writeText(all.joinToString("\n")); org.junit.Assert.fail("pictures ready")
    }
    private fun shot(name: String, bm: Bitmap) { val o = java.io.ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.PNG, 100, o)
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|aa_$name|$i|$s" } }
}
