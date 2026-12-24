package app.plumen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AgoTest {
    @Test fun theFirstMinuteIsNow() {
        val now = 1_800_000_000_000L
        assertEquals("just now", Fmt.ago(1_800_000_000L - 59, "just now", now))
        assertNotEquals("just now", Fmt.ago(1_800_000_000L - 60, "just now", now))
        assertEquals("–", Fmt.ago(null, "just now", now))
    }
}
