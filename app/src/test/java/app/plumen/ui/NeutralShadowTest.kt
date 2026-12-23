package app.plumen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeutralShadowTest {
    private fun px(a: Int, rgb: Int) = (a shl 24) or rgb
    private val paint = px(255, 0x204080)

    @Test fun shadowTurnsGreyAndWindowsKeepTheirColour() {
        // 5 x 5: shadow all around, a ring of paint, see-through glass in the middle
        val glass = px(150, 0x406080)
        val p = IntArray(25) { px(100, 0x303040) }
        for (y in 1..3) for (x in 1..3) p[y * 5 + x] = paint
        p[12] = glass
        assertTrue(NeutralShadow.apply(p, 5, 5))
        assertEquals(glass, p[12])
        assertEquals(paint, p[6])
        val c = p[0]
        assertEquals(100, c ushr 24)
        assertEquals((c shr 16) and 255, c and 255) // no blue left
        assertTrue((c and 255) < 0x30)
    }

    @Test fun outlineFadesWithoutAStep() {
        fun blue(alpha: Int): Int { val p = intArrayOf(px(alpha, 0x4060C0)); NeutralShadow.apply(p, 1, 1); return p[0] and 255 }
        val steps = (120..230).map { blue(it) }
        assertEquals(0xC0, steps.last())
        assertTrue(steps.zipWithNext().all { (a, b) -> b - a in 0..3 })
    }

    @Test fun solidAndEmptyPicturesStay() {
        assertFalse(NeutralShadow.apply(IntArray(9) { paint }, 3, 3))
        assertFalse(NeutralShadow.apply(IntArray(9), 3, 3))
    }
}
