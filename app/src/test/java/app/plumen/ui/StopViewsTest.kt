package app.plumen.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.plumen.car.Charger
import app.plumen.data.ThemeMode
import app.plumen.domain.StopsDone
import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RoutePoint
import app.plumen.route.Stop
import app.plumen.route.TripPlan
import app.plumen.ui.screens.History
import app.plumen.ui.screens.HistoryButton
import app.plumen.ui.screens.NavStops
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.Stations
import app.plumen.ui.screens.StopList
import app.plumen.ui.screens.arrivals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The charging stops in the route sheet and in the sheet for navigation apps, with where the car is and what comes next. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "fr-w400dp-h1600dp-mdpi")
class StopViewsTest {
    private lateinit var activity: ComponentActivity
    private val screen = Bitmap.createBitmap(400, 1600, Bitmap.Config.ARGB_8888)

    private fun stop(name: String, km: Double, kw: Double?) =
        Stop(Candidate(Charger(name, 0.0, km / 111, 0.0, 8, kw, true, false, name, preferred = true), km, 0.4), 20.0, 80.0, 25, 25.0, 12.0, emptyList())
    private val stops = listOf(stop("Ladepark Nord", 142.0, 300.0), stop("Rasthof Eichental, Ladepark am Waldrand", 238.0, null), stop("Autohof Lindenau", 356.0, 150.0))
    private val road = Road(listOf(RoutePoint(0.0, 0.0, 0.0), RoutePoint(0.0, 4.5, 500.0)), 500.0, 300.0)
    private val pl = Planned(
        TripPlan(road, stops, 500.0, 300.0, 375.0, 20.0, true), emptyList(),
        PlanInput(startSoc = 80.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5), Found("Musterstadt", "", 0.0, 4.5), Stations.LOADED, at = 10_000,
    )

    private fun show(content: @Composable () -> Unit) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { PLumenTheme(ThemeMode.DARK) { Column(Modifier.width(360.dp)) { content() } } }
        repeat(30) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); Snapshot.sendApplyNotifications()
            activity.window.decorView.draw(Canvas(screen))
        }
    }

    private fun roots(v: View): List<RootForTest> = listOfNotNull(v as? RootForTest) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { roots(g.getChildAt(it)) } } ?: emptyList())
    private fun nodes(): List<SemanticsNode> = roots(activity.window.decorView).flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
    private fun texts() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text.removePrefix(" · ") }
    private fun cut() = nodes().flatMap { n -> mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) } }
        .filter { l -> l.hasVisualOverflow || (0 until l.lineCount).any { l.isLineEllipsized(it) } }.map { it.layoutInput.text.text }

    private fun both(marks: StopsDone.Marks, done: StopsDone, check: (String) -> Unit) {
        for (scale in listOf(1f, 1.5f)) {
            RuntimeEnvironment.setFontScale(scale)
            show { NavStops("Waze", pl, marks, done, onClose = {}) {} }
            check("sheet $scale")
            show { StopList(pl, done, marks, pl.arrivals(StopsDone(pl.at), null), true, {}, false, {}) {} }
            check("list $scale")
        }
    }

    @Test fun whereTheCarIsAndWhatComesNextInBothLists() = both(StopsDone.Marks(0, 1), StopsDone(pl.at)) { where ->
        assertEquals(where, 1, texts().count { it == "Vous êtes ici" }); assertEquals(where, 1, texts().count { it == "Suivant" })
        assertEquals(where, emptyList<String>(), cut())
    }

    @Test fun atTheLastStopTheDestinationIsNext() = both(StopsDone.Marks(2, 3), StopsDone(pl.at, done = setOf(0, 1), seen = setOf(0, 1))) { where ->
        assertTrue(where, "Vous êtes ici" in texts()); assertFalse(where, "Ladepark Nord" in texts())
        assertEquals("$where: only the sheet lists the destination", where.startsWith("sheet"), "Suivant" in texts())
    }

    @Test fun theWayToAStopWithItsPowerWhenKnown() {
        show { NavStops("Waze", pl, StopsDone.Marks(null, 0), StopsDone(pl.at), onClose = {}) {} }
        assertTrue(texts().toString(), texts().containsAll(listOf("après 142 km · 300 kW", "après 96 km", "après 118 km · 150 kW")))
    }

    @Test fun everyOpenStopIsListedAndTheOthersInTheHistory() {
        val done = StopsDone(pl.at, done = setOf(0), seen = setOf(0)); val back = mutableListOf<Int>()
        show { StopList(pl, done, StopsDone.Marks(null, 1), pl.arrivals(done, null), true, {}, true, { back += it }) {} }
        assertTrue(texts().toString(), texts().containsAll(listOf("Ladepark Nord", "Rétablir", "Rasthof Eichental, Ladepark am Waldrand", "Autohof Lindenau")))
        val restore = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Rétablir, Ladepark Nord") }
        assertTrue("${restore.size}", restore.size.height >= 48)
        restore.config[SemanticsActions.OnClick].action!!()
        assertEquals(listOf(0), back)
        show { History(false, listOf(0 to "Ladepark Nord"), {}) }
        assertEquals(emptyList<String>(), texts())
    }

    @Test fun theHistoryButtonSaysWhetherItIsOpen() {
        for (open in listOf(false, true)) {
            var taps = 0
            show { HistoryButton(open) { taps++ } }
            val b = nodes().single { it.config.getOrNull(SemanticsActions.OnClick) != null }
            assertTrue("${b.size}", b.size.height >= 48)
            b.config[if (open) SemanticsActions.Collapse else SemanticsActions.Expand].action!!()
            assertEquals(1, taps)
        }
    }
}
