package app.plumen.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import app.plumen.data.ThemeMode
import app.plumen.db.Trip
import app.plumen.db.Charge
import app.plumen.R
import app.plumen.domain.ChargeSections
import app.plumen.domain.Stats
import app.plumen.ui.*
import app.plumen.route.Candidate
import app.plumen.route.Road
import app.plumen.route.RoutePoint
import app.plumen.route.PlanInput
import app.plumen.route.RoutePlanner
import app.plumen.car.Charger
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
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
import java.time.Duration
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TmpShotTest {
    private val all = mutableListOf<String>()
    private fun roots(v: android.view.View): List<android.view.View> = listOf(v) + ((v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { roots(g.getChildAt(it)) } } ?: emptyList())
    private fun idle(ms: Long) { var t = 0L; while (t < ms) { try { Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) } catch (e: Throwable) { println("IDLE " + e) }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); Thread.sleep(8); t += 50 } }
    private var clicks = 0
    @Suppress("UNCHECKED_CAST") private fun windows(): List<android.view.View> { val c = Class.forName("android.view.WindowManagerGlobal"); val g = c.getMethod("getInstance").invoke(null); return (c.getDeclaredField("mViews").apply { isAccessible = true }.get(g) as List<android.view.View>).filter { it.isAttachedToWindow } }
    private fun nodes(vs: List<android.view.View>) = vs.flatMap { roots(it) }.filterIsInstance<RootForTest>().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
    private fun page(lang: String, scale: Float, name: String, picture: Boolean, click: Int = -1, mode: ThemeMode = ThemeMode.DARK, bg: androidx.compose.ui.graphics.Color? = null, content: @Composable () -> Unit) {
        File("build/reports/shots").mkdirs(); File("build/reports/shots/all.txt").writeText((all + "INFO|started $lang $scale $name").joinToString("\n"))
        try {
            val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            a.setContent { PLumenTheme(mode) { Box(Modifier.fillMaxSize().background(bg ?: P.c.background)) { content() } } }
            val v = a.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            repeat(4) { idle(500); v.draw(Canvas(b)) }
            val old = windows().filter { it !== v }.toSet()
            val can = nodes(listOf(v)).filter { it.config.getOrNull(SemanticsActions.OnClick)?.action != null }; clicks = can.size
            if (click >= 0) { can.getOrNull(click)?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke(); repeat(3) { idle(400); v.draw(Canvas(b)); windows().filter { it !in old && it !== v && it.width > 0 }.forEach { w -> w.draw(Canvas(Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888))) } } }
            run {
                nodes(listOf(v) + windows().filter { it !in old && it !== v }).forEach { n: SemanticsNode ->
                    val out = mutableListOf<TextLayoutResult>()
                    n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
                    out.forEach { l ->
                        val cut = (0 until l.lineCount).any { l.isLineEllipsized(it) || l.layoutInput.text.text.trimEnd() == l.layoutInput.text.text && l.getLineRight(it) - l.getLineLeft(it) > l.size.width + 2 } || l.multiParagraph.didExceedMaxLines
                        val txt = l.layoutInput.text.text
                        val broken = (0 until l.lineCount - 1).any { val e = l.getLineEnd(it); e in 1 until txt.length && txt[e - 1].isLetter() && txt[e].isLetter() }
                        if (broken) all += "BRK|$lang|$scale|$name|${txt.take(60).replace("\n", " / ")}|w ${l.size.width / 2}"
                        if (cut) all += "CUT|$lang|$scale|$name|${l.layoutInput.text.text.take(90).replace("\n", " / ")}|lines ${l.lineCount}|w ${l.size.width / 2}"
                    }
                }
            }
            if (picture) {
                val o = java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
                Base64.getEncoder().encodeToString(o.toByteArray()).chunked(4000).forEachIndexed { i, s -> all += "SHOT|${lang}_${name}|$i|$s" }
            }
            a.setContent {}; idle(100)
        } catch (e: Throwable) { all += "ERR|$lang|$name|" + e.stackTraceToString().take(500).replace("\n", " ~ ") }
    }
    @Test @Config(application = app.plumen.PLumenApp::class, sdk = [34], qualifiers = "en-w360dp-h1100dp-xhdpi") fun all() {
        val app = RuntimeEnvironment.getApplication() as app.plumen.PLumenApp
        runBlocking { app.repository.load(); app.repository.enterDemo() }
        app.repository.settings.update { it.copy(setupDone = true, unitsChosen = true, termsAccepted = 11) }
        val vm = MainViewModel(app); idle(1000)
        val f = emptyFlow<Int>()
        fun ch(n: String, op: String, at: Double) = Candidate(Charger(n, 0.0, 0.0, 0.0, null, 300.0, true, false, op, preferred = op == "Ionity"), at, 1.0)
        val road = Road(listOf(RoutePoint(0.0, 0.0, 0.0), RoutePoint(0.0, 1.0, 400.0)), 400.0, 240.0)
        val inp = PlanInput(80.0, 15, 80, 50.0, 20.0, 0.5, setOf("Ionity"), only = true, homePrice = 0.3)
        val base = Planned(RoutePlanner.direct(road, inp), emptyList(), inp, Found("Example City", "", 0.0, 1.0), Stations.LOADING)
        val pre = base.copy(input = inp.copy(only = false))
        val abroad = pre.withStations(listOf(ch("Ionity A", "Ionity", 90.0), ch("Other", "Other", 150.0), ch("Other 2", "Other", 280.0), ch("Other 3", "Other", 230.0)))
        val more = pre.withStations(listOf(ch("Ionity A", "Ionity", 70.0), ch("Ionity Rosenau", "Ionity", 215.0), ch("Other 2", "Other", 300.0)))
        fun tr(a: Long, b: Long, km: Double, k: Double, x: String, y: String) = Trip(vehicleId = "V", startTs = 1_800_000_000L / 86400 * 86400 + a * 60, endTs = 1_800_000_000L / 86400 * 86400 + b * 60, distanceKm = km, kwh = k, startAddress = x, endAddress = y)
        val d0 = 1_800_000_000L / 86400 * 86400
        fun group(n: List<String>, small: Boolean = false) = Stats.merge(listOfNotNull(tr(600, 645, 92.3, 14.1, n[0], n[1]), tr(700, 760, 95.3, 15.3, n[1], n[2]), if (small) tr(770, 780, 5.0, 1.0, n[2], n[3]) else null), 45, listOf(Charge(vehicleId = "V", startTs = d0 + 648 * 60L, endTs = d0 + 694 * 60L, dc = true))).single()
        val long = group(listOf("Home", "Langenfeldbronn Industriestrasse", "Service area North", "Old town"), true)
        val one = Stats.merge(listOf(tr(500, 540, 38.4, 6.2, "Home", "Langenfeldbronn")), 45, emptyList()).single()
        fun at(m: Int) = 1_800_000_000L + m * 60
        val dc = ChargeSections.course(listOf(0 to 12, 4 to 22, 8 to 34, 13 to 47, 18 to 58, 24 to 69, 33 to 80).map { at(it.first) to it.second.toDouble() }, emptyMap(), at(0), at(33), 31.8, true)
        for ((lang, scale, w) in listOf(Triple("de", 1.5f, 360), Triple("en", 1.5f, 360), Triple("fr", 1.5f, 360), Triple("pt", 1.5f, 360), Triple("de", 2f, 320), Triple("de", 1.2f, 360), Triple("de", 1f, 360))) {
            RuntimeEnvironment.setQualifiers("$lang-w${w}dp-h800dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale(lang)); RuntimeEnvironment.setFontScale(scale)
            page(lang, scale, "large" + (scale * 10).toInt(), true) { androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) {
                Card(padding = 14.dp) { TripLine(long, emptyList(), emptyList()) }; Spacer(Modifier.height(24.dp)); Card(padding = 14.dp) { TripLine(one, emptyList(), emptyList()) }
            } }
        }
        java.util.Locale.setDefault(java.util.Locale("en")); RuntimeEnvironment.setFontScale(1f)
        val col: @Composable (@Composable () -> Unit) -> Unit = { c -> androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) { c() } }
        RuntimeEnvironment.setQualifiers("en-w360dp-h330dp-xxhdpi")
        page("en", 1f, "rel_wheel", true) { col { MergeWheel(45) {} } }
        page("en", 1f, "rel_trip", true) { col { Card(padding = 14.dp) { TripLine(group(listOf("Home", "Service area North", "Old town", "")), emptyList(), emptyList()) } } }
        page("en", 1f, "rel_curve", true, 2) { col { Card(padding = 14.dp) { ChargeBar(dc, false, null) } } }
        RuntimeEnvironment.setQualifiers("en-w360dp-h800dp-xxhdpi")
        page("en", 1f, "rel_first", true) { col { NetworkChoice(false, setOf("Ionity", "EnBW"), {}) {}; Spacer(Modifier.height(20.dp)); ResultPanel(more, true, false, "Google Maps", Modifier, {}, {}) {} } }
        page("en", 1f, "rel_only", true) { col { NetworkChoice(true, setOf("Ionity"), {}) {} } }
        File("build/reports/shots").mkdirs(); File("build/reports/shots/all.txt").writeText(all.joinToString("\n")); fail("pictures ready")
    }
}
