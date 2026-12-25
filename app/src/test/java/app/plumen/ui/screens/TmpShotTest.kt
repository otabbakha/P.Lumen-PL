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
        fun warm() { val w = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(w)) }
        run(1500); warm(); run(600); org.robolectric.shadows.ShadowChoreographer.setPaused(tail == 0L); act(a); run(wait); if (tail > 0) { warm(); run(tail) }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val pic = android.graphics.Picture(); v.draw(pic.beginRecording(v.width, v.height)); pic.endRecording(); Canvas(b).drawPicture(pic)
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    private fun tap(x: Float, y: Float): (ComponentActivity) -> Unit = { a ->
        val v = a.window.decorView; val d = a.resources.displayMetrics.density; val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x * d, y * d, 0)); v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x * d, y * d, 0))
    }
    @Composable private fun with(s: AppSettings, c: @Composable (AppSettings, ((AppSettings) -> AppSettings) -> Unit) -> Unit) { var now by remember { mutableStateOf(s) }; c(now) { now = it(now) } }
    private val vm by lazy { app.plumen.ui.MainViewModel(org.robolectric.RuntimeEnvironment.getApplication()).also { v -> v.update { it.copy(setupDone = true, termsAccepted = 11, evccOn = false) } } }
    private val ex = app.plumen.domain.LevelUse.Example(80.0, 62.0, 5.0, 8.3)
    private val day = java.time.LocalDate.of(2026, 12, 20)
    private fun page(name: String, m: ThemeMode) = shot(name, m) {
        Column(Modifier.padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            LevelNotice(ex, true, {}) {}
            Card(padding = 14.dp) { LevelPicture(ex) { 0.7f } }
            Card(padding = 14.dp) { LevelPicture(app.plumen.domain.LevelUse.Example(100.0, 94.0, 1.2, 2.6)) { 2.8f } }
            Card(padding = 14.dp) { LevelPicture(app.plumen.domain.LevelUse.Example(12.0, 4.0, 1.2, 3.6)) { 1.95f } }
            LevelLearning(2)
            Card(padding = 14.dp) { Txt(stringResource(R.string.level_how_title), size = 20); LevelHow(42.6, 2) {} }
            val st = app.plumen.domain.PeriodStats(540.0, 41, 100.0, 0.0, 19.1, null, 127.7, 5.0, 10.0, 0.0, emptyMap(), kwhEstimated = true)
            MonthCard(java.time.YearMonth.from(day), listOf(app.plumen.domain.TripGroup(listOf(app.plumen.db.Trip(vehicleId = "x", startTs = 1_797_760_000, endTs = 1_797_761_000, distanceKm = 5.0)))), st, day, false, onToggle = {}) {}
        }
    }
    private val old = mutableStateOf<app.plumen.domain.PeriodStats?>(null)
    private fun count(name: String, ms: Long) { old.value = null; shot(name, wait = ms, tail = 0, scale = 1f, act = { old.value = stats(11.6, 16.9, false) }) {
        Column(Modifier.padding(12.dp)) { MonthCard(java.time.YearMonth.from(day), listOf(app.plumen.domain.TripGroup(listOf(app.plumen.db.Trip(vehicleId = "x", startTs = 1_797_760_000, endTs = 1_797_761_000, distanceKm = 5.0)))), stats(19.1, 27.7, true), day, false, old.value, onToggle = {}) {} }
    } }
    private fun stats(use: Double, cost: Double, est: Boolean) = app.plumen.domain.PeriodStats(540.0, 41, 100.0, 0.0, use, null, cost, 5.0, 10.0, 0.0, emptyMap(), kwhEstimated = est)
    private fun at(m: Int) = 1_797_800_000L + m * 60L
    private fun bar(vararg q: Triple<Int, Int, Int>, end: Int? = q.last().second, kwh: Double = 13.6, run: Boolean = false, limit: Int? = null, first: Int) {
        val l = mutableListOf(at(q[0].first) to first.toDouble()); var lv = first
        q.forEach { (a, b, to) -> if (a != q[0].first) l += at(a) to lv.toDouble(); val m = (a + b) / 2; l += at(m) to ((lv + to) / 2).toDouble(); l += at(b) to to.toDouble(); lv = to }
        val c = app.plumen.domain.ChargeSections.course(l, emptyMap(), at(q[0].first), end?.let(::at), kwh, false, run)
        bars += { ChargeBar(c, run, limit) }
    }
    private val bars = mutableListOf<@Composable () -> Unit>()
    private fun bars(name: String, m: ThemeMode) = shot(name, m) { Column(Modifier.padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) { bars.forEach { it() } } }
    @Test @Config(application = app.plumen.PLumenApp::class, sdk = [34], qualifiers = "en-w390dp-h2200dp-xhdpi") fun all() {
        try {
            bar(Triple(0, 104, 78), first = 46)
            bar(Triple(0, 52, 61), Triple(132, 192, 78), first = 46)
            bar(Triple(0, 38, 57), Triple(68, 106, 68), Triple(156, 191, 78), first = 46)
            bar(Triple(0, 100, 75), Triple(140, 150, 78), first = 46)
            bar(Triple(0, 40, 32), Triple(70, 110, 44), Triple(150, 185, 54), Triple(225, 260, 64), Triple(300, 330, 72), Triple(390, 410, 78), kwh = 25.5, first = 20)
            bar(Triple(0, 55, 62), end = null, kwh = 6.9, run = true, limit = 80, first = 46)
            val on = app.plumen.domain.ChargeSections.course(listOf(0 to 46, 30 to 55, 60 to 64, 90 to 64, 150 to 64).map { at(it.first) to it.second.toDouble() }, mapOf(at(60) to false, at(90) to false, at(150) to true), at(0), null, 7.6, false, true)
            bars += { ChargeBar(on, true, 80) }
            bar(Triple(0, 30, 52), kwh = 1.4, first = 49)
            bar(Triple(0, 300, 100), kwh = 41.0, first = 3)
            val dc = app.plumen.domain.ChargeSections.course(listOf(0 to 12, 4 to 22, 8 to 34, 13 to 47, 18 to 58, 24 to 69, 33 to 80).map { at(it.first) to it.second.toDouble() }, emptyMap(), at(0), at(33), 31.8, true)
            bars.removeAt(3)
            bars += { ChargeBar(dc, false, null) }
            org.robolectric.RuntimeEnvironment.setQualifiers("en-w390dp-h2200dp-xhdpi"); bars("en", ThemeMode.DARK)
            org.robolectric.RuntimeEnvironment.setQualifiers("de-w390dp-h2200dp-xhdpi"); bars("de", ThemeMode.LIGHT)
            org.robolectric.RuntimeEnvironment.setQualifiers("fr-w360dp-h2200dp-xhdpi"); bars("fr", ThemeMode.DARK)
            org.robolectric.RuntimeEnvironment.setQualifiers("fr-w360dp-h3300dp-xhdpi"); org.robolectric.RuntimeEnvironment.setFontScale(1.6f); bars("frbig", ThemeMode.DARK)
        } catch (e: Throwable) { val w = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(w)); println(w); all += "ERR|" + w.toString().take(1500).replace("\n", " ~ ") }
        done("all")
    }
    private fun done(n: String) { File("build/reports/shots").mkdirs(); File("build/reports/shots/$n.txt").writeText(all.joinToString("\n")); fail("pictures ready") }
    private companion object { const val TX = 314f; const val TY = 357f }
}
