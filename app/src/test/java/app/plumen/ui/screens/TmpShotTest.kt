package app.plumen.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.data.AppSettings
import app.plumen.data.PriceMode
import app.plumen.data.ThemeMode
import app.plumen.ui.*
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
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
    private val pics = (0 until 8).map { "https://example.org/$it" }

    private fun shot(name: String, mode: ThemeMode = ThemeMode.DARK, load: Boolean = true, wait: Long = 300, tail: Long = 600, scale: Float = 0f, act: (ComponentActivity) -> Unit = {}, content: @Composable () -> Unit) {
        android.provider.Settings.Global.putFloat(org.robolectric.RuntimeEnvironment.getApplication().contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        println("TMP $name"); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(a).components { add(coil.intercept.Interceptor { ch ->
            val n = ch.request.data.toString().substringAfterLast("/").substringBefore("?").toInt()
            if (!load && n != 3) kotlinx.coroutines.delay(100_000)
            val full = car(n % 2 == 0, n % 3 != 1)
            val bm = when (n) { 0, 3 -> Bitmap.createScaledBitmap(full, 700, 420, true); 5 -> Bitmap.createScaledBitmap(full, 600, 420, true); else -> full }
            coil.request.SuccessResult(android.graphics.drawable.BitmapDrawable(a.resources, bm), ch.request, coil.decode.DataSource.NETWORK)
        }) }.build())
        a.setContent { PLumenTheme(mode) { Box(Modifier.fillMaxSize().background(P.c.background)) { content() } } }
        fun run(ms: Long) { val end = System.nanoTime() + 20_000_000_000L; var t = 0L; while (t < ms && System.nanoTime() < end) { Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); Thread.sleep(if (tail == 0L) 50 else 12); t += 50 } }
        val v = a.window.decorView
        fun warm() { roots().filter { it.width > 0 && it.height > 0 }.forEach { r -> r.draw(Canvas(Bitmap.createBitmap(r.width, r.height, Bitmap.Config.ARGB_8888))) }; val w = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(w)) }
        run(1500); warm(); run(600); org.robolectric.shadows.ShadowChoreographer.setPaused(tail == 0L); act(a); run(wait); if (tail > 0) { warm(); run(tail) }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val pic = android.graphics.Picture(); val rec = pic.beginRecording(v.width, v.height); roots().forEach { r -> val lp = r.layoutParams as? android.view.WindowManager.LayoutParams; rec.save(); if (r !== v) { rec.drawColor(0x80000000.toInt()); rec.translate((v.width - r.width) / 2f, if (r.height < v.height) (v.height - r.height) / 2f else 0f) }; r.draw(rec); rec.restore() }; pic.endRecording(); Canvas(b).drawPicture(pic)
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    @Suppress("UNCHECKED_CAST") private fun roots(): List<android.view.View> { val c = Class.forName("android.view.WindowManagerGlobal"); val g = c.getMethod("getInstance").invoke(null); return (c.getDeclaredField("mViews").apply { isAccessible = true }.get(g) as List<android.view.View>).filter { it.isAttachedToWindow }.takeLast(6).let { l -> val i = l.indexOfLast { it.context is ComponentActivity || it.javaClass.simpleName == "DecorView" && it.parent == null }; l } }
    private fun tap(x: Float, y: Float): (ComponentActivity) -> Unit = { a ->
        val v = a.window.decorView; val d = a.resources.displayMetrics.density; val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x * d, y * d, 0)); v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x * d, y * d, 0))
    }
    @Composable private fun with(s: AppSettings, c: @Composable (AppSettings, ((AppSettings) -> AppSettings) -> Unit) -> Unit) { var now by remember { mutableStateOf(s) }; c(now) { now = it(now) } }
    private val model by lazy { app.plumen.ui.MainViewModel(org.robolectric.RuntimeEnvironment.getApplication()).also { v -> v.update { it.copy(setupDone = true, termsAccepted = 11, evccOn = false) } } }
    private fun set(q: String) = org.robolectric.RuntimeEnvironment.setQualifiers(q)
    private val W = app.plumen.domain.ServiceWork.entries.associateBy { it.name }
    private fun e(id: String, d: String, km: Double?, vararg w: String, cost: Double? = null, y: Int = 0, shop: String = "", note: String = "") = app.plumen.domain.ServiceEntry(id, d, km, w.toList(), shop, cost, "EUR", note, y)
    private val two = listOf(e("a", "2026-12-19", 23480.0, "REGULAR", cost = 189.0, shop = "Garage Birkenhof", note = "Cabin filter changed too."), e("b", "2026-06-03", 18920.0, "BRAKES", "BRAKE_FLUID", y = 2))
    private val many = two + (1..5).map { e("m$it", "2025-0$it-11", 10000.0 - it * 900, "TYRES", "BATTERY_12V", "AIR_CON", cost = if (it == 2) 1249.5 else null) }
    private val gone = app.plumen.domain.ServiceReset.Found("2026-12-26", 23620.0, confirmed = true)
    private fun part(n: String, m: ThemeMode, log: List<app.plumen.domain.ServiceEntry>, reset: app.plumen.domain.ServiceReset.Found? = null) = shot(n, m) {
        Sheet(stringResource(R.string.row_service), {}) {
            Txt(stringResource(R.string.service_next), size = 13, color = P.c.muted, modifier = Modifier.padding(horizontal = 4.dp)); Txt(Fmt.km(24860.0), size = 34, modifier = Modifier.padding(horizontal = 4.dp))
            SectionLabel(stringResource(R.string.service_also)); SheetCard { row { SheetLine(stringResource(R.string.battery_12v), "85 %", icon = Ic.battery12v) } }
            ServiceLogPart(log, reset, app.plumen.domain.Powertrain.ELECTRIC, 23620.0, emptyList(), {}, {}, {})
        }
    }
    private fun edit(n: String, m: ThemeMode, x: app.plumen.domain.ServiceEntry, new: Boolean, drive: app.plumen.domain.Powertrain = app.plumen.domain.Powertrain.ELECTRIC) = shot(n, m) { ServiceEntrySheet(x, new, drive, 23620.0, emptyList(), {}, {}, {}) }
    @Test @Config(application = app.plumen.PLumenApp::class, sdk = [34], qualifiers = "en-w390dp-h844dp-xhdpi") fun all() {
        try {
            for ((l, m) in listOf("pt" to ThemeMode.DARK, "fr" to ThemeMode.LIGHT)) {
                set("$l-w${360}dp-h844dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale(l))
                part("log_$l", m, if (l == "de") many else two); part("empty_$l", m, emptyList()); part("reset_$l", m, two.drop(1), gone)
                edit("add_$l", m, e("n", "2026-12-26", null, "BRAKES", "TYRES"), true, if (l == "fr") app.plumen.domain.Powertrain.PLUGIN_HYBRID else app.plumen.domain.Powertrain.ELECTRIC)
                edit("edit_$l", m, two[0], false)
            }
            fun chip(a: ComponentActivity) { val r = roots().last(); val t = SystemClock.uptimeMillis(); val d = a.resources.displayMetrics.density
                r.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 90 * d, (r.height / d - 150) * d, 0)); r.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 90 * d, (r.height / d - 150) * d, 0)) }
            fun idle() { repeat(20) { Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); Thread.sleep(10) } }
            fun back() { roots().last().let { r -> r.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK)); r.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK)) } }
            set("en-w390dp-h844dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale.ENGLISH)
            var closed = 0
            val add: @Composable () -> Unit = { ServiceEntrySheet(e("n", "2026-12-26", null, "BRAKES"), true, app.plumen.domain.Powertrain.ELECTRIC, 23620.0, emptyList(), { closed++ }, {}, {}) }
            shot("chip", act = { chip(it) }, content = add)
            shot("back", act = { chip(it); idle(); back(); idle(); println("WALK closed after back with changes: $closed, windows ${roots().size}") }, content = add)
            shot("backkeep", act = { chip(it); idle(); back(); idle(); back(); idle(); println("WALK closed after keeping: $closed, windows ${roots().size}") }, content = add)
            shot("backclean", act = { back(); idle(); println("WALK closed after back without changes: $closed, windows ${roots().size}") }, content = add)
            shot("date", act = { a -> val r = roots().last(); val t = SystemClock.uptimeMillis(); val d = a.resources.displayMetrics.density; val y = r.height - 470 * d
                r.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 90 * d, y, 0)); r.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 90 * d, y, 0)) }, content = add)
        } catch (e: Throwable) { val w = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(w)); println(w); all += "ERR|" + w.toString().take(1500).replace("\n", " ~ ") }
        done("all")
    }
    private fun done(n: String) { File("build/reports/shots").mkdirs(); File("build/reports/shots/$n.txt").writeText(all.joinToString("\n")); fail("pictures ready") }
    private companion object { const val TX = 314f; const val TY = 357f }
}
