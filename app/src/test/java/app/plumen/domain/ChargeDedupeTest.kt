package app.plumen.domain

import app.plumen.db.Charge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeDedupeTest {
    private fun c(id: Long, start: Long, end: Long?, s0: Double, s1: Double, v: String = "v") =
        Charge(id = id, vehicleId = v, startTs = start, endTs = end, socStart = s0, socEnd = s1)

    @Test fun runningSessionWinsAndTheCopyIsDeleted() {
        val p = ChargeDedupe.plan(listOf(c(1, 1000, 5000, 58.0, 65.0), c(2, 1000, null, 58.0, 63.0)))
        assertEquals(listOf(1L), p.delete)
        val m = p.update.single()
        assertEquals(2L, m.id); assertNull(m.endTs); assertEquals(65.0, m.socEnd!!, 0.0)
    }

    @Test fun separatePlugInsStay() {
        assertTrue(ChargeDedupe.plan(listOf(c(1, 1000, 2000, 20.0, 50.0), c(2, 1000 + 3600, null, 50.0, 60.0))).empty)
        assertTrue(ChargeDedupe.plan(listOf(c(1, 1000, 2000, 20.0, 50.0), c(2, 1000, 2000, 20.0, 50.0, v = "w"))).empty)
    }

    @Test fun withinTenMinutesIsTheSamePlugIn() {
        val p = ChargeDedupe.plan(listOf(c(1, 1000, 9000, 30.0, 80.0), c(2, 1500, 9000, 31.0, 80.0)))
        assertEquals(listOf(2L), p.delete)
        assertTrue(ChargeDedupe.isDuplicate(c(0, 1400, null, 0.0, 0.0), listOf(c(1, 1000, 9000, 30.0, 80.0))))
    }
}
