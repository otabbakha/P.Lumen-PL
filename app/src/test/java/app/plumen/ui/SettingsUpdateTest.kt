package app.plumen.ui

import app.plumen.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SettingsUpdateTest {
    /** Screens and background work change different settings at the same moment; none of the changes may get lost. */
    @Test fun changesAtTheSameTimeAreAllKept() {
        val settings = Settings(RuntimeEnvironment.getApplication())
        settings.update { it.copy(remindLowPct = 0, lockGraceMin = 0) }
        val a = thread { repeat(500) { settings.update { it.copy(remindLowPct = it.remindLowPct + 1) } } }
        val b = thread { repeat(500) { settings.update { it.copy(lockGraceMin = it.lockGraceMin + 1) } } }
        a.join(); b.join()
        assertEquals(500, settings.value.remindLowPct)
        assertEquals(500, settings.value.lockGraceMin)
    }
}
