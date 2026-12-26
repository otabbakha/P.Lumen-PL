package app.plumen.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import app.plumen.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/** The card can be put away with its × or a swipe to the right; a swipe to the left still turns the page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class DismissibleTest {
    private var gone = 0
    private var height = -1
    private val pages = PagerState { 2 }
    private lateinit var activity: ComponentActivity

    /** A card of 400 × 100 dp on the first of two pages, its × at 370, 24. */
    private fun show(enabled: Boolean = true) {
        android.provider.Settings.Global.putFloat(org.robolectric.RuntimeEnvironment.getApplication().contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        ShadowChoreographer.setPaused(true) // otherwise every frame moves the clock on by itself
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            PLumenTheme(ThemeMode.DARK) {
                HorizontalPager(pages, Modifier.fillMaxSize()) { page ->
                    if (page == 0) Column(Modifier.fillMaxSize()) {
                        Box(Modifier.onSizeChanged { height = it.height }) {
                            Dismissible("card", enabled, { gone++ }) { close ->
                                Box(Modifier.fillMaxWidth().height(100.dp)) { Box(Modifier.align(Alignment.TopEnd)) { CloseButton(close) } }
                            }
                        }
                    }
                }
            }
        }
        run(500)
    }

    private val screen = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)

    /** Lets time pass; drawing makes Compose lay out again. */
    private fun run(ms: Int) = repeat(ms / 16 + 1) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); Snapshot.sendApplyNotifications()
        activity.window.decorView.draw(Canvas(screen))
    }

    private fun swipe(fromX: Float, toX: Float, ms: Int, holdMs: Int = 0) {
        val v = activity.window.decorView
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float) = v.dispatchTouchEvent(MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, 50f, 0))
        val steps = ms / 16
        send(MotionEvent.ACTION_DOWN, fromX)
        for (i in 1..steps) { run(1); send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / steps) }
        repeat(holdMs / 16) { run(1); send(MotionEvent.ACTION_MOVE, toX) }
        send(MotionEvent.ACTION_UP, toX)
    }

    private fun tap(x: Float, y: Float) {
        val v = activity.window.decorView; val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x, y, 0))
    }

    @Test fun closesWithTheButton() {
        show()
        assertEquals(100, height)
        tap(390f, 10f)
        run(200)
        assertEquals("still fading", "100 0", "$height $gone")
        tap(390f, 10f)
        run(900)
        assertEquals(0, height); assertEquals(1, gone)
    }

    @Test fun swipedFarEnoughItGoes() {
        show()
        swipe(50f, 300f, 600, holdMs = 300)
        run(1000)
        assertEquals(1, gone); assertEquals(0, pages.currentPage)
    }

    @Test fun aShortSwipeSpringsBack() {
        show()
        swipe(50f, 130f, 600, holdMs = 300)
        run(1000)
        assertEquals(0, gone); assertEquals(100, height)
    }

    @Test fun toTheLeftThePageTurns() {
        show()
        swipe(350f, 50f, 300)
        run(1000)
        assertEquals(0, gone); assertEquals(1, pages.currentPage)
    }

    @Test fun whileACommandRunsNothingMoves() {
        show(enabled = false)
        swipe(50f, 350f, 300)
        run(1000)
        assertEquals(0, gone); assertEquals(100, height)
    }

    @Test fun whenLettingGoPutsItAway() {
        assertFalse(swipedAway(100f, 400f, 0f, 800f))
        assertTrue(swipedAway(160f, 400f, 0f, 800f))
        assertTrue(swipedAway(60f, 400f, 900f, 800f))
        assertFalse(swipedAway(300f, 400f, -900f, 800f))
        assertFalse(swipedAway(0f, 400f, 900f, 800f))
    }
}
