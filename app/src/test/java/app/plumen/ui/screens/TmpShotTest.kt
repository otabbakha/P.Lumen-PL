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

    private fun shot(name: String, mode: ThemeMode = ThemeMode.DARK, load: Boolean = true, wait: Long = 300, act: (ComponentActivity) -> Unit = {}, content: @Composable () -> Unit) {
        android.provider.Settings.Global.putFloat(org.robolectric.RuntimeEnvironment.getApplication().contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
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
        fun run(ms: Long) { val end = System.nanoTime() + 20_000_000_000L; var t = 0L; while (t < ms && System.nanoTime() < end) { Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); Thread.sleep(12); t += 50 } }
        val v = a.window.decorView
        fun warm() { val w = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(w)) }
        run(1500); warm(); run(600); act(a); run(wait); warm(); run(600)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val pic = android.graphics.Picture(); v.draw(pic.beginRecording(v.width, v.height)); pic.endRecording(); Canvas(b).drawPicture(pic)
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    private fun tap(x: Float, y: Float): (ComponentActivity) -> Unit = { a ->
        val v = a.window.decorView; val d = a.resources.displayMetrics.density; val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x * d, y * d, 0)); v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x * d, y * d, 0))
    }
    @Composable private fun with(s: AppSettings, c: @Composable (AppSettings, ((AppSettings) -> AppSettings) -> Unit) -> Unit) { var now by remember { mutableStateOf(s) }; c(now) { now = it(now) } }
    private fun words(l: String, m: ThemeMode) {
        val zone = app.plumen.domain.Stats.zone
        fun ts(y: Int, mo: Int, d: Int) = java.time.LocalDate.of(y, mo, d).atTime(12, 0).atZone(zone).toEpochSecond()
        fun trip(i: Long, km: Double = 12.0) = app.plumen.db.Trip(id = i, vehicleId = "v", startTs = ts(2026, 3, 2) + i * 86400, endTs = ts(2026, 3, 2) + i * 86400 + 1500, distanceKm = km, source = "file", fileId = 1,
            startAddress = "Musterweg 1 00001 Musterstadt", endAddress = "Beispielallee 22 00002 Lindenau")
        val rows = app.plumen.domain.TripFile.Rows(emptyList(), 5)
        fun plan(n: Int) = app.plumen.domain.TripFile.Plan(List(n) { trip(it.toLong()) }, 26, 5, ts(2026, 3, 2), ts(2026, 7, 14))
        val col = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)
        shot("${l}_card", m) { androidx.compose.foundation.layout.Column(Modifier.padding(12.dp), verticalArrangement = col) {
            TripSourcesCard(emptyList(), {}, {}, {})
            TripSourcesCard(listOf(AddedFile(ts(2026, 12, 24), 60), AddedFile(ts(2026, 11, 2), 1)), {}, {}, {})
            Card { androidx.compose.foundation.layout.Column { RemoveFile(AddedFile(0, 60), {}, {}) } }
        } }
        shot("${l}_read", m) { androidx.compose.foundation.layout.Column(Modifier.padding(12.dp), verticalArrangement = col) {
            listOf(FileUi.Server, FileUi.Ready(rows, plan(60), 1, "v"), FileUi.Ready(rows, plan(0), 1, "v")).forEach { s -> Card { androidx.compose.foundation.layout.Column { TripFileContent(s, app.plumen.domain.Powertrain.ELECTRIC, {}, {}, {}) } } }
        } }
        shot("${l}_bad", m) { androidx.compose.foundation.layout.Column(Modifier.padding(12.dp), verticalArrangement = col) {
            listOf(R.string.file_bad, R.string.file_other_car).forEach { s -> Card { androidx.compose.foundation.layout.Column { TripFileContent(FileUi.Bad(s), null, {}, {}, {}) } } }
            Card { androidx.compose.foundation.layout.Column { WithoutUse(30); WithoutUse(1) } }
            Card { TripLine(app.plumen.domain.TripGroup(listOf(trip(1))), emptyList(), emptyList()) }
        } }
    }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en-w390dp-h844dp-xhdpi") fun all() {
        words("en", ThemeMode.DARK)
        org.robolectric.RuntimeEnvironment.setQualifiers("de-w390dp-h844dp-xhdpi"); words("de", ThemeMode.LIGHT)
        org.robolectric.RuntimeEnvironment.setQualifiers("fr-w360dp-h780dp-xhdpi"); words("fr", ThemeMode.DARK); done("all")
    }
    private fun done(n: String) { File("build/reports/shots").mkdirs(); File("build/reports/shots/$n.txt").writeText(all.joinToString("\n")); fail("pictures ready") }
    private companion object { const val TX = 314f; const val TY = 357f }
}
