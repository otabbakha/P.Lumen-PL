package app.plumen.domain

import app.plumen.db.Trip
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

/**
 * Some cars report far too little energy for their trips. Where the reported energy does not fit the
 * battery level over many trips, new trips are worked out from it instead: the drop in percent ×
 * the size of the battery. Cars where both fit keep the reported energy.
 */
object LevelUse {
    /** kv keys, each with the car: since when new trips use the level (empty: they do not), and whether the notice was closed. */
    const val SINCE = "level_use"
    const val TOLD = "level_use_told"
    /** kv key: the history was read once for the levels of trips that were saved without them, or how often that failed. */
    const val READ = "level_read"

    /** The level comes in whole percent, so a small drop says little about the energy of a trip. */
    const val MIN_PERCENT = 5.0
    const val MIN_TRIPS = 20
    const val MIN_TOTAL = 200.0
    /** Reported ÷ expected energy below which the level is used: with a size learned from charges ... */
    const val LIMIT = 0.8
    /** ... and with the one the car reports or the user typed in, which can be 10 to 20 % too large. */
    const val LIMIT_REPORTED = 0.7
    /** Back to the reported energy only from here on, so that it does not go to and fro. */
    const val BACK = 0.9
    /** More than this gained on the way: the car was charged between start and end. */
    private const val CHARGED = 2.0
    /** A battery of an electric car smaller than this (kWh) is not among these cars, the smallest has about 30: the reported energy must be too low. */
    private const val SMALLEST_KWH = 28.0

    /** [ratio]: reported ÷ expected energy of [trips] that used [percent] together, with a battery of [sizeKwh]. */
    data class Check(val ratio: Double, val trips: Int, val percent: Double, val sizeKwh: Double, val learned: Boolean, val typed: Boolean = false) {
        val enough get() = trips >= MIN_TRIPS && percent >= MIN_TOTAL
        override fun toString() = String.format(
            Locale.ROOT, "ratio %.2f · %d trips · %.0f %% · battery %.1f kWh, %s%s", ratio, trips, percent, sizeKwh, if (learned) "from charges" else if (typed) "typed in" else "as reported",
            if (enough) "" else " · not enough yet",
        )
    }

    /** What the trips page needs. [since]: null while the reported energy is used. */
    data class State(
        val since: Long? = null, val check: Check? = null, val told: Boolean = false,
        /** The energy looks too low, but the car does not report a battery size: it has to be learned first. */
        val learning: Boolean = false,
        /** So many more charges until the size comes from charges; 0 when it does. */
        val chargesLeft: Int = 0,
    ) {
        val on get() = since != null
    }

    private fun drop(t: Trip): Double? = t.reportedStartSoc?.let { a -> t.reportedEndSoc?.let { a - it } }

    /** Trips that show what one percent stands for. */
    private fun telling(trips: List<Trip>): List<Trip> {
        val all = trips.filter { it.source == "cloud" && (it.reportedWh ?: 0.0) > 0 && (drop(it) ?: 0.0) >= MIN_PERCENT }
        // A single wrong report says nothing about the car; when many are wrong, that is what this looks for.
        val (off, rest) = all.partition { it.reportedOff }
        return if (off.size * 4 < all.size) rest else all
    }

    /** [factor]: see [StatusParser.KWH_FACTOR]. Null without a size, or without any trip that tells something. */
    fun check(trips: List<Trip>, factor: Double, sizeKwh: Double?, learned: Boolean, typed: Boolean = false): Check? {
        if (sizeKwh == null || sizeKwh <= 0) return null
        val sel = telling(trips).ifEmpty { return null }
        val percent = sel.sumOf { drop(it)!! }
        return Check(sel.sumOf { it.reportedWh!! } / 1000 * factor / (percent / 100 * sizeKwh), sel.size, percent, sizeKwh, learned, typed)
    }

    /** Whether new trips use the level from now on; [before]: whether they did until now. */
    fun use(before: Boolean, c: Check?): Boolean = when {
        c == null || !c.enough -> before
        before -> c.ratio < BACK
        else -> c.ratio < if (c.learned) LIMIT else LIMIT_REPORTED
    }

    /** Without any known size: whether the energy would only fit a battery that is too small to be true. */
    fun looksLow(trips: List<Trip>, factor: Double): Boolean = check(trips, factor, SMALLEST_KWH, learned = false)?.let { it.enough && it.ratio < 1 } == true

    /** [t] worked out from the level with [sizeKwh]: without a value when the drop is too small, or the car was charged. Null when it cannot be done. */
    fun apply(t: Trip, sizeKwh: Double): Trip? {
        if (t.source != "cloud" || t.socEntry != null) return null
        val d = drop(t) ?: return null
        val kwh = if (d >= SocLog.MIN_DROP) Math.round(d / 100 * sizeKwh * 100) / 100.0 else null
        return t.copy(kwh = kwh, kwhEstimated = kwh != null, byLevel = true, reportedOff = false, packKwh = sizeKwh, startSoc = t.reportedStartSoc, endSoc = t.reportedEndSoc)
    }

    /** What changes after an import: new trips since [since] use the level, those that do keep their size but follow a corrected level. */
    fun update(trips: List<Trip>, since: Long?, sizeKwh: Double?): List<Trip> = trips.mapNotNull { t ->
        val size = if (t.byLevel) t.packKwh else sizeKwh?.takeIf { since != null && t.startTs >= since }
        size?.let { apply(t, it) }?.takeIf { it != t }
    }

    /** Energy of a trip whose own drop is too small to show it: in a sum it counts, or the average gets too high. */
    fun tiny(t: Trip): Double? {
        if (!t.byLevel || t.kwh != null) return null
        val size = t.packKwh ?: return null
        return drop(t)?.takeIf { it > -CHARGED }?.let { it.coerceAtLeast(0.0) / 100 * size }
    }

    /** [saved] with the levels and the energy that [fresh], the same trip in the history, reports. Nothing else changes; null when nothing does. */
    fun noted(saved: Trip, fresh: Trip): Trip? {
        if (abs(saved.distanceKm - fresh.distanceKm) > 0.5) return null
        return saved.copy(
            reportedStartSoc = fresh.reportedStartSoc ?: saved.reportedStartSoc, reportedEndSoc = fresh.reportedEndSoc ?: saved.reportedEndSoc,
            reportedWh = fresh.reportedWh ?: saved.reportedWh,
        ).takeIf { it != saved }
    }

    /** [noted] for a whole history. */
    fun noted(saved: List<Trip>, history: List<Trip>): List<Trip> {
        val byStart = history.sortedBy { it.startTs }
        return saved.filter { it.source != TripFile.SOURCE }.mapNotNull { t ->
            val near = byStart.filter { h -> abs(h.startTs - t.startTs) <= 60 || h.startOdo != null && t.startOdo != null && abs(h.startOdo - t.startOdo) <= 0.3 }
            near.filter { abs(it.distanceKm - t.distanceKm) <= 0.5 }.minByOrNull { abs(it.startTs - t.startTs) }?.let { noted(t, it) }
        }
    }

    /** What the trips from before [since] would become. Null when there are none to change. Only a preview. */
    fun plan(trips: List<Trip>, since: Long?, sizeKwh: Double?): TripRecalc.Plan? {
        if (since == null || sizeKwh == null) return null
        val old = trips.filter { it.startTs < since && !it.byLevel && it.source == "cloud" && it.socEntry == null }
        val changes = old.mapNotNull { t -> apply(t, sizeKwh)?.let { TripRecalc.Change(t, it, scaled = false) } }
        if (changes.isEmpty()) return null
        return TripRecalc.Plan(
            sizeKwh, sizeKwh, changes.groupBy { YearMonth.from(Stats.date(it.before.startTs)) }.map { (m, c) -> TripRecalc.Month(m, c) }.sortedByDescending { it.month },
            measured = 0, noLevel = old.count { it.kwh != null } - changes.count { it.before.kwh != null }, byLevel = true,
        )
    }

    /** A real trip that shows the difference: from and to in percent, the energy as reported and from the level. */
    data class Example(val from: Double, val to: Double, val reportedKwh: Double, val kwh: Double)

    /** The newest trip with a clearly too low value; null when there is none, or its picture would show nothing. */
    fun example(trips: List<Trip>, factor: Double, sizeKwh: Double): Example? = telling(trips).sortedByDescending { it.startTs }.firstNotNullOfOrNull { t ->
        val kwh = drop(t)!! / 100 * sizeKwh
        val reported = t.reportedWh!! / 1000 * factor
        Example(t.reportedStartSoc!!, t.reportedEndSoc!!, reported, kwh).takeIf { reported / kwh < LIMIT_REPORTED }
    }
}
