package app.plumen.ui.screens

import android.graphics.*
import android.text.*
import android.text.style.*
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.car.*
import app.plumen.domain.Stats
import app.plumen.ui.*
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TmpShotTest {
    private val all = mutableListOf<String>()
    private fun car(left: Boolean, flap: Boolean): Bitmap {
        val b = Bitmap.createBitmap(1000, 420, Bitmap.Config.ARGB_8888); val c = Canvas(b); val q = Paint(Paint.ANTI_ALIAS_FLAG)
        if (!left) c.scale(-1f, 1f, 500f, 0f)
        q.color = 0xFF6F7F92.toInt()
        c.drawPath(android.graphics.Path().apply { moveTo(10f, 330f); lineTo(20f, 220f); cubicTo(60f, 180f, 200f, 165f, 270f, 160f); cubicTo(360f, 40f, 420f, 5f, 560f, 0f); cubicTo(760f, 0f, 860f, 60f, 940f, 160f); lineTo(1000f, 200f); lineTo(1000f, 340f); close() }, q)
        q.color = 0xFF20262E.toInt()
        c.drawPath(android.graphics.Path().apply { moveTo(320f, 160f); cubicTo(400f, 60f, 450f, 45f, 570f, 42f); cubicTo(720f, 42f, 800f, 80f, 850f, 150f); close() }, q)
        q.color = 0xFFD02018.toInt(); c.drawRect(940f, 175f, 990f, 200f, q)
        for (x in listOf(190f, 790f)) {
            q.color = 0xFF101010.toInt(); c.drawCircle(x, 335f, 84f, q); q.color = 0xFFB0B4B8.toInt(); c.drawCircle(x, 335f, 60f, q); q.color = 0xFF60646A.toInt()
            for (i in 0 until 5) { c.save(); c.rotate(i * 72f, x, 335f); c.drawRect(x - 9f, 285f, x + 9f, 325f, q); c.restore() }
        }
        if (flap) { q.color = 0xFF2A3038.toInt(); q.style = Paint.Style.STROKE; q.strokeWidth = 3f; c.drawRoundRect(845f, 185f, 890f, 232f, 10f, 10f, q) }
        return b
    }
    private val app get() = RuntimeEnvironment.getApplication()
    private fun save(name: String, b: Bitmap) {
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    /** About what Android Auto makes of it: its own layout, with the real lines and the real picture. */
    private fun page(c: Canvas, x: Float, y: Float, dark: Boolean, names: List<Int>, rows: List<List<List<Part>>>, pic: Bitmap) {
        val ctx = app; val p = if (dark) DarkPalette else LightPalette
        c.save(); c.translate(x, y)
        val q = Paint(1); q.color = if (dark) 0xFF202328.toInt() else 0xFFF4F5F7.toInt(); c.drawRoundRect(0f, 0f, 1500f, 760f, 40f, 40f, q)
        val t = TextPaint(1); t.color = p.text.toArgb(); t.textSize = 38f; c.drawText("P.Lumen · SOH 94 %", 110f, 70f, t); c.drawText("22:40", 1350f, 70f, t)
        var top = 170f
        names.forEachIndexed { i, n ->
            t.textSize = 32f; t.color = p.text.toArgb(); c.drawText(ctx.getString(n), 50f, top, t); top += 14
            val list = CarText.lines(ctx, rows[i])
            rows[i].forEachIndexed { k, parts ->
                val src = list[k] as Spanned; val s = SpannableString(src.toString())
                src.getSpans(0, src.length, Any::class.java).forEach { sp ->
                    val a = src.getSpanStart(sp); val b = src.getSpanEnd(sp)
                    if (sp is androidx.car.app.model.CarIconSpan) {
                        val part = parts[src.getSpans(0, a + 1, androidx.car.app.model.CarIconSpan::class.java).size - 1]
                        s.setSpan(ImageSpan(ContextCompat.getDrawable(ctx, part.icon)!!.mutate().apply { setTint(p.gold.toArgb()); setBounds(0, 0, 40, 40) }, ImageSpan.ALIGN_CENTER), a, b, 33)
                    } else if (sp is androidx.car.app.model.ForegroundCarColorSpan) {
                        val col = when (sp.color) { androidx.car.app.model.CarColor.GREEN -> p.green; androidx.car.app.model.CarColor.YELLOW, androidx.car.app.model.CarColor.BLUE -> p.gold; else -> p.muted }
                        s.setSpan(ForegroundColorSpan(col.toArgb()), a, b, 33)
                    }
                }
                t.textSize = 38f; t.color = p.text.toArgb()
                val l = StaticLayout.Builder.obtain(s, 0, s.length, t, 700).build(); c.save(); c.translate(50f, top); l.draw(c); c.restore(); top += l.height + 8
            }
            top += 60
        }
        c.drawBitmap(pic, 760f, 110f, null)
        q.color = if (dark) 0xFF3A3F46.toInt() else 0xFFE3E6EA.toInt(); c.drawRoundRect(40f, 640f, 740f, 720f, 40f, 40f, q); q.color = p.gold.toArgb(); c.drawRoundRect(760f, 640f, 1460f, 720f, 40f, 40f, q)
        t.textSize = 32f; t.textAlign = Paint.Align.CENTER; t.color = p.text.toArgb(); c.drawText(ctx.getString(R.string.aa_route_planner), 390f, 692f, t); t.color = if (dark) 0xFF16181C.toInt() else -1; c.drawText(ctx.getString(R.string.aa_nearest), 1110f, 692f, t); t.textAlign = Paint.Align.LEFT
        c.restore()
    }
    @Test @Config(application = app.plumen.PLumenApp::class, sdk = [34], qualifiers = "en-w390dp-h800dp-xhdpi") fun all() {
        try {
            val stops = listOf(AutoStop("A", 1.0, 1.0, 98.0, 38.0, 70.0, 25), AutoStop("B", 1.0, 2.0, 250.0, 21.0, 55.0, 18))
            val route = AutoRoute(stops, "Z", 1.0, 3.0, 412.0, 44.0, 0, 0.0)
            val trip = AutoTrip(18.4, 1.02, 14.2, false, false, Stats.VsUsual(8.0))
            val home = AutoHome(62.0, 210.0, 90, false, false, null, null, 1L, trip, null)
            for ((l, r) in listOf("en" to "US", "de" to "DE", "fr" to "FR")) {
                RuntimeEnvironment.setQualifiers("$l-r$r-w390dp-h800dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale(l, r))
                val b = Bitmap.createBitmap(3080, 2360, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFF0A0B0D.toInt())
                val home2 = home.copy(trip = trip.copy(vs = Stats.VsUsual(-8.0), about = true, use = 12.6), route = route.copy(target = 1, drivenKm = 99.0))
                val last = home.copy(level = 31.0, trip = trip.copy(vs = null), route = route.copy(target = 2, drivenKm = 251.0))
                val load = home.copy(level = 54.0, limit = 80, charging = true, kw = 50.0, fullAt = 1893538800)
                val ps = CarPicture(app); val cars = Bitmap.createScaledBitmap(car(true, false), 620, 260, true)
                fun one(i: Int, d: AutoHome, dark: Boolean, driving: Boolean = false) {
                    val pic = ps.get(PictureOf(dark, d.level, d.limit, driving, d.route.takeIf { !d.charging }, cars))
                    if (d.charging) page(c, 20f + 1540 * (i % 2), 20f + 780 * (i / 2), dark, listOf(R.string.state_charging, R.string.aa_last_trip), listOf(CarText.charging(app, d), CarText.chargingTrip(d.trip)), pic)
                    else page(c, 20f + 1540 * (i % 2), 20f + 780 * (i / 2), dark, listOf(R.string.aa_range, R.string.aa_last_trip), listOf(CarText.range(d, true), CarText.trip(app, d.trip, dark)), pic)
                }
                one(0, home, true); one(1, home, false); one(2, home2, true, true); one(3, last, false, true); one(4, load, true); one(5, home.copy(level = 5.0, limit = 0, route = route), true)
                c.drawBitmap(CarPicture.pin(app, "1", true, true), 1500f, 700f, null); c.drawBitmap(CarPicture.pin(app, "2", false, true), 1580f, 700f, null); c.drawBitmap(CarPicture.pin(app, null, false, true), 1660f, 700f, null); c.drawBitmap(CarPicture.pin(app, "3", false, false), 1740f, 700f, null)
                save("aa_$l", b)
            }
        } catch (e: Throwable) { val w = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(w)); println(w); all += "ERR|" + w.toString().take(1500).replace("\n", " ~ ") }
        walk()
        File("build/reports/shots").mkdirs(); File("build/reports/shots/all.txt").writeText(all.joinToString("\n")); fail("pictures ready")
    }

    private fun walk() = try {
        val a = app as app.plumen.PLumenApp; val repo = a.repository
        repo.settings.update { it.copy(demo = true, setupDone = true, termsAccepted = 11) }
        val ctx = androidx.car.app.testing.TestCarContext.createCarContext(a)
        androidx.car.app.CarContext::class.java.declaredMethods.first { it.name == "updateHandshakeInfo" }.apply { isAccessible = true }.invoke(ctx, androidx.car.app.HandshakeInfo("host", 7))
        fun idle(ms: Int = 1500) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20) } }
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.load() } }
        fun tell(n: String, t: Any?) { all += "WALK|$n|" + when (t) {
            is androidx.car.app.model.PaneTemplate -> "pane loading=${t.pane.isLoading} title=${t.title} strip=${t.actionStrip?.actions?.map { it.title }} rows=" + t.pane.rows.map { r -> r.title.toString() + r.texts.map { it.toString() } } + " image=${t.pane.image != null}"
            is androidx.car.app.model.PlaceListMapTemplate -> "map loading=${t.isLoading} title=${t.title} rows=" + t.itemList?.items?.map { r -> (r as androidx.car.app.model.Row).title.toString() + r.texts.map { it.toString() } } + " none=${t.itemList?.noItemsMessage}"
            is androidx.car.app.model.ListTemplate -> "list loading=${t.isLoading} title=${t.title} rows=" + t.singleList?.items?.map { r -> (r as androidx.car.app.model.Row).title.toString() } + " none=${t.singleList?.noItemsMessage}"
            else -> "$t" } }
        val sm = ctx.getCarService(androidx.car.app.testing.TestScreenManager::class.java)
        fun run(n: String, s: androidx.car.app.Screen) = androidx.car.app.testing.ScreenController(s).also { k -> k.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); idle(); tell(n, s.onGetTemplate()) }
        val asked = kotlinx.coroutines.flow.MutableStateFlow(true)
        val h = run("home", HomeScreen(ctx, asked)); val hs = h.screen as HomeScreen
        kotlinx.coroutines.runBlocking { repo.send(app.plumen.remote.Command.CHARGE_START) }; idle(); tell("home charging", hs.onGetTemplate())
        all += "WALK|charging=${repo.status.value?.charging} pushed=${sm.screensPushed.map { it.javaClass.simpleName }} top=${runCatching { sm.top.javaClass.simpleName }}"
        val d = kotlinx.coroutines.runBlocking { AutoHome.load(a, repo.status.value!!) }
        run("charging", ChargingScreen(ctx, asked, d))
        kotlinx.coroutines.runBlocking { repo.send(app.plumen.remote.Command.CHARGE_STOP) }; idle()
        all += "WALK|after stop removed=${sm.screensRemoved.map { it.javaClass.simpleName }}"
        run("chargers", ChargersScreen(ctx)); run("where", WhereToScreen(ctx))
        val st = List(2) { AutoStop("S$it", 1.0, 1.0 + it, 80.0 * (it + 1), 18.0, 70.0, 25) }
        run("route", RouteScreen(ctx, AutoRoute(st, "Z", 1.0, 3.0, 300.0, 34.0, 1, 81.0)))
        Unit
    } catch (e: Throwable) { val w = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(w)); println(w); all += "ERR|" + w.toString().take(2500).replace("\n", " ~ ") }
}
