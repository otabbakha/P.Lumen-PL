package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryHealthTest {
    private fun point(ts: Long, health: Double?) = SocPoint(ts, 70.0, load = BatteryLoad(30_000.0, 45_000.0, health))
    private fun answer(at: Long, health: String) =
        RawAnswer(at, true, """{"energies":[{"type":"Electric","level":77,"extension":{"electric":{"battery":{"health":$health}}}}]}""")

    @Test fun survivesBeingStored() {
        val h = BatteryHealth(94.0, 1_000)
        assertEquals(h, BatteryHealth.decode(h.encode()))
        assertNull(BatteryHealth.decode(null))
        assertNull(BatteryHealth.decode(""))
        assertNull(BatteryHealth.decode("12.0;1000"))
    }

    @Test fun theNewestValidValueCounts() {
        assertEquals(BatteryHealth(95.0, 20), BatteryHealth.last(listOf(point(10, 96.0), point(20, 95.0), point(30, 3.0), point(40, null)), emptyList()))
        assertEquals(BatteryHealth(94.0, 50), BatteryHealth.last(listOf(point(20, 95.0)), listOf(answer(50, """{"capacity":94}"""), RawAnswer(60, false, null))))
    }

    @Test fun theOneByResistanceCountsWithoutOneByCapacity() {
        val r = BatteryHealth(94.0, 50, byResistance = true)
        assertEquals(r, BatteryHealth.last(emptyList(), listOf(answer(50, """{"resistance":94}"""))))
        assertEquals(r, BatteryHealth.decode(r.encode()))
        assertEquals(BatteryHealth(97.0, 40), BatteryHealth.last(emptyList(), listOf(answer(40, """{"capacity":97}"""), answer(50, """{"resistance":94}"""))))
        assertEquals(BatteryHealth(97.0, 50), BatteryHealth.last(emptyList(), listOf(answer(50, """{"capacity":97,"resistance":94}"""))))
        // Some plug-in hybrids send a 0 for it.
        assertNull(BatteryHealth.last(emptyList(), listOf(answer(50, """{"resistance":0}"""))))
        assertNull(BatteryHealth.last(emptyList(), emptyList()))
    }

    @Test fun theOneByCapacityStays() {
        val c = BatteryHealth(97.0, 10); val r = BatteryHealth(94.0, 20, byResistance = true)
        assertEquals(c, c.then(r))
        assertEquals(c, r.then(c))
        assertEquals(r, BatteryHealth(95.0, 10, byResistance = true).then(r))
    }
}
