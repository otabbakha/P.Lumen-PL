package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotFoundTest {
    private val h = 3600L

    @Test fun askedAgainAfterSixHours() {
        assertTrue(NotFound.due(null, 1000 * h))
        val last = NotFound(1000 * h, 1000 * h, "HTTP 404 · 40400")
        assertFalse(NotFound.due(last, 1005 * h))
        assertTrue(NotFound.due(last, 1006 * h))
        assertTrue(NotFound.due(last, 999 * h)) // the clock was set back
    }

    @Test fun theSameAnswerIsLoggedOnceADay() {
        val (first, log) = NotFound.after(null, "HTTP 404", 0)
        assertTrue(log)
        val (second, again) = NotFound.after(first, "HTTP 404", 6 * h)
        assertFalse(again)
        assertEquals(NotFound(6 * h, 0, "HTTP 404"), second)
        assertTrue(NotFound.after(second, "HTTP 404 · 40400", 12 * h).second)
        assertTrue(NotFound.after(second, "HTTP 404", 24 * h).second)
    }

    @Test fun keptAsText() {
        val n = NotFound(5, 3, "HTTP 404 · a;b")
        assertEquals(n, NotFound.decode(n.encode()))
        for (s in listOf(null, "", "1;2", "a;b;c")) assertNull(NotFound.decode(s))
    }
}
