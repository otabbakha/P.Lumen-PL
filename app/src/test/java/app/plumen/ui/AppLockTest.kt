package app.plumen.ui

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppLockTest {
    private val done = mutableListOf<String>()
    private fun request(name: String) = AppLock.guard(0, 1) { done += name }
    private suspend fun steps() = repeat(5) { yield() }

    /** The lock lives as long as the app: an unlock in the test before must be older than a request in the next. */
    @Before fun later() = Thread.sleep(2)

    @Test fun aRequestFromBeforeTheScreenIsAskedOnce() = runBlocking {
        request("a")
        var asked = 0
        val first = launch { AppLock.serve { asked++; it.onOk() } }
        steps()
        assertEquals(1, asked); assertEquals(listOf("a"), done)
        first.cancelAndJoin()
        // The screen was away and is back.
        val again = launch { AppLock.serve { asked++ } }
        steps(); assertEquals(1, asked)
        again.cancelAndJoin()
    }

    @Test fun unlockingTheAppCountsForTheRequest() = runBlocking {
        request("a")
        AppLock.lockApp()
        var asked = 0
        val job = launch { AppLock.serve { asked++ } }
        steps(); assertTrue(done.isEmpty())
        AppLock.unlocked()
        steps(); assertEquals(listOf("a"), done); assertEquals(0, asked)
        job.cancelAndJoin()
    }

    @Test fun anOldRequestIsDropped() = runBlocking {
        request("a")
        var asked = 0
        val job = launch { AppLock.serve(now = { System.currentTimeMillis() + 61_000 }) { asked++ } }
        steps(); assertEquals(0, asked); assertTrue(done.isEmpty())
        job.cancelAndJoin()
    }
}
