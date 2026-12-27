package app.plumen.domain

import app.plumen.domain.ChargeTarget.PlannedStop
import app.plumen.domain.ChargeTarget.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeTargetTest {
    private val first = PlannedStop(10.0, 20.0, 71.6, last = false)
    private val second = PlannedStop(11.0, 20.0, 90.0, last = true)
    private fun at(lat: Double?, seen: Long? = 5000) = VehicleStatus(fetchedAt = 6000, latitude = lat, longitude = 20.0, positionAt = seen)
    private fun stop(s: VehicleStatus) = ChargeTarget.stop(s, 5000, listOf(first, second))

    @Test fun onlyTheStopWhereTheCarStandsCounts() {
        assertEquals(first, stop(at(10.01))); assertEquals(second, stop(at(11.0)))
        // Two kilometres away, no place, or one from long before this charge.
        assertNull(stop(at(10.02))); assertNull(stop(at(null))); assertNull(stop(at(10.0, null))); assertNull(stop(at(10.0, 4000)))
        assertEquals(first, stop(at(10.0, 4200)))
        assertNull(ChargeTarget.stop(at(10.0), 5000, emptyList()))
    }

    @Test fun thePlanComesBeforeTheLimit() {
        assertEquals(ChargeTarget(72, Why.NEXT_STOP), ChargeTarget.of(80, first))
        assertEquals(ChargeTarget(90, Why.DESTINATION), ChargeTarget.of(80, second))
        assertEquals(ChargeTarget(85, Why.LIMIT), ChargeTarget.of(85, null))
        assertEquals(ChargeTarget(80, Why.SLOWER), ChargeTarget.of(0, null)); assertEquals(ChargeTarget(80, Why.SLOWER), ChargeTarget.of(100, null))
        // The plan does not get to the destination: its last level is not enough for anything.
        assertEquals(ChargeTarget(85, Why.LIMIT), ChargeTarget.of(85, second.copy(enough = false)))
    }

    @Test fun theLimitDoesNotStopTheCarBeforeThePlannedLevel() {
        assertEquals(90, ChargeTarget.limitAt(80, second)); assertEquals(80, ChargeTarget.limitAt(80, first))
        assertEquals(80, ChargeTarget.limitAt(80, null)); assertEquals(0, ChargeTarget.limitAt(0, second))
    }

    @Test fun itIsToldOncePerCharge() {
        val t = ChargeTarget(72, Why.NEXT_STOP)
        assertTrue(ChargeTarget.open(t, 30.0, null)); assertTrue(ChargeTarget.open(t, null, null))
        assertFalse(ChargeTarget.open(t, 30.0, 72))
        // Already enough when it was plugged in; and a new plan that needs more.
        assertFalse(ChargeTarget.open(t, 72.0, null)); assertTrue(ChargeTarget.open(t.copy(soc = 85), 30.0, 72)); assertFalse(ChargeTarget.open(t.copy(soc = 60), 30.0, 72))
    }

    @Test fun movingTheStartBackDoesNotTellAgain() {
        val c = app.plumen.db.Charge(vehicleId = "v", startTs = 5000)
        assertEquals(80, ChargeTarget.told("5000 80", c))
        assertEquals("the start is known better now", 80, ChargeTarget.told("5000 80", c.copy(startTs = 4400)))
        assertNull("another charge", ChargeTarget.told("5000 80", c.copy(startTs = 9000)))
        assertNull("another charge", ChargeTarget.told("5000 80", c.copy(startTs = 3000, endTs = 4000)))
        assertEquals("older versions only kept the start", 100, ChargeTarget.told("5000", c))
        assertNull(ChargeTarget.told(null, c))
    }

}
