package app.plumen.domain

import app.plumen.db.TripCategory
import app.plumen.remote.Command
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
        Stats.period(groups, charges, today.withDayOfMonth(1), today.plusDays(1), 0.3, 1.7)
        Stats.period(groups, emptyList(), today.withDayOfYear(1), today.plusYears(1), 0.3, 1.7)
        Stats.sinceLastCharge(trips, charges, 64.0, 46.3)
        Stats.cycles(trips, charges, 64.0, 46.3, now)
        Stats.ownRange(trips, 64.0, 46.3, 5.0, now)
        Stats.perDay(trips, 14, today)
        Stats.byTemperature(groups, null, fuel = false)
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
        val v = Stats.byTemperature(Stats.merge(h.trips, 15), null, fuel = false)
        assertEquals(Stats.tempBands.size, v.size)
        assertTrue(v.any { it != null })
        assertTrue(Stats.byTemperature(emptyList(), null, fuel = false).all { it == null })
        // Five bands: below 0, 0–10, 10–20, 20–30, 30 and above; one without trips stays empty.
        val one = h.trips.first { it.distanceKm >= 5 && it.kwh != null }
        fun band(temp: Double) = Stats.byTemperature(Stats.merge(listOf(one.copy(temp = temp)), 0), null, fuel = false).let { b -> assertEquals(1, b.count { it != null }); b.indexOfFirst { it != null } }
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4), listOf(-12.0, -0.5, 0.0, 9.5, 10.0, 19.5, 20.0, 29.5, 30.0, 36.0).map(::band))
    }

    @Test fun fewTripsAreNoAverage() {
        val one = h.trips.first { it.distanceKm >= 5 && it.kwh != null }.copy(temp = 5.0)
        fun trip(km: Double, per100: Double, temp: Double = 5.0) = one.copy(distanceKm = km, kwh = km * per100 / 100, temp = temp)
        fun use(vararg t: app.plumen.db.Trip) = Stats.byTemperature(t.map { TripGroup(listOf(it)) }, null, fuel = false)
        assertTrue(use(trip(100.0, 20.0))[1]!!.thin)
        assertTrue(use(trip(8.3, 20.0), trip(8.3, 20.0), trip(8.3, 20.0))[1]!!.thin) // 24.9 km
        val three = use(trip(8.0, 20.0), trip(8.0, 20.0), trip(9.0, 20.0))[1]!!
        assertTrue(!three.thin); assertEquals(3, three.trips); assertEquals(25.0, three.km, 1e-9); assertEquals(20.0, three.per100, 1e-9)
        // A band with a single trip does not set the length of the others.
        val solid = arrayOf(trip(20.0, 20.0), trip(20.0, 20.0), trip(20.0, 20.0))
        assertEquals(20.0, Stats.fullBar(use(*solid)), 1e-9)
        assertEquals(20.0, Stats.fullBar(use(*solid, trip(6.8, 40.0, temp = 15.0))), 1e-9)
        // Two trips with more than enough kilometres are still too few; three with 24 km as well, three with 25 km are not.
        assertTrue(use(trip(15.0, 20.0), trip(15.0, 20.0))[1]!!.thin)
        assertTrue(use(trip(8.0, 20.0), trip(8.0, 20.0), trip(8.0, 20.0))[1]!!.thin)
        // Only bands with too few trips: the page says why there are no values. Without any trip it says nothing.
        assertTrue(Stats.noAverageYet(use(trip(6.8, 40.0, temp = 15.0), trip(10.0, 20.0))))
        assertTrue(!Stats.noAverageYet(use(*solid, trip(6.8, 40.0, temp = 15.0))))
        assertTrue(!Stats.noAverageYet(use()))
        assertEquals(1.0, Stats.fullBar(emptyList()), 1e-9)
    }

    /** The Trips tab and the statistics count the same trips, whatever pause merges them. */
    @Test fun tripsAreCountedAsMerged() {
        fun at(day: Int, h: Int, min: Int, month: Int = 11) = LocalDate.of(2026, month, day).atTime(h, min).atZone(Stats.zone).toEpochSecond()
        val one = h.trips.first()
        fun trip(id: Long, start: Long, minutes: Int) = one.copy(id = id, startTs = start, endTs = start + minutes * 60, distanceKm = 10.0, kwh = 2.0, temp = 5.0)
        val trips = listOf(
            trip(1, at(10, 8, 0), 10), trip(2, at(10, 8, 20), 10), trip(3, at(10, 9, 0), 10),
            // Over the end of the month: ten minutes after the one before.
            trip(4, at(30, 23, 40), 15), trip(5, at(1, 0, 5, month = 12), 10),
        )
        for ((pause, expected) in listOf(0 to (4 to 1), 15 to (3 to 0), 45 to (2 to 0))) {
            val groups = Stats.merge(trips, pause)
            val months = TripMonths.byMonth(groups)
            fun stats(m: Int) = Stats.period(groups, emptyList(), LocalDate.of(2026, m, 1), LocalDate.of(2026, m, 1).plusMonths(1), 0.3, 1.7)
            assertEquals(expected, stats(11).trips to stats(12).trips)
            for (m in 11..12) assertEquals(months[java.time.YearMonth.of(2026, m)]?.size ?: 0, stats(m).trips)
            // Kilometres stay with the stored trips.
            assertEquals(40.0, stats(11).distanceKm, 1e-9); assertEquals(10.0, stats(12).distanceKm, 1e-9)
            val band = Stats.byTemperature(groups, null, fuel = false)[1]!!
            assertEquals(groups.size, band.trips); assertEquals(50.0, band.km, 1e-9); assertEquals(20.0, band.per100, 1e-9)
        }
    }

    @Test fun categoriesPresent() {
        val st = Stats.period(Stats.merge(h.trips, 15), h.charges, today.minusDays(80), today.plusDays(1), 0.3, 1.7)
        assertTrue((st.byCategory[TripCategory.TAX] ?: 0.0) > 0)
    }
}

/** The demo must build on every day of the year (the sample week pattern depends on the date). */
class DemoEveryDayTest {
    @Test fun everyDay() {
        var d = LocalDate.of(2026, 1, 1)
        repeat(400) { DemoData.history(ZoneId.of("Europe/Berlin"), d, 0.3); d = d.plusDays(1) }
    }

    /** The lock button went away with the first charge, because the car then reported no doors any more. */
    @Test fun chargingKeepsDoorsAndSchedule() {
        val start = DemoData.status(1_000_000, 57.0, charging = false, plugged = true, climate = false, odometer = 1_000.0).copy(doorsLocked = true, programsJson = "{}")
        val charging = DemoData.after(Command.CHARGE_START, start, 1_000_600)
        assertEquals(listOf(true, true, "{}"), listOf(charging.charging, charging.doorsLocked, charging.programsJson))
        val stopped = DemoData.after(Command.CHARGE_STOP, DemoData.after(Command.UNLOCK, charging, 1_000_900), 1_001_200)
        assertEquals(listOf(false, false, "{}"), listOf(stopped.charging, stopped.doorsLocked, stopped.programsJson))
    }
}
