package app.plumen.export

import app.plumen.db.Charge
import app.plumen.db.TripCategory
import app.plumen.domain.PeriodStats
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import java.time.LocalDate
import java.time.YearMonth

/** The part of the trip list that is exported. */
enum class ExportSpan {
    MONTH, LAST_MONTH, YEAR, ALL;

    /** First day and the day after the last one; null for everything. */
    fun range(today: LocalDate): Pair<LocalDate, LocalDate>? = when (this) {
        MONTH -> today.withDayOfMonth(1).let { it to it.plusMonths(1) }
        LAST_MONTH -> today.withDayOfMonth(1).let { it.minusMonths(1) to it }
        YEAR -> today.withDayOfYear(1).let { it to it.plusYears(1) }
        ALL -> null
    }

    fun pick(groups: List<TripGroup>, today: LocalDate): List<TripGroup> {
        val (from, to) = range(today) ?: return groups
        return groups.filter { val d = Stats.date(it.startTs); !d.isBefore(from) && d.isBefore(to) }
    }
}

/** What an exported trip list says, worked out without drawing it. All distances in kilometres. */
class TripsReport(
    groups: List<TripGroup>, charges: List<Charge>, val span: ExportSpan, today: LocalDate,
    /** Only trips of this category are in [groups]. */
    val category: TripCategory?, fallbackKwh: Double, pricePerL: Double,
) {
    class Row(val group: TripGroup, val cost: Double?)
    class Week(val number: Int, val from: LocalDate, val to: LocalDate, val rows: List<Row>, val stats: PeriodStats)
    class Bar(val day: LocalDate, val km: Double)
    class Charged(val kwh: Double, val cost: Double?)

    private val sorted = groups.sortedBy { it.startTs }
    val from: LocalDate
    /** The last day. */
    val to: LocalDate
    init {
        val r = span.range(today)
        from = r?.first ?: sorted.firstOrNull()?.let { Stats.date(it.startTs) } ?: today
        to = r?.second?.minusDays(1) ?: sorted.lastOrNull()?.let { Stats.date(it.startTs) } ?: today
    }

    /** The same numbers as on the statistics page. */
    val stats: PeriodStats = Stats.summary(sorted.flatMap { it.trips }, sorted.size, charges, fallbackKwh, pricePerL)

    /** Oldest first, as one reads a list on paper. */
    val weeks: List<Week>
    init {
        val priced = charges.filter { it.kind == "charge" && it.pricePerKwh != null }.sortedBy { it.startTs }
        weeks = Stats.byWeek(sorted) { it.startTs }.sortedBy { it.from }.map { w ->
            val rows = w.items.map { g -> Row(g, g.trips.mapNotNull { Stats.tripCost(it, priced, fallbackKwh, pricePerL) }.takeIf { it.isNotEmpty() }?.sum()) }
            Week(w.week, w.from, w.to, rows, Stats.summary(w.items.flatMap { it.trips }, w.items.size, charges, fallbackKwh, pricePerL))
        }
    }

    /** What went into the battery in these days; not for one category, as a charge belongs to none. */
    val charged: Charged? = if (category != null) null else charges
        .filter { it.kind == "charge" && it.kwh != null && Stats.date(it.startTs).let { d -> !d.isBefore(from) && !d.isAfter(to) } }
        .takeIf { it.isNotEmpty() }
        ?.let { l -> Charged(l.sumOf { it.kwh!! }, l.mapNotNull { it.cost }.takeIf { it.isNotEmpty() }?.sum()) }

    /** One bar for each day of a month, otherwise one for each month (the day is then its first). */
    val daily: Boolean = YearMonth.from(from) == YearMonth.from(to)
    val bars: List<Bar>
    init {
        if (daily) {
            val km = sorted.groupBy { Stats.date(it.startTs) }
            val first = from.withDayOfMonth(1)
            bars = (0L until first.lengthOfMonth()).map { first.plusDays(it) }.map { d -> Bar(d, km[d].orEmpty().sumOf { it.distanceKm }) }
        } else {
            val km = sorted.groupBy { YearMonth.from(Stats.date(it.startTs)) }
            bars = generateSequence(YearMonth.from(from)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(to) }
                .map { m -> Bar(m.atDay(1), km[m].orEmpty().sumOf { it.distanceKm }) }.toList()
        }
    }

    // Columns without any value are left out.
    private fun any(f: (TripGroup) -> Any?) = sorted.any { f(it) != null }
    val hasOdometer = any { it.trips.last().endOdo }
    val hasBattery = any { it.startSoc } || any { it.endSoc }
    val hasKwh = any { it.kwh }
    val hasFuel = any { it.fuelL }
    val hasTemp = any { it.temp }
    val estimated = sorted.any { it.kwhEstimated }
}
