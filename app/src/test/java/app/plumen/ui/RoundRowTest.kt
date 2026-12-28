package app.plumen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundRowTest {
    /** Labels whose longest word is [word] sp wide at 12 sp, and the whole label [label]. */
    private fun lines(word: Float, label: Float) = { width: Float, text: Float ->
        val k = text / 12
        if (word * k > width - 2) null else if (label * k > width - 2) 2 else 1
    }

    @Test fun sixButtonsShareOneRowOnUsualPhones() {
        assertEquals(RoundLook(6, 63f, 54f, 12f, 1), RoundLook.of(6, 378f, lines(55f, 55f)))
        // Narrower: smaller circles, but never below 48 dp.
        assertEquals(RoundLook(6, 55f, 49f, 12f, 2), RoundLook.of(6, 330f, lines(50f, 80f)))
        // The text gets a little smaller for all of them.
        assertEquals(11.5f, RoundLook.of(6, 330f, lines(55f, 55f)).text, 0f)
    }

    @Test fun otherwiseTwoEqualRowsAndNeverOneAlone() {
        val long = lines(60f, 60f)
        assertEquals(RoundLook(3, 110f, 54f, 12f, 1), RoundLook.of(6, 330f, long))
        assertEquals("3 + 2", 3, RoundLook.of(5, 250f, long).perRow)
        assertEquals("too narrow for 48 dp", 3, RoundLook.of(6, 300f, lines(20f, 20f)).perRow)
        assertEquals(3, RoundLook.of(3, 330f, long).perRow)
        // Even when nothing fits there are buttons, not smaller than 48 dp.
        val none = RoundLook.of(6, 160f, lines(200f, 200f))
        assertEquals(3, none.perRow); assertEquals(2, none.lines); assertTrue(none.circle >= 48f)
    }
}
