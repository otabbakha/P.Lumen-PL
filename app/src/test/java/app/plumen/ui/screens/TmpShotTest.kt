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

    private val B = 1_798_300_000_000L
    private fun rep(c: app.plumen.remote.Command, q: app.plumen.remote.CommandProblem) = app.plumen.remote.CommandReport(c, B, q, emptyList())
    private fun prog(c: app.plumen.remote.Command, q: app.plumen.remote.CommandProblem, set: Boolean = false) = app.plumen.remote.CommandProgress(1, c, set, app.plumen.remote.CommandStep.ACCEPTED, error = q.text, report = rep(c, q))
    @Composable private fun page(top: @Composable () -> Unit) { Column(Modifier.padding(16.dp)) { Txt("My car", size = 22); top(); androidx.compose.foundation.layout.Spacer(Modifier.padding(9.dp)); Card(padding = 8.dp) { ListRow(Ic.pin, "Location", value = "Home") {}; Divider(); ListRow(Ic.wrench, "Service", value = "24 000 km") {} } } }
    private fun drag(to: Float, up: Boolean = false): (ComponentActivity) -> Unit = { a -> val v = a.window.decorView; val d = a.resources.displayMetrics.density; val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 60 * d, 90 * d, 0)); for (i in 1..12) v.dispatchTouchEvent(MotionEvent.obtain(t, t + i * 40L, MotionEvent.ACTION_MOVE, (60 + (to - 60) * i / 12) * d, 90 * d, 0)) }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en-w390dp-h400dp-xhdpi") fun all() {
        try {
            val W = app.plumen.remote.Command.WAKE; val C = app.plumen.remote.Command.CLIMATE_ON; val X = app.plumen.remote.CommandProblem.CAR; val U = app.plumen.remote.CommandProblem.UNCONFIRMED
            val wake: @Composable () -> Unit = { page { CommandCard(prog(W, X), true, {}, {}, {}) } }
            val row: @Composable () -> Unit = { page { LastCommandFailed(rep(W, X)) {} } }
            for ((m, t) in listOf(ThemeMode.DARK to "d", ThemeMode.LIGHT to "l")) {
                shot("wake_$t", m, content = wake); shot("row_$t", m, content = row)
                shot("clim_$t", m) { page { CommandCard(prog(C, U), true, {}, {}, {}) } }
            }
            for (i in 0..7) shot("x$i", scale = 1f, wait = 50L + i * 100, tail = 0L, act = tap(350f, 78f), content = wake)
            shot("run_d") { page { CommandCard(app.plumen.remote.CommandProgress(2, W), true, {}, {}, {}) } }
            shot("half_d", act = drag(200f), content = wake)
            shot("rowhalf_d", act = drag(200f), content = row)
            set("de-w360dp-h400dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale.GERMAN)
            shot("de_long") { page { CommandCard(prog(app.plumen.remote.Command.CHARGE_START, X, true), true, {}, {}, {}) } }
            shot("de_row", content = row)
        } catch (e: Throwable) { val w = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(w)); println(w); all += "ERR|" + w.toString().take(1500).replace("\n", " ~ ") }
        done("all")
    }
    private fun done(n: String) { File("build/reports/shots").mkdirs(); File("build/reports/shots/$n.txt").writeText(all.joinToString("\n")); fail("pictures ready") }
}
