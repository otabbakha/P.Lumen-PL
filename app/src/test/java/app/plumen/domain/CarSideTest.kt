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
    private fun car(light: IntRange? = null, rims: Boolean = true, slim: Float = 1f) = IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val d = minOf(hypot((x - 65f) / slim, y - 112f), hypot((x - 290f) / slim, y - 112f))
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
        assertEquals(65f, a.x * w, 2f); assertEquals(112f, a.y * h, 2f); assertEquals(22f, a.r * w, 2f); assertEquals(1f, a.slim, 0.1f)
        assertEquals(290f, b.x * w, 2f); assertEquals(112f, b.y * h, 2f); assertEquals(22f, b.r * w, 2f)
    }

    @Test fun findsOvalRims() {
        CarSide.wheels(car(slim = 0.7f), w, h)!!.forEach {
            assertEquals(112f, it.y * h, 2f); assertEquals(22f, it.r * w, 2f); assertEquals(0.7f, it.slim, 0.1f)
        }
    }

    @Test fun ovalThroughPoints() {
        val ratio = 2.2f
        val rim = Wheel(0.57f, 0.75f, 0.07f, 0.75f, -0.12f)
        for (n in listOf(6, 9, 16)) {
            val o = Wheel.through(rim.edge(n, ratio), ratio)!!
            assertEquals(rim.x, o.x, 0.002f); assertEquals(rim.y, o.y, 0.004f); assertEquals(rim.r, o.r, 0.002f)
            assertEquals(rim.slim, o.slim, 0.03f); assertEquals(rim.tilt, o.tilt, 0.04f)
        }
        // Four points at the ends of an upright oval, wider than high, and in any order.
        val flat = Wheel(0.3f, 0.6f, 0.05f, 1.3f)
        val ends = listOf(Spot(0.3f, 0.6f - 0.05f * ratio), Spot(0.365f, 0.6f), Spot(0.3f, 0.6f + 0.05f * ratio), Spot(0.235f, 0.6f))
        val o = Wheel.through(ends.shuffled(java.util.Random(1)), ratio)!!
        assertEquals(flat.r, o.r, 0.001f); assertEquals(flat.slim, o.slim, 0.01f); assertEquals(0f, o.tilt, 0.01f)
    }

    @Test fun noOvalThroughPointsInALine() {
        assertNull(Wheel.through((1..6).map { Spot(it / 10f, 0.5f) }, 2.2f))
        assertNull(Wheel.through((1..6).map { Spot(0.5f, 0.5f) }, 2.2f))
        assertNull(Wheel.through(listOf(Spot(0.1f, 0.1f), Spot(0.2f, 0.2f), Spot(0.1f, 0.2f)), 2.2f))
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
        val rims = listOf(Wheel(0.18f, 0.7f, 0.06f).edge(4, 2f), Wheel(0.8f, 0.7f, 0.06f).edge(16, 2f))
        val back = Wheel.parse(Wheel.text(rims))
        assertEquals(listOf(4, 16), back.map { it.size })
        rims.flatten().zip(back.flatten()).forEach { (a, b) -> assertEquals(a.x, b.x, 0.0001f); assertEquals(a.y, b.y, 0.0001f) }
        assertTrue(Wheel.parse("").isEmpty())
        // The circles of an earlier beta.
        assertTrue(Wheel.parse("0.18,0.78,0.06;0.8,0.79,0.06").isEmpty())
        // One rim only, or too few points.
        assertTrue(Wheel.parse("0.1,0.1;0.2,0.1;0.2,0.2;0.1,0.2").isEmpty())
        assertTrue(Wheel.parse("0.1,0.1;0.2,0.1;0.2,0.2;0.1,0.2|0.1,0.1").isEmpty())
    }

    // ---------------- charging flap ----------------

    /** A grey side with a flap of 40 x 48 pixels around (800, 170), its gap 3 pixels wide. */
    private fun side(gap: Int) = IntArray(1000 * 420) { i ->
        val dx = kotlin.math.abs(i % 1000 - 800); val dy = kotlin.math.abs(i / 1000 - 170)
        if (dx <= 21 && dy <= 25 && (dx >= 19 || dy >= 23)) gap else 0xFF808488.toInt()
    }

    @Test fun findsTheFlapAroundATapBesideItsMiddle() {
        for ((tx, ty) in listOf(800 to 170, 808 to 162, 793 to 180)) {
            val f = CarSide.flap(side(0xFF303030.toInt()), 1000, 420, tx / 1000f, ty / 420f)
            assertEquals(8, f.size)
            assertEquals(780f, f.minOf { it.x } * 1000, 3f); assertEquals(820f, f.maxOf { it.x } * 1000, 3f)
            assertEquals(146f, f.minOf { it.y } * 420, 3f); assertEquals(194f, f.maxOf { it.y } * 420, 3f)
        }
    }

    @Test fun withoutAnEdgeTheFlapIsWhereTheTapWas() {
        val f = CarSide.flap(IntArray(1000 * 420) { 0xFF101010.toInt() }, 1000, 420, 0.7f, 0.4f)
        assertEquals(0.7f, f.map { it.x }.average().toFloat(), 0.001f); assertEquals(0.4f, f.map { it.y }.average().toFloat(), 0.001f)
        assertEquals(42f, (f.maxOf { it.x } - f.minOf { it.x }) * 1000, 1f)
        // Also at the very edge of the picture.
        assertTrue(CarSide.flap(IntArray(1000 * 420), 1000, 420, 0f, 1f).all { it.x in 0f..1f && it.y in 0f..1f })
    }
}
