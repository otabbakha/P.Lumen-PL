package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmokeTest {
    @Test fun repeatsWithoutASeamAndIsNeverCut() {
        for (px in listOf(Smoke.streams, Smoke.clouds)) {
            for (y in 0 until Smoke.HEIGHT) {
                val row = y * Smoke.WIDTH
                assertEquals(px[row], px[row + Smoke.WIDTH - 1], 0f)
                assertEquals(px[row + Smoke.WIDTH - 2], px[row + Smoke.WIDTH - 1], 0.15f)
            }
            for (x in 0 until Smoke.WIDTH) {
                assertEquals(0f, px[x], 0.001f)
                assertEquals(0f, px[(Smoke.HEIGHT - 1) * Smoke.WIDTH + x], 0.05f)
            }
            assertTrue(px.max() > 0.5f)
        }
    }

    @Test fun airGoesOverTheCar() {
        // Bonnet, screen, roof, tail; one antenna.
        val top = List(41) { i -> when { i < 12 -> 0.5f; i == 25 -> 0f; i < 36 -> 0.1f; else -> 0.4f } }
        val air = AirFlow(top)
        var last = air.inner(-0.12f) to air.outer(-0.12f)
        for (i in -12..123) {
            val t = i / 100f
            val now = air.inner(t) to air.outer(t)
            assertTrue("room at $t", now.first - now.second > 0.25f)
            // No steps, neither where it meets the car nor where it leaves it.
            assertEquals("lower side at $t", last.first, now.first, 0.06f)
            assertEquals("upper side at $t", last.second, now.second, 0.06f)
            last = now
        }
        // It rises onto the bonnet and sinks behind the car.
        assertTrue(air.inner(-0.12f) > air.inner(0.1f)); assertTrue(air.inner(1.2f) > air.inner(0.9f))
    }
}
