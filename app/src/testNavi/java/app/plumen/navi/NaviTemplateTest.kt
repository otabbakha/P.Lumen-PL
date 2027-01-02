package app.plumen.navi

import android.app.Application
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.testing.TestCarContext
import app.plumen.route.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What Android Auto refuses only shows in the car, as a crash. The library checks the same rules here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NaviTemplateTest {
    private val ctx = TestCarContext.createCarContext(RuntimeEnvironment.getApplication())
    private fun level(n: Int) {
        val info = androidx.car.app.HandshakeInfo("host", n)
        androidx.car.app.CarContext::class.java.declaredMethods.first { it.name == "updateHandshakeInfo" }.apply { isAccessible = true }.invoke(ctx, info)
    }
    init { level(7) }

    private val none = object : Taps { override fun allow() {}; override fun where() {}; override fun overview() {}; override fun end() {}; override fun nearer(by: Double) {}; override fun center() {} }
    private val lanes = listOf(Lane(listOf(Turn.STRAIGHT, Turn.LEFT), false), Lane(listOf(Turn.STRAIGHT), false), Lane(listOf(Turn.STRAIGHT, Turn.SLIGHT_RIGHT), true), Lane(listOf(Turn.SLIGHT_RIGHT), true))
    private val steps = Turn.entries.mapIndexed { i, t -> Step(1.0 + i, t, "Street $i", "B $i", if (i % 2 == 0) "North" else null, if (t == Turn.ROUNDABOUT) 2 else null, if (i % 3 == 0) lanes else emptyList()) }
    private val points = List(301) { RoutePoint(it * 0.001, 0.0, it * 0.1) }
    private val stop = NaviStop("Park", 0.1, 0.0, 80.0, 20, 10.0)
    private val route = NaviRoute(points, DoubleArray(301) { it * 0.1 }, steps, listOf(stop), "End", 0.3, 0.0)
    private fun at(km: Double) = NaviState(Goal("End", 0.3, 0.0, listOf(stop)), route, Spot(0.0, 0.0, 0.0, km, false), progress = route.progress(km), arrival = 34.4)
    private fun page(s: NaviState, allowed: Boolean = true) = naviTemplate(ctx, s, allowed, none) as NavigationTemplate

    @Test fun everyTurnIsAllowed() {
        for (n in listOf(1, 7)) {
            level(n)
            steps.forEach { st ->
                val s = at(st.km - 0.13)
                val info = page(s).navigationInfo as RoutingInfo
                assertEquals(150.0, info.currentDistance!!.displayDistance, 0.1)
                assertNotNull(Signs.trip(ctx, s))
            }
        }
    }

    @Test fun everyStateIsAllowed() {
        assertNull(page(NaviState()).navigationInfo)
        assertEquals("Allow", page(NaviState(), allowed = false).actionStrip!!.actions.single().title.toString())
        val goal = Goal("End", 0.3, 0.0)
        assertTrue((page(NaviState(goal, asking = true)).navigationInfo as RoutingInfo).isLoading)
        assertTrue(page(NaviState(goal, failed = true)).navigationInfo is MessageInfo)
        assertTrue(page(at(5.0).copy(arrived = true)).navigationInfo is MessageInfo)
        assertTrue(page(at(5.0).let { it.copy(spot = it.spot!!.copy(lost = true)) }).navigationInfo is MessageInfo)
    }

    @Test fun lanesOnlyWhenTheyAreCertain() {
        fun info(l: List<Lane>) = Signs.step(ctx, steps[0].copy(lanes = l), route, null, true)
        assertEquals(4, info(lanes).lanes.size); assertNotNull(info(lanes).lanesImage)
        assertEquals(0, info(lanes + Lane(emptyList(), true)).lanes.size)
        assertEquals(0, info(lanes.filter { it.good }).lanes.size)
    }

    /** To look at, in app/build/navi. */
    @Test fun drawTheSigns() {
        val dir = java.io.File("build/navi").apply { mkdirs() }
        val all = Turn.entries.map { Signs.sign(it, 2) }
        val b = android.graphics.Bitmap.createBitmap(160 * 8, 480, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b); c.drawColor(0xFF1E2126.toInt())
        all.forEachIndexed { i, x -> c.drawBitmap(x, 8f + i % 8 * 160, 8f + i / 8 * 160, null) }
        c.drawBitmap(Signs.lanes(lanes + Lane(listOf(Turn.STRAIGHT, Turn.RIGHT), true) + Lane(listOf(Turn.RIGHT), false), Turn.STRAIGHT), 8f, 326f, null)
        java.io.File(dir, "signs.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
