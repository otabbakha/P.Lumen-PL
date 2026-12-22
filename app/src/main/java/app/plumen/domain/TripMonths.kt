package app.plumen.domain

import java.time.LocalDate
import java.time.YearMonth

/** Shown trips by month and week. A trip belongs to the day it started, also when it went past midnight. */
object TripMonths {
    fun byMonth(groups: List<TripGroup>): Map<YearMonth, List<TripGroup>> = groups.groupBy { YearMonth.from(day(it)) }

    fun day(g: TripGroup): LocalDate = Stats.date(g.startTs)

    /**
     * The weeks of [month] from its own trips [groups]. A week across two months is in both of them,
     * each with its own days only: [WeekGroup.from] stays the Monday, [shownDays] says what to print.
     */
    fun weeks(groups: List<TripGroup>): List<WeekGroup<TripGroup>> = Stats.byWeek(groups.sortedByDescending { it.startTs }) { it.startTs }

    fun monday(day: LocalDate): LocalDate = day.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))

    /** The week to show: the one from [monday] on, or the newest when it was not picked or has no trips (any more). */
    fun shown(weeks: List<WeekGroup<TripGroup>>, monday: LocalDate?): WeekGroup<TripGroup>? = weeks.firstOrNull { it.from == monday } ?: weeks.firstOrNull()

    /** The days of a week that lie in [month] and are not still to come. */
    fun shownDays(w: WeekGroup<*>, month: YearMonth, today: LocalDate): Pair<LocalDate, LocalDate> {
        val from = maxOf(w.from, month.atDay(1))
        return from to maxOf(from, minOf(w.to, month.atEndOfMonth(), today))
    }

    enum class Day { DRIVEN, IDLE, AHEAD }

    /** One entry per day of [month]; the first is at column [firstColumn] (0 = Monday). */
    fun calendar(month: YearMonth, driven: Set<LocalDate>, today: LocalDate): List<Day> = (1..month.lengthOfMonth()).map { n ->
        val d = month.atDay(n)
        when { d in driven -> Day.DRIVEN; d > today -> Day.AHEAD; else -> Day.IDLE }
    }

    fun firstColumn(month: YearMonth): Int = month.atDay(1).dayOfWeek.value - 1

    /** A line under "All trips": a month with trips, or one or more months in a row without any. */
    sealed interface Line {
        data class Trips(val month: YearMonth) : Line
        data class Empty(val from: YearMonth, val to: YearMonth) : Line
    }

    /** All months of [year] up to [today], newest first. */
    fun lines(year: Int, months: Set<YearMonth>, today: LocalDate): List<Line> {
        val last = minOf(YearMonth.of(year, 12), maxOf(YearMonth.from(today), months.maxOrNull() ?: YearMonth.of(year, 1)))
        val out = mutableListOf<Line>()
        for (n in last.monthValue downTo 1) {
            val m = YearMonth.of(year, n)
            val before = out.lastOrNull()
            when {
                m in months -> out += Line.Trips(m)
                before is Line.Empty -> out[out.lastIndex] = before.copy(from = m)
                else -> out += Line.Empty(m, m)
            }
        }
        return out
    }
}
