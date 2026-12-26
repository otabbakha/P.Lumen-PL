package app.plumen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Car3DTest {
    private val red = 0xFFB8302A.toInt(); private val blue = 0xFF2D5FA8.toInt()
    private val size = 120
    private fun car(turn: Double, tilt: Double) = Car3D.draw(size, 22.0, turn, tilt, red, blue)
    private fun solid(px: IntArray) = px.indices.filter { px[it] ushr 24 == 255 }
    private fun count(px: IntArray, test: (r: Int, g: Int, b: Int) -> Boolean) =
        solid(px).count { test(px[it] shr 16 and 255, px[it] shr 8 and 255, px[it] and 255) }
    private val tail = { r: Int, g: Int, b: Int -> r == 255 && g == 0x4A && b == 0x3C }
    private val head = { r: Int, g: Int, b: Int -> r == 255 && g == 0xF6 && b == 0xE0 }

    @Test fun showsItsLightsFromTheRightSide() {
        val away = car(0.0, 55.0); val towards = car(180.0, 55.0)
        assertTrue(count(away, tail) > 10); assertEquals(0, count(away, head))
        assertTrue(count(towards, head) > 10); assertEquals(0, count(towards, tail))
    }

    @Test fun hasTheColoursOfTheCar() {
        val px = car(30.0, 55.0)
        assertTrue(count(px) { r, _, b -> r > b + 60 } > 300)
        assertTrue(count(px) { r, _, b -> b > r + 60 } > 300)
    }

    @Test fun isLongFromAboveAndTurns() {
        fun box(px: IntArray): Pair<Int, Int> {
            val on = solid(px)
            return on.maxOf { it % size } - on.minOf { it % size } to on.maxOf { it / size } - on.minOf { it / size }
        }
        val (w, h) = box(car(0.0, 0.0)); val (w2, h2) = box(car(90.0, 0.0))
        assertTrue(h > w * 1.8); assertTrue(w2 > h2 * 1.8)
        assertEquals(h.toDouble(), 3.7 * 22, 4.0)
    }

    @Test fun theRoughPictureShowsTheSameCar() {
        val fine = solid(car(40.0, 55.0)).toSet()
        val rough = solid(Car3D.draw(size, 22.0, 40.0, 55.0, red, blue, rough = true)).toSet()
        assertTrue((fine - rough).size < fine.size / 50); assertTrue((rough - fine).size < fine.size / 10)
    }

    @Test fun neverReachesTheEdgeOfItsPicture() {
        // 80 dp wide and 15 dp per metre on the map.
        for (turn in 0 until 360 step 15) for (tilt in 0..60 step 10) {
            val px = Car3D.draw(80, 15.0, turn.toDouble(), tilt.toDouble(), red, blue)
            assertTrue("$turn $tilt", (0 until 80).none { px[it] != 0 || px[79 * 80 + it] != 0 || px[it * 80] != 0 || px[it * 80 + 79] != 0 })
        }
    }
}
