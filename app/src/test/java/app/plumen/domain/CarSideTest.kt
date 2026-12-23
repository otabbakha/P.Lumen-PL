package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class CarSideTest {
    private val w = 360; private val h = 150
    private val body = 0xFF303030.toInt(); private val tyre = 0xFF101010.toInt(); private val rim = 0xFFB0B0B0.toInt(); private val red = 0xFFD02018.toInt()

    /** A box as car with a low bonnet on the left, tyres and rims; [light]: columns of a red lamp. */
    private fun car(light: IntRange? = null, rims: Boolean = true) = IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val d = minOf(hypot(x - 65f, y - 118f), hypot(x - 290f, y - 118f))
        when {
            rims && d <= 22 -> rim
            d <= 31 -> tyre
            light != null && x in light && y in 50..60 -> red
            y > 125 -> 0
            y < (if (x < 90) 45 else 5) -> 0
            else -> body
        }
    }

    @Test fun findsBothRims() {
        val (a, b) = CarSide.wheels(car(), w, h)!!
        assertEquals(65f, a.x * w, 2f); assertEquals(118f, a.y * h, 2f); assertEquals(22f, a.r * w, 2f)
        assertEquals(290f, b.x * w, 2f); assertEquals(118f, b.y * h, 2f); assertEquals(a.r, b.r)
    }

    @Test fun noRimsNoWheels() {
        assertNull(CarSide.wheels(car(rims = false), w, h))
        assertNull(CarSide.wheels(IntArray(200 * 150), 200, 150))
    }

    @Test fun frontIsWhereTheRedLightIsNot() {
        val px = car(light = 345..358)
        assertTrue(CarSide.frontLeft(px, w, h, CarSide.outline(px, w, h)))
        val other = car(light = 1..14)
        assertFalse(CarSide.frontLeft(other, w, h, CarSide.outline(other, w, h)))
        // Without one the low end is the front.
        val none = car()
        assertTrue(CarSide.frontLeft(none, w, h, CarSide.outline(none, w, h)))
    }

    @Test fun wheelsAsText() {
        val wheels = listOf(Wheel(0.18f, 0.78f, 0.06f), Wheel(0.8f, 0.79f, 0.06f))
        assertEquals(wheels, Wheel.parse(Wheel.text(wheels)))
        assertTrue(Wheel.parse("").isEmpty())
        assertTrue(Wheel.parse("0.1,0.2,0.05").isEmpty())
        assertTrue(Wheel.parse("0.1,0.2,0.05;x,0.2,0.05").isEmpty())
    }
}
