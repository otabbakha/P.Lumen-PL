package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoLevelTest {
    private val t0 = 1_700_000_000L
    private val day = 86400L
    private fun without(from: NoLevel?, n: Int, known: Boolean = false, now: Long = t0) = (1..n).fold(from) { s, _ -> NoLevel.after(s, level = false, known = known, now) }!!

    @Test fun `never a level - after a day and five answers`() {
        val s = without(null, 5)
        assertFalse(s.tells(t0 + day - 1)); assertTrue(s.tells(t0 + day))
        assertFalse("only four answers", without(null, 4).tells(t0 + 9 * day))
    }

    @Test fun `had one before - after three days`() {
        val had = NoLevel.after(null, level = true, known = false, t0)
        val s = without(had, 5, now = t0 + 60)
        assertFalse(s.tells(t0 + 2 * day)); assertTrue(s.tells(t0 + 3 * day))
        // Known from older readings.
        assertFalse(without(null, 5, known = true).tells(t0 + 2 * day))
    }

    @Test fun `a level ends it, and the closed card comes back the next time`() {
        val closed = without(null, 9).copy(closed = true)
        assertEquals("stays closed", true, without(closed, 3).closed)
        val again = NoLevel.after(closed, level = true, known = false, t0 + day)
        assertFalse(again.tells(t0 + 20 * day)); assertFalse(again.closed)
        assertEquals(closed, NoLevel.decode(closed.encode())); assertEquals(null, NoLevel.decode("x"))
    }
}
