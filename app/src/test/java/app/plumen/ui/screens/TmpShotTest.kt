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
    private fun save(name: String, b: Bitmap) {
        val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        File("build/reports/shots").mkdirs()
        Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|$name|$i|$s" }
    }
    private fun pdf(name: String, span: app.plumen.export.ExportSpan, addr: Boolean, sparse: Boolean = false, only: Int = 9) {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val rnd = java.util.Random(7); val zone = app.plumen.domain.Stats.zone
        val towns = listOf("Lindenau", "Birkenhof", "Sankt Wendelin", "Eichental", "Rosenau am See"); val streets = listOf("Am Markt", "Lindenstraße", "Schulweg", "Bahnhofstraße", "Wiesenring")
        var odo = 58190.0; var soc = 98.0
        val trips = mutableListOf<app.plumen.db.Trip>()
        val months = if (span == app.plumen.export.ExportSpan.MONTH) listOf(12) else (3..12).toList()
        for (m in months) for (d in 1..(if (m == 12) 21 else 28)) repeat(rnd.nextInt(3)) { k ->
            val km = 3 + rnd.nextInt(300) / 10.0; val kwh = km * (0.15 + rnd.nextInt(10) / 100.0)
            val t0 = java.time.LocalDateTime.of(2026, m, d, 7 + 4 * k, rnd.nextInt(59)).atZone(zone).toEpochSecond()
            val s0 = soc; soc -= Math.ceil(kwh / 0.5); odo += km
            trips += app.plumen.db.Trip(vehicleId = "v", startTs = t0, endTs = t0 + 600 + rnd.nextInt(3600), distanceKm = km, startOdo = odo - km, endOdo = odo,
                kwh = if (sparse) null else kwh, fuelL = if (sparse) km * 0.06 else null, kwhEstimated = !sparse && rnd.nextInt(8) == 0, startSoc = s0.takeIf { !sparse }, endSoc = soc.takeIf { !sparse && rnd.nextInt(9) > 0 }, temp = (rnd.nextInt(12) - 3).toDouble().takeIf { !sparse },
                category = app.plumen.db.TripCategory.entries[if (rnd.nextInt(5) == 0) 2 else 0])
            if (soc < 40) soc = 90.0
        }
        val groups = trips.map { app.plumen.domain.TripGroup(listOf(it)) }
        val charges = if (sparse) emptyList() else listOf(app.plumen.db.Charge(vehicleId = "v", startTs = trips.first().startTs, kwh = 109.0, pricePerKwh = 0.3))
        val r = app.plumen.export.TripsReport(groups, charges, span, java.time.LocalDate.of(2026, 12, 24), null, 0.3, 1.7)
        val names: ((app.plumen.domain.TripGroup) -> Pair<String?, String?>)? = if (addr) { g -> val h = (g.startTs % 25).toInt(); "${streets[h % 5]}, ${towns[h / 5]}" to (if (h == 3) null else "${streets[h / 5]}, ${towns[h % 5]}") } else null
        val doc = app.plumen.export.TripsPdf(ctx, r, "Peugeot e-2008", 1798120000, names)
        val n = doc.layout()
        for (i in 0 until minOf(n, only)) { val b = Bitmap.createBitmap(842 * 2, 595 * 2, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(-1); c.scale(2f, 2f); doc.draw(c, i); save(name + i, b) }
    }
    private fun sheet(name: String, mode: ThemeMode, st: ExportState) {
        val c = Robolectric.buildActivity(ComponentActivity::class.java); c.setup(); val a = c.get()
        a.setContent { PLumenTheme(mode) { Column(Modifier.fillMaxSize().background(P.c.card).padding(12.dp)) {
            ExportOptions(null, {}, app.plumen.export.ExportSpan.MONTH, {}, true, {}, 28, st, {}, {})
        } } }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); save(name, b)
    }
    private val all = mutableListOf<String>()

    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "en-rGB-w360dp-h640dp-xhdpi") fun en() { pdf("en", app.plumen.export.ExportSpan.MONTH, true); sheet("s_en", ThemeMode.DARK, ExportState.Looking(18, 40)); done("en") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "de-w360dp-h640dp-xhdpi") fun de() { pdf("de", app.plumen.export.ExportSpan.MONTH, false); sheet("s_de", ThemeMode.LIGHT, ExportState.Done(60, 35, false, false)); done("de") }
    @Test @Config(application = android.app.Application::class, sdk = [34], qualifiers = "fr-w360dp-h700dp-xhdpi") fun fr() { pdf("fr", app.plumen.export.ExportSpan.YEAR, true, false, 1); pdf("ice", app.plumen.export.ExportSpan.MONTH, true, true, 1); sheet("s_fr", ThemeMode.DARK, ExportState.Looking(18, 40)); done("fr") }
    private fun done(n: String) { File("build/reports/shots/$n.txt").writeText(all.joinToString("\n")); fail("pictures ready") }
}
