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
            try {
                val (pl, done, st) = demo()
                val r = AutoRoute.of(pl, null, null, done, st)!!
                val h = AutoHome(st.soc, 188.0, 80, false, null, null, 1893492000, null, r)
                val a = CarText.lines(c, listOf(CarText.range(h, true), listOf(listOf(Part(road, "≈ 80 km"), Part(cost, if (de) "≈ 8,40 €" else "≈ 8.40 €")), listOf(Part(R.drawable.ic_a_down, if (de) "−8 %" else c.getString(R.string.aa_less, "8 %"), g), Part(R.drawable.ic_a_average, if (de) "≈ 14,9 kWh/100 km" else "≈ 14.9 kWh/100 km")))))
                rows(c, dark, "home_${lang}_$m", listOf(c.getString(R.string.aa_range) to a[0], c.getString(R.string.aa_trip) to a[1]), "Ø ≈ 96 km/h", high = true, route = r)
            } catch (e: Throwable) { all += "ERR|" + e.stackTraceToString().take(1500).replace("\n", " ~ ") }
        }
        try {
            java.util.Locale.setDefault(java.util.Locale.ENGLISH); val c = base
            val r = demo().let { AutoRoute.of(it.first, null, null, it.second, it.third)!! }
            val list = routeRows(c, r, 6) { _, _, _ -> }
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
            shot("route_en_dunkel", bm)
        } catch (e: Throwable) { all += "ERR|" + e.stackTraceToString().take(1500).replace("\n", " ~ ") }
        File("build/reports/shots").mkdirs(); File("build/reports/shots/x.txt").writeText(all.joinToString("\n")); org.junit.Assert.fail("pictures ready")
    }
    private fun shot(name: String, bm: Bitmap) { val o = java.io.ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.PNG, 100, o)
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|aa_$name|$i|$s" } }
}

internal fun demo(): Triple<app.plumen.ui.screens.Planned, app.plumen.domain.StopsDone, app.plumen.domain.VehicleStatus> {
    fun ch(n: String, op: String, at: Double, kw: Double) = app.plumen.route.Candidate(app.plumen.car.Charger(n, 0.0, 0.0, at / 10, 4, kw, true, false, op, preferred = true), at, 0.4)
    val a = ch("EnBW Musterstadt Ost", "EnBW", 150.0, 300.0); val b = ch("EnBW Rosenau", "EnBW", 305.0, 300.0)
    val road = app.plumen.route.Road(listOf(app.plumen.route.RoutePoint(0.0, 0.0, 0.0), app.plumen.route.RoutePoint(0.0, 5.0, 430.0)), 430.0, 255.0)
    val input = app.plumen.route.PlanInput(80.0, 15, 80, 46.0, 18.0, 0.5, setOf("EnBW"), homePrice = 0.3, startOdo = 1000.0)
    val plan = app.plumen.route.TripPlan(road, listOf(app.plumen.route.Stop(a, 21.2, 80.0, 28, 27.0, 13.5, emptyList()), app.plumen.route.Stop(b, 19.2, 69.1, 25, 23.0, 11.5, emptyList())), 431.0, 255.0, 308.0, 20.0, true)
    val pl = app.plumen.ui.screens.Planned(plan, listOf(a, b), input, app.plumen.ui.Found("Musterhafen", "", 0.0, 5.0), app.plumen.ui.screens.Stations.LOADED)
    val done = app.plumen.domain.StopsDone(pl.at, setOf(0), setOf(0), from = app.plumen.domain.StopsDone.From(150.0, 1150.4, 80.0, 0))
    return Triple(pl, done, app.plumen.domain.VehicleStatus(fetchedAt = pl.at, soc = 55.0, odometerKm = 1230.4))
}
