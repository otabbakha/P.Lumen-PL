package app.plumen.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.plumen.data.ThemeMode
import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.domain.ChargeSections
import app.plumen.domain.Stats
import app.plumen.ui.screens.ChargeBar
import app.plumen.ui.screens.TripLine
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

/** The stop at a fast charger in the trip list, and the line of a fast charge that can be touched. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class TripAndChargeViewsTest {
    private lateinit var activity: ComponentActivity
    private val screen = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
    private var height = 0

    private fun show(content: @Composable () -> Unit) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { PLumenTheme(ThemeMode.DARK) { content() } }
        run(300)
    }

    /** Lets time pass; drawing makes Compose lay out again. */
    private fun run(ms: Int) = repeat(ms / 16 + 1) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); Snapshot.sendApplyNotifications()
        activity.window.decorView.draw(Canvas(screen))
    }

    @Test fun aFastStopInTheListAlsoWithALargeFont() {
        val trips = listOf(0 to 100, 146 to 200).map { (a, b) -> Trip(vehicleId = "V", startTs = a * 60L, endTs = b * 60L, distanceKm = 90.0) }
        val g = Stats.merge(trips, 45, listOf(Charge(vehicleId = "V", startTs = 102 * 60L, endTs = 143 * 60L, dc = true))).single()
        for (scale in listOf(1f, 1.5f)) {
            RuntimeEnvironment.setFontScale(scale); height = 0
            show { Column { Box(Modifier.onSizeChanged { height = it.height }) { TripLine(g, emptyList(), emptyList()) } } }
            assertTrue("$scale: $height", height > 80)
        }
    }

    /** Three tiles beside each other with a large font: every text is drawn whole, and all of them share one height. */
    @Test fun aTileShowsItsWholeTextWithALargeFont() {
        val heights = mutableMapOf<String, Int>()
        RuntimeEnvironment.setFontScale(1.5f)
        show { Row(Modifier.width(320.dp).height(IntrinsicSize.Min)) {
            for ((l, v) in listOf("Distância" to "1 402 km", "incl. carregamento" to "12 h 01", "À chegada" to "16 %"))
                StatTile(l, v, modifier = Modifier.weight(1f).fillMaxHeight().onSizeChanged { heights[l] = it.height })
        } }
        val lines = nodes().flatMap { n -> mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) } }
        assertEquals(9, lines.size)
        lines.forEach { assertFalse(it.layoutInput.text.text, it.isLineEllipsized(0)) }
        assertEquals(heights.toString(), 1, heights.values.toSet().size)
    }

    private fun nodes(): List<SemanticsNode> {
        fun all(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } } ?: emptyList())
        return all(activity.window.decorView).filterIsInstance<RootForTest>().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
    }

    private fun picked(): List<Int> {
        val pieces = nodes().filter { it.config.getOrNull(SemanticsProperties.Selected) != null }
        assertEquals(6, pieces.size)
        return pieces.indices.filter { pieces[it].config[SemanticsProperties.Selected] }
    }

    private fun touch(vararg at: Pair<Float, Float>) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, p: Pair<Float, Float>) { MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, p.first, p.second, 0).let { activity.window.decorView.dispatchTouchEvent(it); it.recycle() }; run(16) }
        send(MotionEvent.ACTION_DOWN, at.first())
        at.toList().zipWithNext().forEach { (a, b) -> for (i in 1..8) send(MotionEvent.ACTION_MOVE, a.first + (b.first - a.first) * i / 8 to a.second + (b.second - a.second) * i / 8) }
        send(MotionEvent.ACTION_UP, at.last()); run(400)
    }

    @Test fun theLineOfAFastChargeCanBeTouched() {
        val course = ChargeSections.course(listOf(0 to 10, 4 to 22, 8 to 34, 13 to 46, 18 to 58, 24 to 70, 33 to 80).map { it.first * 60L to it.second.toDouble() }, emptyMap(), 0, 33 * 60L, 31.0, true)
        var scrolled = 0
        show { val s = rememberScrollState(); scrolled = s.value; Column(Modifier.fillMaxSize().verticalScroll(s)) { ChargeBar(course, false, null); Box(Modifier.height(1500.dp)) } }
        assertEquals(emptyList<Int>(), picked())
        // Anywhere in the field, not only on the line; the same piece again: back to the highest power.
        touch(40f to 100f); assertEquals(listOf(0), picked())
        touch(40f to 60f); assertEquals(emptyList<Int>(), picked())
        // Sideways it follows the finger, and stays.
        touch(40f to 100f, 320f to 100f); assertEquals(listOf(5), picked())
        // Up and down the page scrolls.
        assertEquals(0, scrolled); touch(100f to 120f, 100f to 30f)
        assertTrue(scrolled > 20); assertEquals(listOf(5), picked())
    }
}
