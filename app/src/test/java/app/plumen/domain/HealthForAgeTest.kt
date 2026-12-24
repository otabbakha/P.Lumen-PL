package app.plumen.domain

import app.plumen.domain.HealthForAge.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthForAgeTest {
    @Test fun comparesWithTheAge() {
        assertEquals(93.1, HealthForAge(3, 94.0).typical, 0.01)
        assertEquals(Verdict.TYPICAL, HealthForAge(3, 94.0).verdict)
        assertEquals(Verdict.BETTER, HealthForAge(5, 94.0).verdict)
        assertEquals(Verdict.BELOW, HealthForAge(1, 94.0).verdict)
    }

    @Test fun theOldestIsNotCalledBelow() {
        assertEquals(Verdict.UNKNOWN, HealthForAge(HealthForAge.OLDEST, 76.0).verdict)
        assertEquals(Verdict.BETTER, HealthForAge(HealthForAge.OLDEST, 94.0).verdict)
        assertEquals(Verdict.BELOW, HealthForAge(7, 76.0).verdict)
    }

    @Test fun bothValuesFitOnTheScale() {
        val usual = HealthForAge(3, 94.0)
        assertEquals(85, usual.scaleFrom)
        assertEquals(0.6f, usual.place(94.0), 0.001f)
        assertEquals(80, HealthForAge(8, 94.0).scaleFrom)
        assertEquals(70, HealthForAge(4, 72.0).scaleFrom)
        assertEquals(1f, usual.place(103.0))
    }

    @Test fun theAgeGoesOn() {
        val now = 1_800_000_000L; val year = 31_557_600L
        for (y in 1..HealthForAge.OLDEST) assertEquals(y, HealthForAge.years(HealthForAge.newAt(y, now), now))
        val new = HealthForAge.newAt(3, now)
        assertEquals(3, HealthForAge.years(new, now + year / 2))
        assertEquals(4, HealthForAge.years(new, now + year))
        assertEquals(HealthForAge.OLDEST, HealthForAge.years(new, now + 20 * year))
    }
}
