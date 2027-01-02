package app.plumen.widget

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetsTest {
    private val asked = MutableStateFlow(3)

    @Test fun `an open widget shows the second of two readings shortly after each other`() = runBlocking {
        var level = 50
        val shown = mutableListOf<Int>()
        val open = launch { newest(asked, asked.value, { level }, { throw it }).take(2).toList(shown) }
        kotlinx.coroutines.yield()
        level = 51; asked.value++
        withTimeout(5_000) { while (shown.size < 1) kotlinx.coroutines.yield() }
        level = 52; asked.value++
        withTimeout(5_000) { open.join() }
        assertEquals(listOf(51, 52), shown)
    }

    @Test fun `a reading that came while the widget was still loading is not lost`() = runBlocking {
        val seen = asked.value
        asked.value++
        assertEquals(51, withTimeout(5_000) { newest(asked, seen, { 51 }, { throw it }).first() })
    }

    @Test fun `a reading that came while the one before was loading is shown in the end`() = runBlocking {
        var level = 51
        val loading = CompletableDeferred<Unit>(); val go = CompletableDeferred<Unit>()
        val shown = mutableListOf<Int>()
        val open = launch { newest(asked, 3, { level.also { loading.complete(Unit); go.await() } }, { throw it }).take(2).toList(shown) }
        kotlinx.coroutines.yield(); asked.value++
        loading.await(); level = 52; asked.value++; go.complete(Unit)
        withTimeout(5_000) { open.join() }
        assertEquals(listOf(51, 52), shown)
    }

    @Test fun `nothing new is not loaded again`() = runBlocking {
        assertNull(withTimeoutOrNull(100) { newest(asked, 3, { 1 }, { throw it }).first() })
    }

    @Test fun `a failed reading is reported and the next one still comes`() = runBlocking {
        var fail = true; val errors = mutableListOf<Throwable>()
        val got = launch { assertEquals(2, newest(asked, 3, { if (fail) error("no") else 2 }, { errors += it }).first()) }
        kotlinx.coroutines.yield(); asked.value++
        withTimeout(5_000) { while (errors.isEmpty()) kotlinx.coroutines.yield() }
        fail = false; asked.value++
        withTimeout(5_000) { got.join() }
        assertEquals(1, errors.size)
    }
}
