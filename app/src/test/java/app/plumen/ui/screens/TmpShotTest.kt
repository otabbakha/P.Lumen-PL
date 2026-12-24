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
    private fun shot(name: String, mode: ThemeMode, years: Int?, r: Boolean, ms: Long = -1) {
        val c = Robolectric.buildActivity(ComponentActivity::class.java)
        Settings.Global.putFloat(org.robolectric.RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, if (ms < 0) 0f else 1f)
        c.setup()
        val a = c.get()
        a.setContent { PLumenTheme(mode) { Column(Modifier.fillMaxSize().background(P.c.background).padding(16.dp)) {
            val h = BatteryHealth(94.0, System.currentTimeMillis() / 1000, r)
            val de = java.util.Locale.getDefault().language == "de"
            val logo = File("build/reports/logo.png").also { f -> f.parentFile.mkdirs(); Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF888888.toInt()) }.compress(Bitmap.CompressFormat.PNG, 100, f.outputStream()) }
            VehicleHeader(if (ms > 0) null else logo, "Peugeot", if (de) "Peugeot" else "Family car for the holidays", if (de) "Zündung an · vor 12 Minuten aktualisiert" else "Driving · updated 0 minutes ago", androidx.compose.ui.graphics.Color.Green, h, if (de) null else ({}), {})
            Spacer(Modifier.height(20.dp))
            HealthPopup(h, years, {}, {})
        } } }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).let { if (ms < 0) it.idle() else it.idleFor(java.time.Duration.ofMillis(ms)) }
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        File("build/reports/shots").mkdirs(); File("build/reports/shots/$name.png").writeBytes(o.toByteArray())
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    private val all = mutableListOf<String>()

    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "de-w360dp-h740dp-xhdpi") fun de() { shot("de_light", ThemeMode.LIGHT, 3, true); shot("de_ask", ThemeMode.DARK, null, true); done("de") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en-w360dp-h740dp-xhdpi") fun en() { shot("en_dark", ThemeMode.DARK, 3, false); shot("en_anim", ThemeMode.DARK, 3, false, 2300); shot("en_anim_light", ThemeMode.LIGHT, 3, false, 600); done("en") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "fr-w360dp-h740dp-xhdpi") fun fr() { shot("fr_dark", ThemeMode.DARK, 8, true); done("fr") }
    private fun done(n: String) { File("build/reports/shots/$n.txt").writeText(all.joinToString("\n")); fail("pictures ready") }
}
