package app.plumen.car
import android.graphics.*
import android.text.*
import android.text.style.*
import androidx.car.app.model.*
import androidx.car.app.testing.TestCarContext
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.ui.Fmt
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

        fun rows(c: android.content.Context, dark: Boolean, name: String, t: List<Pair<String, List<CharSequence>>>, speed: String? = null, high: Boolean = false, route: AutoRoute? = null, curveSteps: List<app.plumen.domain.ChargeSections.Step> = emptyList(), charging: Boolean = false) {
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
            val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f; color = if (dark) -1 else 0xFF16181C.toInt() }
            g.drawText("P.Lumen · SOH 94 %", 90f, 54f, head)
            ContextCompat.getDrawable(c, R.drawable.logo_mark)?.mutate()?.run { setTint(head.color); setBounds(28, 20, 76, 68); draw(g) }
            val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = if (dark) 0xFFA5ABB3.toInt() else 0xFF6B717A.toInt() }; g.drawRoundRect(640f, 14f, 776f, 74f, 30f, 30f, pill)
            ContextCompat.getDrawable(c, R.drawable.ic_a_refresh)?.mutate()?.run { setTint(head.color); setBounds(656, 32, 680, 56); draw(g) }; g.drawText("22:40", 688f, 53f, TextPaint(head).apply { textSize = 26f })
            g.drawBitmap(CarPicture(c).get(PictureOf(dark, if (charging) 54.0 else 62.0, 80, charging, route.takeIf { !charging }?.copy(restKm = null), curve = curveSteps)), null, RectF(576f, 92f, 776f, 312f), Paint(Paint.FILTER_BITMAP_FLAG))
            // The place of the two buttons.
            val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) 0xFF55585E.toInt() else 0xFFCFD3D8.toInt() }; g.drawRoundRect(24f, 323f, 394f, 387f, 32f, 32f, q); q.color = if (dark) 0xFFF0C04A.toInt() else 0xFF3D8FE0.toInt(); g.drawRoundRect(406f, 323f, 776f, 387f, 32f, 32f, q)
            val word = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; typeface = Typeface.create("sans-serif-medium", 0); textAlign = Paint.Align.CENTER; color = if (dark) -1 else 0xFF16181C.toInt() }
            g.drawText(c.getString(R.string.aa_route_planner), 209f, 363f, word); word.color = 0xFF16181C.toInt(); g.drawText(c.getString(R.string.aa_nearest), 591f, 363f, word)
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
                val now = pl.at; val sv = st.copy(updatedAt = now)
                val r = AutoRoute.of(pl, null, null, done, sv, now)!!
                fun row(g: List<Part>) = listOf(g)
                val second = if (de) "154,2 km" else "154.2 km"
                fun page(name: String, h: AutoHome, title: Int) {
                    val x = CarText.lines(c, listOf(CarText.range(h, true), listOf(listOf(Part(road, second), Part(cost, if (de) "\u2248 13,90 \u20AC" else "\u2248 13.90 \u20AC")))))
                    rows(c, dark, "${name}_${lang}_$m", listOf(c.getString(title) to x[0], c.getString(R.string.aa_last_trip) to x[1]), route = h.route)
                }
                val h = AutoHome(st.soc, 188.0, 80, false, null, null, 1893492000, null, r)
                all += "RES|rest ${r.restKm}"
                page("rest_stopp", h, R.string.aa_range)
                page("rest_ziel", h.copy(route = r.copy(target = 2, done = setOf(0, 1), drivenKm = 305.0, restKm = 126.0)), R.string.aa_range)
                page("ohne_route", h.copy(route = null), R.string.aa_range)
                val steps = listOf(12.0 to 62.0, 14.0 to 84.0, 16.0 to 94.0, 20.0 to 97.0, 25.0 to 97.0, 30.0 to 95.0, 35.0 to 91.5, 40.0 to 87.0, 45.0 to 82.0, 50.0 to 77.5, 54.0 to 74.0).zipWithNext { a, b -> app.plumen.domain.ChargeSections.Step(a.first, b.first, (a.second + b.second) / 2, 0, 60) }
                val x = CarText.lines(c, listOf(listOf(listOf(Part(R.drawable.ic_a_plug, "\u2248 74 kW", g)), listOf(Part(R.drawable.ic_a_clock, c.getString(R.string.aa_at, "80 %", "23:02"), g))), listOf(listOf(Part(road, second), Part(cost, if (de) "\u2248 13,90 \u20AC" else "\u2248 13.90 \u20AC")))))
                for (k in listOf(true, false)) rows(c, dark, (if (k) "laden_kurve" else "laden_heute") + "_${lang}_$m", listOf(c.getString(R.string.state_charging) to x[0], c.getString(R.string.aa_last_trip) to x[1]), curveSteps = if (k) steps else emptyList(), charging = true)
            } catch (e: Throwable) { all += "ERR|" + e.stackTraceToString().take(1500).replace("\n", " ~ ") }
        }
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
