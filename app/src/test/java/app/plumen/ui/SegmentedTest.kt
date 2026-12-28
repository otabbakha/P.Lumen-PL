package app.plumen.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import app.plumen.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/** A tap on a connected choice counts even when the finger rolls a little; the page behind does not take it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class SegmentedTest {
    private var picked by mutableStateOf("Year")
    private var picks = 0
    private val pages = PagerState { 2 }
    private lateinit var activity: ComponentActivity
    private val screen = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)

    /** Three options over 400 dp on the first of two pages; "All" begins at about 265. */
    private fun show() {
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        ShadowChoreographer.setPaused(true) // otherwise every frame moves the clock on by itself
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            PLumenTheme(ThemeMode.DARK) {
                HorizontalPager(pages, Modifier.fillMaxSize()) { page ->
                    if (page == 0) Column(Modifier.fillMaxSize()) {
                        Segmented(listOf("Month", "Year", "All").map { it to it }, picked) { picked = it; picks++ }
                    }
                }
            }
        }
        run(500)
    }

    private fun run(ms: Int) = repeat(ms / 16 + 1) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); Snapshot.sendApplyNotifications()
        activity.window.decorView.draw(Canvas(screen))
    }

    private fun touch(from: Float, to: Float) {
        val v = activity.window.decorView
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float) = v.dispatchTouchEvent(MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, 24f, 0))
        send(MotionEvent.ACTION_DOWN, from)
        for (i in 1..6) { run(1); send(MotionEvent.ACTION_MOVE, from + (to - from) * i / 6) }
        send(MotionEvent.ACTION_UP, to)
        run(1000)
    }

    @Test fun aStillFingerPicksOnce() {
        show(); touch(330f, 330f)
        assertEquals("All 1", "$picked $picks")
    }

    @Test fun aFingerThatRollsStillPicks() {
        show(); touch(320f, 355f)
        assertEquals("All 1", "$picked $picks"); assertEquals(0, pages.currentPage)
        touch(80f, 45f)
        assertEquals("Month 2", "$picked $picks"); assertEquals(0, pages.currentPage)
    }

    @Test fun aSwipeOverSeveralOptionsPicksNone() {
        show(); touch(350f, 50f)
        assertEquals("Year 0", "$picked $picks"); assertEquals(0, pages.currentPage)
    }

    @Test fun theOptionBelowTheFinger() {
        val fit = listOf(2f, 1f, 1f)
        assertEquals(listOf(0, 0, 1, 2), listOf(0f, 0.49f, 0.51f, 0.99f).map { optionAt(fit, it) })
        assertNull(optionAt(fit, -0.01f)); assertNull(optionAt(fit, 1f))
    }
}
