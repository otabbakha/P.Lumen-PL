package app.plumen.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.data.ThemeMode
import app.plumen.ui.*
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TmpShotTest {
    private val all = mutableListOf<String>()
    private fun shot(name: String, scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        a.setContent { PLumenTheme(ThemeMode.DARK) { Column(Modifier.fillMaxSize().background(P.c.background).padding(8.dp)) {
            Card {
                ListRow(Ic.clock, stringResource(R.string.row_climate_schedule), value = stringResource(R.string.n_active, 2)) {}
                ListRow(Ic.bolt, stringResource(R.string.evcc_import)) {}
                ListRow(Ic.trips, stringResource(R.string.import_history)) {}
                ListRow(Ic.archive, stringResource(R.string.backup_restore)) {}
                ListRow(Ic.link, stringResource(R.string.set_connection)) {}
                ListRow(Ic.bolt, stringResource(R.string.match_title)) {}
                ListRow(Ic.battery, stringResource(R.string.battery_size), value = "50 kWh") {}
                ListRow(Ic.alert, stringResource(R.string.row_alerts), value = stringResource(R.string.none)) {}
                ListRow(Ic.bolt, stringResource(R.string.map_nearby), value = "1,2 km") {}
                ListRow(Ic.euro, stringResource(R.string.low_from_title), value = "22:00") {}
                ListRow(Ic.euro, stringResource(R.string.low_to_title), value = "06:00") {}
                ListRow(Ic.bug, stringResource(R.string.log_title), sub = stringResource(R.string.last_crash_sub)) {}
            }
            Spacer(Modifier.height(12.dp))
            Txt(stringResource(R.string.toast_backup_done, "1"), size = 13)
            Txt(stringResource(R.string.dup_done, "1", "2", "3", "4"), size = 13)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) { listOf(R.string.tab_vehicle, R.string.tab_map, R.string.tab_stats, R.string.tab_trips, R.string.tab_settings).forEachIndexed { i, t ->
                Column(Modifier.weight(1f)) { FitTxt(stringResource(t), size = 11, weight = if (i > 1) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal) }
            } }
        } } }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    private fun run(n: String) { shot("${n}_n", 1f); shot("${n}_g", 1.3f); File("build/reports/shots").mkdirs(); File("build/reports/shots/$n.txt").writeText(all.joinToString("\n") + "\n"); fail("pictures ready") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "de-w360dp-h800dp-xhdpi") fun de() = run("de")
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "fr-w360dp-h800dp-xhdpi") fun fr() = run("fr")
}
