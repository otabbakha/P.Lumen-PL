package app.plumen.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EatTryTest {
    /** At every stop three tries at most, and none after an answer (kept as the last try). */
    @Test fun threeTriesAtEveryStop() {
        assertEquals(1, Live.eatTry(null, "100 2")); assertEquals(1, Live.eatTry("", "100 2"))
        assertEquals(2, Live.eatTry("100 2 1", "100 2")); assertEquals(3, Live.eatTry("100 2 2", "100 2")); assertNull(Live.eatTry("100 2 3", "100 2"))
        assertEquals("the next stop", 1, Live.eatTry("100 2 3", "100 3")); assertEquals("another plan", 1, Live.eatTry("100 2 3", "200 2"))
        assertEquals("the stop is not read as a try", 1, Live.eatTry("100 2", "100 2"))
    }
}
