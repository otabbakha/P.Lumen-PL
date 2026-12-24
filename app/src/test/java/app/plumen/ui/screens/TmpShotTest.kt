package app.plumen.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.plumen.data.ThemeMode
import app.plumen.domain.BatteryHealth
import app.plumen.ui.P
import app.plumen.ui.PLumenTheme
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TmpShotTest {
    private fun shot(name: String, mode: ThemeMode, sheet: Boolean, beta: Boolean = false, prog: Float? = null) {
        val c = Robolectric.buildActivity(ComponentActivity::class.java)
        c.setup()
        val a = c.get()
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(a).components { add(coil.intercept.Interceptor { ch ->
            val bm = Bitmap.createBitmap(500, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6688AA.toInt()) }
            coil.request.SuccessResult(android.graphics.drawable.BitmapDrawable(a.resources, bm), ch.request, coil.decode.DataSource.NETWORK)
        }) }.build())
        val body = if (beta) "Beta 0.3.8-beta.2. Test version, built automatically from the latest changes.\n\nChanges since 0.3.7:\n\n- Charging stations: a broken-off run goes on where it stopped (#89)\n" else File("src/test/resources/notes.md").readText()
        val r = app.plumen.update.AppRelease(if (beta) "0.3.8-beta.2" else "0.3.7", "", body, beta, 1, 21_800_000, 1798118400)
        a.setContent { PLumenTheme(mode) {
            if (sheet) Column(Modifier.fillMaxSize().background(P.c.card).padding(top = 30.dp)) { UpdateNotes(r, app.plumen.update.ReleaseNotes.parse(r.notes), prog, {}, {}) }
            else Column(Modifier.fillMaxSize().background(P.c.background).padding(16.dp)) { UpdateCard(r, prog) {}; Spacer(Modifier.height(16.dp)) }
        } }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        File("build/reports/shots").mkdirs(); File("build/reports/shots/$name.png").writeBytes(o.toByteArray())
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    private val all = mutableListOf<String>()

    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en-w390dp-h800dp-xhdpi") fun en() { shot("en_card", ThemeMode.DARK, false); shot("en_sheet", ThemeMode.DARK, true); done("en") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en-w390dp-h3600dp-mdpi") fun long() { shot("long", ThemeMode.DARK, true); done("long") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "de-w360dp-h740dp-xhdpi") fun de() { shot("de_card", ThemeMode.LIGHT, false, true); shot("de_sheet", ThemeMode.LIGHT, true, false, 0.4f); done("de") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "fr-w360dp-h740dp-xhdpi") fun fr() { shot("fr_card", ThemeMode.DARK, false); shot("fr_sheet", ThemeMode.LIGHT, true, true); done("fr") }
    private fun done(n: String) { File("build/reports/shots/$n.txt").writeText(all.joinToString("\n")); fail("pictures ready") }
}
