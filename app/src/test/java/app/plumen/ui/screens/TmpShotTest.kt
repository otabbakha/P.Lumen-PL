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
        fun tr(a: Long, b: Long, km: Double, k: Double) = Trip(vehicleId = "V", startTs = a * 60, endTs = b * 60, distanceKm = km, kwh = k)
        val g = Stats.merge(listOf(tr(600, 645, 92.3, 14.1), tr(700, 760, 95.3, 15.3), tr(770, 780, 5.0, 1.0)), 45, listOf(Charge(vehicleId = "V", startTs = 648 * 60L, endTs = 694 * 60L, dc = true))).single()
        for ((lang, scale) in listOf("en" to 1f, "de" to 1f, "fr" to 1f, "pt" to 1f, "de" to 1.5f)) {
            RuntimeEnvironment.setQualifiers("$lang-w360dp-h1100dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale(lang)); RuntimeEnvironment.setFontScale(scale)
            page(lang, scale, "merge" + (scale * 10).toInt(), true) { androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) {
                MergeWheel(45) {}; Spacer(Modifier.height(24.dp)); MergeWheel(0) {}; Spacer(Modifier.height(24.dp))
                Card(padding = 14.dp) { TripLine(g, emptyList(), emptyList()) }
            } }
        }
        fun at(m: Int) = 1_800_000_000L + m * 60
        val dc = ChargeSections.course(listOf(0 to 12, 4 to 22, 8 to 34, 13 to 47, 18 to 58, 24 to 69, 33 to 80).map { at(it.first) to it.second.toDouble() }, emptyMap(), at(0), at(33), 31.8, true)
        for ((lang, scale, w) in listOf(Triple("en", 1f, 360), Triple("de", 1f, 360), Triple("fr", 1f, 360), Triple("pt", 1f, 360), Triple("de", 1.5f, 360), Triple("en", 1f, 320))) {
            RuntimeEnvironment.setQualifiers("$lang-w${w}dp-h420dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale(lang)); RuntimeEnvironment.setFontScale(scale)
            for ((n, c) in listOf("a" to -1, "b" to 2, "c" to 0, "d" to 5)) page(lang, scale, "touch" + (scale * 10).toInt() + "w" + w + n, true, c, if (n == "c") ThemeMode.LIGHT else ThemeMode.DARK) { Box(Modifier.padding(12.dp)) { ChargeBar(dc, false, null) } }
        }
        RuntimeEnvironment.setFontScale(1f); RuntimeEnvironment.setQualifiers("en-w360dp-h230dp-xxhdpi"); java.util.Locale.setDefault(java.util.Locale("en"))
        val W = 1000f; val H = 602.5f
        val pts = listOf(320 to 1205, 530 to 1193, 735 to 1212, 700 to 1310, 590 to 1460, 500 to 1500, 270 to 1445, 212 to 1385).map { (x, y) -> androidx.compose.ui.geometry.Offset((517 + (x - 20) / 6.26f - 20) / 883 * W, (606 + (y - 1045) / 6.1f - 403) / 532 * H) }
        val c = flapCentre(pts)
        val g2 = CarGeometry(1000, 602, 991f, -1f, 5f, c, 636f, 0.883f * H, (pts.maxOf { it.x } - pts.minOf { it.x }) / 2, (pts.maxOf { it.y } - pts.minOf { it.y }) / 2, orderedAround(pts))
        for (pins in listOf(true, false)) for ((n, col) in listOf("w" to androidx.compose.ui.graphics.Color.White, "k" to androidx.compose.ui.graphics.Color.Black)) {
            tmpPins = pins
            page("en", 1f, "cable" + (if (pins) "1" else "0") + n, true, -1, ThemeMode.LIGHT, col) { Box(Modifier.size(360.dp, (360 * 0.6025f).dp)) { ChargeCable(g2, true, true, Modifier.fillMaxSize()) } }
        }
        for (lang in listOf("en", "de")) for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) for (card in listOf(true, false)) {
            RuntimeEnvironment.setQualifiers("$lang-w390dp-h844dp-xhdpi"); java.util.Locale.setDefault(java.util.Locale(lang)); tmpCard = card
            page(lang, 1f, "price" + (if (card) "card" else "saved") + (if (mode == ThemeMode.LIGHT) "hell" else "dunkel"), true, -1, mode) {
                if (!card) androidx.compose.runtime.LaunchedEffect(Unit) { vm.say(R.string.tmp_saved, Fmt.price(0.39)) }
                PLumenRoot(vm)
            }
        }
        File("build/reports/shots").mkdirs(); File("build/reports/shots/all.txt").writeText(all.joinToString("\n")); fail("pictures ready")
    }
}
