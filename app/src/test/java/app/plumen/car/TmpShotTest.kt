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

        fun rows(c: android.content.Context, dark: Boolean, name: String, t: List<Pair<String, List<CharSequence>>>, speed: String? = null, high: Boolean = false, route: AutoRoute? = null, curve: Boolean = false, charging: Boolean = false) {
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
            if (curve) g.drawBitmap(curvePic(c, dark), null, RectF(576f, 92f, 776f, 312f), Paint(Paint.FILTER_BITMAP_FLAG))
            else g.drawBitmap(CarPicture(c).get(PictureOf(dark, if (charging) 54.0 else 62.0, 80, charging, route)).copy(Bitmap.Config.ARGB_8888, true).also { b -> speed?.let { v -> Paint(Paint.ANTI_ALIAS_FLAG).run { textSize = 86f; color = if (dark) 0xFFB5BAC1.toInt() else 0xFF5C626B.toInt(); val w = measureText(v); all += "RES|$name|speed ${w.toInt()} of 720"; android.graphics.Canvas(b).drawText(v, (720 - w) / 2, if (high) 125f else 755f, this) } } }, null, RectF(576f, 92f, 776f, 312f), Paint(Paint.FILTER_BITMAP_FLAG))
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
                val r = AutoRoute.of(pl, null, null, done, st)!!
                val h = AutoHome(st.soc, 188.0, 80, false, null, null, 1893492000, null, r)
                val a = CarText.lines(c, listOf(CarText.range(h, true), listOf(listOf(Part(road, "≈ 80 km"), Part(cost, if (de) "≈ 8,40 €" else "≈ 8.40 €")), listOf(Part(R.drawable.ic_a_down, if (de) "−8 %" else c.getString(R.string.aa_less, "8 %"), g), Part(R.drawable.ic_a_average, if (de) "≈ 14,9 kWh/100 km" else "≈ 14.9 kWh/100 km")))))
                val trip = a[1]
                val h0 = CarText.range(h, true)
                val rest = Fmt.km(r.stops[r.target].km - (r.drivenKm ?: 230.0))
                fun page(name: String, first: List<Part>, route: AutoRoute?) {
                    val x = CarText.lines(c, listOf(listOf(first), listOf(listOf(Part(road, "≈ 80 km"), Part(cost, if (de) "≈ 8,40 €" else "≈ 8.40 €")), listOf(Part(R.drawable.ic_a_down, if (de) "8 % weniger" else c.getString(R.string.aa_less, "8 %"), g), Part(R.drawable.ic_a_average, if (de) "≈ 14,9 kWh/100 km" else "≈ 14.9 kWh/100 km")))))
                    rows(c, dark, "${name}_${lang}_$m", listOf(c.getString(R.string.aa_range) to x[0], c.getString(R.string.aa_trip) to x[1]), "Ø ≈ 96 km/h", high = true, route = route)
                }
                val gauge = Part(R.drawable.ic_a_gauge, Fmt.km(210.0), g)
                page("rest_stopp", listOf(gauge, Part(R.drawable.ic_q_bolt, "≈ $rest · 40 %", g)), r)
                page("rest_ziel", listOf(gauge, Part(R.drawable.ic_a_flag, "≈ " + Fmt.km(126.0) + " · 25 %", g)), r.copy(target = 2, done = setOf(0, 1), drivenKm = 305.0))
                page("ohne_route", listOf(gauge), null)
                val x = CarText.lines(c, listOf(listOf(listOf(Part(R.drawable.ic_a_plug, "≈ 74 kW", g)), listOf(Part(R.drawable.ic_a_clock, c.getString(R.string.aa_at, "80 %", "23:02"), g))), listOf(listOf(Part(road, if (de) "154,2 km" else "154.2 km"), Part(cost, if (de) "≈ 13,90 €" else "≈ 13.90 €")))))
                for (k in listOf(true, false)) rows(c, dark, (if (k) "laden_kurve" else "laden_heute") + "_${lang}_$m", listOf(c.getString(R.string.state_charging) to x[0], c.getString(R.string.aa_last_trip) to x[1]), curve = k, charging = true)
            } catch (e: Throwable) { all += "ERR|" + e.stackTraceToString().take(1500).replace("\n", " ~ ") }
        }
        File("build/reports/shots").mkdirs(); File("build/reports/shots/x.txt").writeText(all.joinToString("\n")); org.junit.Assert.fail("pictures ready")
    }
    /** The battery page while charging: the level, below it the power by level so far. */
    private fun curvePic(ctx: android.content.Context, dark: Boolean): Bitmap {
        val b = Bitmap.createBitmap(720, 792, Bitmap.Config.ARGB_8888); val c = Canvas(b); val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val green = if (dark) 0xFF4ADE80.toInt() else 0xFF2A8F52.toInt(); val grid = if (dark) 0xFF5D6168.toInt() else 0xFFC2C6CC.toInt(); val accent = if (dark) 0xFFF0C04A.toInt() else 0xFF3D8FE0.toInt()
        q.color = green; q.textSize = 160f; q.typeface = Typeface.DEFAULT_BOLD
        val pct = "54 %"; val w = q.measureText(pct); val x0 = (720 - w - 130) / 2
        ContextCompat.getDrawable(ctx, R.drawable.ic_q_bolt)!!.mutate().run { setTint(green); setBounds(x0.toInt(), 58, x0.toInt() + 120, 178); draw(c) }
        c.drawText(pct, x0 + 130, 175f, q)
        val l = 10f; val r = 710f; val top = 270f; val base = 670f
        fun x(s: Double) = (l + (r - l) * s / 100).toFloat()
        fun y(k: Double) = (base - (base - top) * k / 100).toFloat()
        q.color = grid; q.strokeWidth = 5f; for (k in listOf(0.0, 50.0, 100.0)) c.drawLine(l, y(k), r, y(k), q)
        val pts = listOf(12.0 to 62.0, 14.0 to 84.0, 16.0 to 94.0, 20.0 to 97.0, 25.0 to 97.0, 30.0 to 95.0, 35.0 to 91.5, 40.0 to 87.0, 45.0 to 82.0, 50.0 to 77.5, 54.0 to 74.0)
        val path = Path(); pts.forEachIndexed { i, (s, k) -> if (i == 0) path.moveTo(x(s), y(k)) else { val (a, d) = pts[i - 1]; path.lineTo(x(s), y(k)) } }
        val area = Path(path).apply { lineTo(x(54.0), base); lineTo(x(12.0), base); close() }
        q.color = green; q.alpha = 70; c.drawPath(area, q); q.alpha = 255
        q.style = Paint.Style.STROKE; q.strokeWidth = 16f; q.strokeCap = Paint.Cap.ROUND; q.strokeJoin = Paint.Join.ROUND; c.drawPath(path, q); q.style = Paint.Style.FILL
        c.drawCircle(x(54.0), y(74.0), 22f, q)
        q.color = accent; c.drawRoundRect(x(80.0) - 7, top - 10, x(80.0) + 7, base + 10, 7f, 7f, q)
        q.color = if (dark) 0xFFB5BAC1.toInt() else 0xFF5C626B.toInt(); q.typeface = Typeface.DEFAULT; q.textSize = 62f
        c.drawText("0", l, 750f, q); c.drawText("50", x(50.0) - q.measureText("50") / 2, 750f, q); val e = "100 %"; c.drawText(e, r - q.measureText(e), 750f, q)
        return b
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
