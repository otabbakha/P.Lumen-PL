package app.plumen.ui

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
}
