package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.domain.TripMonths.Day
import app.plumen.domain.TripMonths.Line
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class TripMonthsTest {
    private val today = LocalDate.of(2026, 12, 22)
    private fun trip(d: LocalDate, hour: Int = 12, sec: Long = 1800): TripGroup {
        val ts = d.atTime(hour, 50).atZone(Stats.zone).toEpochSecond()
        return TripGroup(listOf(Trip(vehicleId = "v", startTs = ts, endTs = ts + sec, distanceKm = 10.0)))
    }

    @Test fun theNewestWeekShowsUntilAnotherIsPicked() {
        fun week(monday: LocalDate) = WeekGroup<TripGroup>(monday.year, 1, monday, monday.plusDays(6), emptyList())
        val new = LocalDate.of(2026, 12, 21); val old = LocalDate.of(2026, 12, 14)
        val weeks = listOf(week(new), week(old))
        assertEquals(new, TripMonths.shown(weeks, null)!!.from)
        assertEquals(old, TripMonths.shown(weeks, TripMonths.monday(LocalDate.of(2026, 12, 20)))!!.from)
        // A filter has taken the picked week away.
        assertEquals(new, TripMonths.shown(weeks, LocalDate.of(2026, 12, 7))!!.from)
        assertEquals(null, TripMonths.shown(emptyList(), new))
    }

    @Test fun aWeekAcrossTwoMonthsIsInBoth() {
        val nov = trip(LocalDate.of(2026, 11, 30), 23); val dec = trip(LocalDate.of(2026, 12, 2))
        val m = TripMonths.byMonth(listOf(dec, nov))
        // The trip past midnight of 30 November stays in November.
        assertEquals(listOf(nov), m[YearMonth.of(2026, 11)]); assertEquals(listOf(dec), m[YearMonth.of(2026, 12)])
        val w = TripMonths.weeks(m.getValue(YearMonth.of(2026, 12))).single()
        assertEquals(49, w.week); assertEquals(LocalDate.of(2026, 11, 30), w.from)
        assertEquals(LocalDate.of(2026, 12, 1) to LocalDate.of(2026, 12, 6), TripMonths.shownDays(w, YearMonth.of(2026, 12), today))
        assertEquals(LocalDate.of(2026, 11, 30) to LocalDate.of(2026, 11, 30), TripMonths.shownDays(w, YearMonth.of(2026, 11), today))
        val now = TripMonths.weeks(listOf(trip(today))).single()
        assertEquals(LocalDate.of(2026, 12, 21) to today, TripMonths.shownDays(now, YearMonth.of(2026, 12), today))
    }

    @Test fun theCalendarStartsAtTheRightWeekday() {
        val c = TripMonths.calendar(YearMonth.of(2026, 12), setOf(LocalDate.of(2026, 12, 1), today), today)
        assertEquals(1, TripMonths.firstColumn(YearMonth.of(2026, 12))) // a Tuesday
        assertEquals(31, c.size); assertEquals(Day.DRIVEN, c[0]); assertEquals(Day.IDLE, c[1]); assertEquals(Day.DRIVEN, c[21]); assertEquals(Day.AHEAD, c[22])
    }

    @Test fun monthsWithoutTripsInARowAreOneLine() {
        fun m(n: Int) = YearMonth.of(2026, n)
        assertEquals(
            listOf(Line.Trips(m(12)), Line.Trips(m(11)), Line.Empty(m(10), m(10)), Line.Trips(m(9)), Line.Trips(m(8)), Line.Empty(m(1), m(7))),
            TripMonths.lines(2026, setOf(m(12), m(11), m(9), m(8)), today),
        )
        // Months still to come are not listed; a past year is complete.
        assertEquals(Line.Trips(m(3)), TripMonths.lines(2026, setOf(m(3)), LocalDate.of(2026, 3, 5)).first())
        assertEquals(listOf(Line.Empty(YearMonth.of(2025, 6), YearMonth.of(2025, 12)), Line.Trips(YearMonth.of(2025, 5)), Line.Empty(YearMonth.of(2025, 1), YearMonth.of(2025, 4))), TripMonths.lines(2025, setOf(YearMonth.of(2025, 5)), today))
    }
}
