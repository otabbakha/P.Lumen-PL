package app.plumen.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.flowWithLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class ShowMessagesTest {
    /** A message stays on the screen after it was taken out, until the next one comes. */
    @Test fun aMessageStaysAfterItWasTaken() = runBlocking {
        val messages = MutableStateFlow<UiMessage?>(null)
        val shown = mutableListOf<Int>(); val ended = mutableListOf<Int>()
        val job = launch {
            showMessages(messages, { messages.value = null }) { m ->
                shown += m.res
                try { awaitCancellation() } finally { ended += m.res }
            }
        }
        suspend fun settle() = repeat(10) { yield() }
        settle()
        messages.value = UiMessage(1); settle()
        assertEquals(listOf(1), shown); assertEquals(emptyList<Int>(), ended)
        assertNull(messages.value)
        messages.value = UiMessage(2); settle()
        assertEquals(listOf(1, 2), shown); assertEquals(listOf(1), ended)
        job.cancel()
    }

    /** Held here, because the registry itself only refers to it weakly: as a local value it could be garbage collected in the middle of the test. */
    private val owner = object : LifecycleOwner { override val lifecycle = LifecycleRegistry.createUnsafe(this) }

    /** With another app in front a message waits, and one on the screen is not taken away. */
    @Test fun aMessageWaitsUntilTheAppIsVisible() = runBlocking {
        val state = owner.lifecycle
        state.currentState = Lifecycle.State.CREATED
        val messages = MutableStateFlow<UiMessage?>(null)
        val shown = mutableListOf<Int>()
        val job = launch { showMessages(messages.flowWithLifecycle(state), { messages.value = null }) { shown += it.res; awaitCancellation() } }
        suspend fun settle() = repeat(20) { yield(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        messages.value = UiMessage(1); settle()
        assertEquals(emptyList<Int>(), shown)
        state.currentState = Lifecycle.State.RESUMED; settle()
        assertEquals(listOf(1), shown)
        state.currentState = Lifecycle.State.CREATED; settle()
        messages.value = UiMessage(2); settle()
        assertEquals(listOf(1), shown)
        state.currentState = Lifecycle.State.RESUMED; settle()
        assertEquals(listOf(1, 2), shown)
        job.cancel()
    }
}
