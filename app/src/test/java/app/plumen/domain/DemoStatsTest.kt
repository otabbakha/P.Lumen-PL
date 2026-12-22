package app.plumen.domain

import app.plumen.db.TripCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** All statistics must work on the demo data, also while it is only partly stored. */
class DemoStatsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 20)
    private val h = DemoData.history(zone, today, 0.30)

    private fun runAll(n: Int, m: Int) {
        val trips = h.trips.take(n).mapIndexed { i, t -> t.copy(id = i + 1L) }
        val charges = h.charges.take(m).mapIndexed { i, c -> c.copy(id = i + 1L) }
        val now = today.atStartOfDay(zone).toEpochSecond()
        val groups = Stats.merge(trips, 15)
        Stats.byWeek(groups) { it.startTs }
        Stats.period(trips, charges, today.withDayOfMonth(1), today.plusDays(1), 0.3, 1.7)
        Stats.period(trips, emptyList(), today.withDayOfYear(1), today.plusYears(1), 0.3, 1.7)
        Stats.sinceLastCharge(trips, charges, 64.0, 46.3)
        Stats.cycles(trips, charges, 64.0, 46.3, now)
        Stats.ownRange(trips, 64.0, 46.3, 5.0, now)
        Stats.perDay(trips, 14, today)
        Stats.byTemperature(trips, null, fuel = false)
        groups.take(20).forEach { Stats.ecoPct(it, trips) }
    }

    @Test fun fullData() {
        assertTrue(h.trips.size > 50)
        assertTrue(h.charges.isNotEmpty())
        runAll(h.trips.size, h.charges.size)
    }

    @Test fun partialData() {
        for (n in listOf(0, 1, 2, 5, 17, 60)) for (m in listOf(0, 1, h.charges.size)) runAll(n, m)
    }

    @Test fun temperatureBands() {
        val v = Stats.byTemperature(h.trips, null, fuel = false)
        assertEquals(Stats.tempBands.size, v.size)
        assertTrue(v.any { it != null })
        assertTrue(Stats.byTemperature(emptyList(), null, fuel = false).all { it == null })
        // Five bands: below 0, 0–10, 10–20, 20–30, 30 and above; one without trips stays empty.
        val one = h.trips.first { it.distanceKm >= 5 && it.kwh != null }
        fun band(temp: Double) = Stats.byTemperature(listOf(one.copy(temp = temp)), null, fuel = false).let { b -> assertEquals(1, b.count { it != null }); b.indexOfFirst { it != null } }
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4), listOf(-12.0, -0.5, 0.0, 9.5, 10.0, 19.5, 20.0, 29.5, 30.0, 36.0).map(::band))
    }

    @Test fun categoriesPresent() {
        val st = Stats.period(h.trips, h.charges, today.minusDays(80), today.plusDays(1), 0.3, 1.7)
        assertTrue((st.byCategory[TripCategory.TAX] ?: 0.0) > 0)
    }
}

/** The demo must build on every day of the year (the sample week pattern depends on the date). */
class DemoEveryDayTest {
    @Test fun everyDay() {
        var d = LocalDate.of(2026, 1, 1)
        repeat(400) { DemoData.history(ZoneId.of("Europe/Berlin"), d, 0.3); d = d.plusDays(1) }
    }
}
