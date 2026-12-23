package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarColorsTest {
    private val black = 0xFF101010.toInt()
    private val red = 0xFFB02020.toInt()

    /** A box as car: [roof] on top, dark windows, [body] below, a soft shadow under it. */
    private fun car(w: Int, h: Int, body: Int, roof: Int) = IntArray(w * h) { i ->
        val y = (i / w).toFloat() / h
        when { y < 0.02f -> 0; y < 0.12f -> roof; y < 0.4f -> black; y < 0.9f -> body; else -> 0x40000000 }
    }

    @Test fun readsBodyAndRoof() {
        assertEquals(CarColors(red, black), CarColors.measure(car(500, 200, red, black), 500, 200))
        assertEquals(CarColors(red, red), CarColors.measure(car(500, 200, red, red), 500, 200))
    }

    @Test fun lightOnTheRoofIsNoOtherColour() {
        val lighter = 0xFFC83C3C.toInt()
        assertEquals(CarColors(red, red), CarColors.measure(car(500, 200, red, lighter), 500, 200))
    }

    @Test fun onlyASideViewCounts() {
        assertNull(CarColors.measure(car(300, 200, red, black), 300, 200))
        assertNull(CarColors.measure(IntArray(500 * 200), 500, 200))
    }
}
