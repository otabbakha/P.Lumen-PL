package app.plumen.ui

import app.plumen.ui.screens.PanelStep
import org.junit.Assert.assertEquals
import org.junit.Test

class RoutePanelTest {
    @Test fun aSwipeDecidesOtherwiseTheNearerOne() {
        assertEquals(listOf(false, false, true, true), listOf(0f, 0.4f, 0.6f, 1f).map { PanelStep.small(it, 0f) })
        // Down makes it small, up brings the plan back, wherever the finger was.
        assertEquals(true, PanelStep.small(0.1f, 2000f))
        assertEquals(false, PanelStep.small(0.9f, -2000f))
        // Slow is no swipe.
        assertEquals(false, PanelStep.small(0.1f, 300f))
    }
}
