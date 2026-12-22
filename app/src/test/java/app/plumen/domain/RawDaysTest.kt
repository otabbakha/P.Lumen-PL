package app.plumen.domain

import app.plumen.core.AppJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RawDaysTest {
    private fun answer(start: String, km: Double, wh: Int?) = AppJson.parseToJsonElement(
        """{"id":"x","startedAt":"$start","distance":$km,"energyConsumptions":[{"type":"Electric","consumption":${wh ?: 0}}]}""")
    private val day = 86_400L
    private val now = 1_797_000_000L

    @Test fun answersPerTripNewestTripFirst() {
        var log = TripRawLog.add(null, listOf(answer("2026-12-10T07:42:10Z", 36.8, null)), now)
        log = TripRawLog.add(log, listOf(answer("2026-12-10T07:42:10Z", 36.8, 6000), answer("2026-12-11T17:30:00Z", 1.4, null)), now + 1200)
        val trips = TripRawLog.trips(log, 1.5)
        assertEquals(listOf(1.4, 36.8), trips.map { it.km })
        val a = trips[1].answers
        assertEquals(listOf(now, now + 1200), a.map { it.at })
        assertNull(a[0].kwh)
        assertEquals(9.0, a[1].kwh!!, 1e-9)
        assertFalse(a[0].first)
        assertTrue(a[1].first)
        assertTrue(trips[0].answers.none { it.first })
    }

    @Test fun amountPerDay() {
        var log = TripRawLog.add(null, listOf(answer("2026-12-10T07:42:10Z", 36.8, null)), now)
        log = TripRawLog.add(log, listOf(answer("2026-12-10T07:42:10Z", 36.8, 6000), answer("2026-12-11T17:30:00Z", 1.4, null)), now + day)
        val days = TripRawLog.days(log) { LocalDate.ofEpochDay(it / day) }
        assertEquals(1, days.getValue(LocalDate.ofEpochDay(now / day)).answers)
        assertEquals(2, days.getValue(LocalDate.ofEpochDay(now / day + 1)).answers)
        assertTrue(days.values.all { it.chars > 50 })
        assertTrue(TripRawLog.days(null) { LocalDate.ofEpochDay(0) }.isEmpty())
    }

    @Test fun dayFailsOnlyWithoutAnySuccess() {
        val d = LocalDate.of(2026, 12, 20)
        var s = SyncDays.mark(null, d, false)
        assertEquals(setOf(d), SyncDays.failed(s))
        s = SyncDays.mark(s, d, true)
        s = SyncDays.mark(s, d, false)
        assertTrue(SyncDays.failed(s).isEmpty())
        s = SyncDays.mark(s, d.plusDays(1), false)
        assertEquals(setOf(d.plusDays(1)), SyncDays.failed(s))
        // Older than 7 days is forgotten.
        assertEquals(setOf(d.plusDays(8)), SyncDays.failed(SyncDays.mark(s, d.plusDays(8), false)))
    }
}
