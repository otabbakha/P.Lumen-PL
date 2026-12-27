package app.plumen.ui

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarSwitchTest {
    @Test fun theNewCarIsFetchedAfterTheOldFetch() = runBlocking {
        val refreshing = MutableStateFlow(true)
        val switch = CarSwitch(refreshing)
        val done = mutableListOf<String>()
        val job = async { switch.run { done += "changed" }; assertFalse(refreshing.value); done += "fetch" }
        yield(); yield()
        // The old fetch still loads the weather: the circle stays, nothing is skipped.
        assertEquals(listOf("changed"), done)
        assertTrue(switch.running.first())
        refreshing.value = false
        job.await()
        assertEquals(listOf("changed", "fetch"), done)
        assertFalse(switch.running.first())
    }

    @Test fun aFailedChangeEndsTheCircle() = runBlocking {
        val switch = CarSwitch(MutableStateFlow(false))
        assertTrue(runCatching { switch.run { error("no") } }.isFailure)
        assertFalse(switch.running.first())
    }
}
