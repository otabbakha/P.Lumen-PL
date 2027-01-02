package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import kotlin.math.exp
import kotlin.math.roundToInt

/** Several trips with short pauses in between, shown as one. */
data class TripGroup(
    val trips: List<Trip>,
    /** Seconds of fast charging in the pause after each trip but the last; null without, empty when nobody looked. */
    val fastSec: List<Long?> = emptyList(),
) {
    val first get() = trips.first()
    val startTs get() = trips.first().startTs
    val endTs get() = trips.last().endTs
    val distanceKm get() = trips.sumOf { it.distanceKm }
    /** Several trips can use enough together to show it, although each on its own does not. */
    val kwh: Double? get() = if (trips.any { it.kwh != null } || trips.sumOf(::tinyDrop) >= SocLog.MIN_DROP) trips.mapNotNull { it.sumKwh }.sum() else null
    val fuelL: Double? get() = trips.mapNotNull { it.fuelL }.takeIf { it.isNotEmpty() }?.sum()
    /** Over the trips with a known energy use only, so a trip without one does not lower the average. */
    val kwhPer100: Double? get() = if (kwh == null) null else per100(trips.filter { it.sumKwh != null }) { it.sumKwh!! }
    val lPer100: Double? get() = per100(trips.filter { it.fuelL != null }) { it.fuelL!! }
    /** At least one energy value in it was calculated from the battery level (shown with "≈"). */
    val kwhEstimated: Boolean get() = trips.any { it.kwhEstimated || it.byLevel }
    /** Worked out from the level because the reported energy does not fit it, see [LevelUse]. */
    val byLevel: Boolean get() = trips.any { it.byLevel }
    /** At least one trip in it has no electric energy of its own: neither measured nor from the reported levels. */
    val kwhOpen: Boolean get() = trips.any { !ManualSoc.measured(it) && !it.byLevel && !it.reportedOff }
    /** The user typed in the battery levels. */
    val socManual: Boolean get() = trips.any { it.socEntry != null }
    val drivingSec get() = trips.sumOf { it.durationSec }
    /** Minutes from the first departure to the last arrival. */
    val wholeMin: Int get() = ((endTs - startTs) / 60.0).roundToInt()
    /** Minutes of them without a drive; adds up with the driving time as it is shown. Null without a stop, or with [STOOD_MIN] not reached. */
    val stoodMin: Int? get() = if (count < 2) null else (wholeMin - (drivingSec / 60.0).roundToInt()).takeIf { it >= STOOD_MIN }
    val startSoc get() = trips.first().startSoc
    val endSoc get() = trips.last().endSoc
    val altDiff: Double? get() = trips.mapNotNull { it.altDiff }.takeIf { it.isNotEmpty() }?.sum()
    val temp: Double? get() = trips.mapNotNull { it.temp }.takeIf { it.isNotEmpty() }?.average()
    val category get() = trips.first().category
    val count get() = trips.size
    val ids get() = trips.map { it.id }

    private fun tinyDrop(t: Trip) = LevelUse.tiny(t)?.let { it / t.packKwh!! * 100 } ?: 0.0

    private fun per100(with: List<Trip>, amount: (Trip) -> Double): Double? {
        val km = with.sumOf { it.distanceKm }
        return if (with.isEmpty() || km <= 0) null else with.sumOf(amount) / km * 100
    }

    private companion object { const val STOOD_MIN = 5 }
}

/** A stop at a fast charger on the way does not split a trip, also when it takes longer than the pause in Settings. */
internal object FastStop {
    /** The whole pause at most, in minutes ... */
    const val MAX_MIN = 120
    /** ... and what may pass after charging: whoever stays longer has arrived. */
    private const val AFTER_MIN = 30

    /** [pauseSec] between two drives, [afterSec] of them after charging; [pauseMin] from Settings, 0: never. */
    fun goesOn(pauseSec: Long, afterSec: Long, pauseMin: Int): Boolean =
        pauseMin > 0 && pauseSec <= MAX_MIN * 60L && afterSec <= maxOf(AFTER_MIN, pauseMin) * 60L

    /** When charging ended, seen from a drive that begins at [drive]: the readings can be behind. */
    fun end(c: Charge, drive: Long): Long = minOf(c.chargeEndTs ?: c.endTs ?: drive, drive)

    /** Without an end only a charge that began in the pause after [parked], or just before, belongs to it: not one of long ago. */
    fun belongs(c: Charge, parked: Long): Boolean = c.chargeEndTs != null || c.endTs != null || c.startTs >= parked - 600

    /** How long it charged; null while that is not known. */
    fun seconds(c: Charge): Long? = (c.chargeEndTs ?: c.endTs)?.let { it - (c.chargeStartTs ?: c.startTs) }?.takeIf { it >= 60 }
}

data class WeekGroup<T>(val year: Int, val week: Int, val from: LocalDate, val to: LocalDate, val items: List<T>)

data class PeriodStats(
    val distanceKm: Double, val trips: Int, val kwh: Double, val fuelL: Double,
    val kwhPer100: Double?, val lPer100: Double?, val cost: Double, val costPer100: Double?,
    val kmPerTrip: Double?, val elevationGain: Double, val byCategory: Map<TripCategory, Double>,
    val hasCost: Boolean = cost > 0,
    /** At least one energy value in it was calculated from the battery level (shown with "≈"). */
    val kwhEstimated: Boolean = false,
    /** Trips from a file without consumption: they are in the kilometres, but not in energy and cost. */
    val withoutUse: Int = 0,
)

/** Without a [charge] there is no beginning, and nothing is counted: imported trips are not one battery charge. */
data class SinceLastCharge(
    val charge: Charge?, val drivenKm: Double, val socUsed: Double?, val kwhUsed: Double?, val kwhPer100: Double?,
    /** At least a part of the energy is an estimate, see [Stats.energyUsed]. */
    val rough: Boolean = false,
    /** When the first trip after it began, or the end of the charge; 0 without a charge. */
    val from: Long = 0,
)

/** Consumption against the own [average] (per 100 km): at the same outside temperature, or of the last 30 days. */
data class Versus(val average: Double, val pct: Double, val sameTemperature: Boolean) {
    /** −1 = clearly less, 1 = clearly more, 0 = about the same (within 3 %). */
    val verdict get() = if (pct < -3) -1 else if (pct > 3) 1 else 0
}

data class Cycle(
    val charge: Charge, val next: Charge?, val drivenKm: Double, val socUsed: Double?, val kwhUsed: Double?,
    val kwhPer100: Double?, val estimateKm: Double?, val days: Double,
    /** At least a part of the energy is an estimate, see [Stats.energyUsed]. */
    val rough: Boolean = false,
    /** The kilometres and the battery level used can belong together, see [Stats.fits]. Otherwise it counts in no average. */
    val fits: Boolean = true,
) {
    /** Positive = got further than estimated. */
    val scorePct: Double? get() = estimateKm?.takeIf { it > 0 }?.let { (drivenKm - it) / it * 100 }
}

data class DayBar(val date: LocalDate, val km: Double)

object Stats {
    val zone: ZoneId get() = ZoneId.systemDefault()
    fun date(ts: Long): LocalDate = Instant.ofEpochSecond(ts).atZone(zone).toLocalDate()

    /** Merges consecutive trips separated by less than [pauseMin] minutes (newest first in, newest first out). */
    fun merge(trips: List<Trip>, pauseMin: Int, charges: List<Charge> = emptyList()): List<TripGroup> {
        val asc = trips.sortedBy { it.startTs }
        val fast = if (pauseMin > 0) charges.filter { it.kind == "charge" && it.dc == true }.sortedBy { it.startTs } else emptyList()
        // Both are in order: charges from before a pause are not looked at again.
        var next = 0
        val out = mutableListOf<Pair<MutableList<Trip>, MutableList<Long?>>>()
        for (t in asc) {
            val last = out.lastOrNull()?.first?.last()
            val pause = if (last == null) -1 else t.startTs - last.endTs
            if (last == null || pauseMin <= 0 || pause < 0 || t.category != last.category || pause > maxOf(FastStop.MAX_MIN, pauseMin) * 60L) { out += mutableListOf(t) to mutableListOf(); continue }
            while (next < fast.size && FastStop.end(fast[next], t.startTs) <= last.endTs) next++
            val stop = (next until fast.size).asSequence().map { fast[it] }.takeWhile { it.startTs < t.startTs }.filter { it.vehicleId == t.vehicleId && FastStop.end(it, t.startTs) > last.endTs && FastStop.belongs(it, last.endTs) }.toList()
            if (pause <= pauseMin * 60L || stop.isNotEmpty() && FastStop.goesOn(pause, t.startTs - stop.maxOf { FastStop.end(it, t.startTs) }, pauseMin)) {
                out.last().first += t
                out.last().second += stop.mapNotNull { FastStop.seconds(it) }.takeIf { it.isNotEmpty() }?.sum()
            } else out += mutableListOf(t) to mutableListOf()
        }
        return out.map { (trips, fast) -> TripGroup(trips, fast) }.reversed()
    }

    fun <T> byWeek(items: List<T>, ts: (T) -> Long): List<WeekGroup<T>> =
        items.groupBy { val d = date(ts(it)); d.get(IsoFields.WEEK_BASED_YEAR) * 100 + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }
            .map { (k, list) ->
                val d = date(ts(list.first()))
                val from = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                WeekGroup(k / 100, k % 100, from, from.plusDays(6), list)
            }
            .sortedByDescending { it.year * 100 + it.week }

    /**
     * Statistics of a period, calculated like the dashboard: consumption only over trips with a
     * known energy use, costs only over trips with a known cost (cost per 100 km over those
     * kilometres), elevation = sum of the climbs. A trip's electricity costs the price of the
     * charge before it (that charge's own tariff), else [fallbackKwh]. [groups]: all trips as the
     * user has them merged, see [merge]; trips are counted like that, everything else is per stored trip.
     */
    fun period(groups: List<TripGroup>, charges: List<Charge>, from: LocalDate, toExclusive: LocalDate, fallbackKwh: Double, pricePerL: Double): PeriodStats =
        summary(tripsIn(groups.flatMap { it.trips }, from, toExclusive), countIn(groups, from, toExclusive), charges, fallbackKwh, pricePerL)

    /** Trips as shown to the user: merged ones are one, on the day they start. */
    fun countIn(groups: List<TripGroup>, from: LocalDate, toExclusive: LocalDate): Int =
        groups.count { val d = date(it.startTs); !d.isBefore(from) && d.isBefore(toExclusive) }

    /** The same for exactly these trips, shown to the user as [count]. */
    fun summary(sel: List<Trip>, count: Int, charges: List<Charge>, fallbackKwh: Double, pricePerL: Double): PeriodStats {
        val homeCharges = charges.filter { it.kind == "charge" && it.pricePerKwh != null }.sortedBy { it.startTs }
        val km = sel.sumOf { it.distanceKm }
        val withKwh = sel.filter { it.sumKwh != null && it.distanceKm > 0 }
        val withFuel = sel.filter { it.fuelL != null && it.distanceKm > 0 }
        val kwh = withKwh.sumOf { it.sumKwh!! }
        val fuel = withFuel.sumOf { it.fuelL!! }
        val kmKwh = withKwh.sumOf { it.distanceKm }
        val kmFuel = withFuel.sumOf { it.distanceKm }
        var cost = 0.0; var kmCost = 0.0
        sel.forEach { t ->
            tripCost(t, homeCharges, fallbackKwh, pricePerL)?.let { cost += it; kmCost += t.distanceKm }
        }
        return PeriodStats(
            distanceKm = km, trips = count, kwh = kwh, fuelL = fuel,
            kwhPer100 = if (kmKwh > 0) kwh / kmKwh * 100 else null,
            lPer100 = if (kmFuel > 0) fuel / kmFuel * 100 else null,
            cost = cost, costPer100 = if (kmCost > 0) cost / kmCost * 100 else null,
            kmPerTrip = if (count > 0) km / count else null,
            elevationGain = sel.sumOf { (it.altDiff ?: 0.0).coerceAtLeast(0.0) },
            byCategory = TripCategory.entries.associateWith { c -> sel.filter { it.category == c }.sumOf { it.distanceKm } },
            hasCost = kmCost > 0,
            kwhEstimated = withKwh.any { it.kwhEstimated || it.byLevel },
            withoutUse = sel.count { it.source == TripFile.SOURCE && it.kwh == null && it.fuelL == null },
        )
    }

    /** Cost of one trip, or null when its energy use is unknown. [homeCharges] sorted by start, oldest first. */
    fun tripCost(t: Trip, homeCharges: List<Charge>, fallbackKwh: Double, pricePerL: Double): Double? {
        val kwh = t.sumKwh
        if (kwh == null && t.fuelL == null) return null
        val price = homeCharges.lastOrNull { it.startTs <= t.startTs }?.pricePerKwh ?: fallbackKwh
        return (kwh ?: 0.0) * price + (t.fuelL ?: 0.0) * pricePerL
    }

    fun monthRange(year: Int, month: Int): Pair<LocalDate, LocalDate> {
        val from = LocalDate.of(year, month, 1)
        return from to from.plusMonths(1)
    }

    /**
     * Kilometres between two mileages. The mileage counts every kilometre, also of trips that are
     * not in the history (yet); without one on either side, the [trips] have to do.
     */
    fun kmBetween(from: Double?, to: Double?, trips: () -> List<Trip>): Double =
        if (from != null && to != null && to >= from) Math.round((to - from) * 10) / 10.0 else trips().sumOf { it.distanceKm }

    /** Plugged in without gaining anything is not a charge: the count goes on. */
    private fun charged(c: Charge) = c.socStart == null || c.socEnd == null || c.socEnd > c.socStart || (c.kwh ?: 0.0) > 0

    /** The car does not move while plugged in, so the mileage at the plug-in is that at the end of charging. [full]: see [fullKwh]. */
    fun sinceLastCharge(trips: List<Trip>, charges: List<Charge>, socNow: Double?, full: Double?, odoNow: Double? = null): SinceLastCharge {
        val last = charges.filter { it.kind == "charge" && charged(it) }.maxByOrNull { it.startTs }
            ?: return SinceLastCharge(null, 0.0, null, null, null)
        val after = border(last)
        val seg = trips.filter { middle(it) >= after }
        val km = kmBetween(last.odometerKm, odoNow) { seg }
        val used = last.socEnd?.let { e -> socNow?.let { (e - it).coerceAtLeast(0.0) } }
        val e = energyUsed(seg, km, used, full)
        return SinceLastCharge(last, km, used, e?.kwh, e?.per100, e?.rough == true, begin(seg, last.endTs ?: last.startTs))
    }

    /**
     * A trip belongs to the time between two charges in which its middle lies: the history lets some begin
     * seconds before the charger is said to be done. Nobody drives while charging, so in there the middle
     * of the charge decides.
     */
    private fun middle(t: Trip) = t.startTs + (t.endTs - t.startTs) / 2
    private fun border(c: Charge) = c.startTs + ((c.endTs ?: c.startTs) - c.startTs) / 2
    private fun begin(seg: List<Trip>, chargeEnd: Long) = minOf(chargeEnd, seg.minOfOrNull { it.startTs } ?: chargeEnd)

    /** Energy the trip history measured for this trip, not worked out from the battery level. */
    fun measured(t: Trip): Boolean = t.kwh != null && !t.kwhEstimated && t.source != "live"

    class Used(val kwh: Double, val per100: Double?, val rough: Boolean)

    /**
     * Energy used over [km] with the [trips] in between: what the trips measured, as the trip list
     * shows it, when those with a value make up nearly all kilometres (moving the car once does not
     * spoil it). With estimated trips among them it is rough, but still the sum the trip list shows. Otherwise the
     * battery percents × [full] (see [fullKwh]), which is also rough: a percent does not hold the same energy at every level.
     */
    fun energyUsed(trips: List<Trip>, km: Double, socUsed: Double?, full: Double?): Used? {
        val sure = trips.filter(::measured)
        val own = sure.sumOf { it.distanceKm }
        val all = maxOf(km, trips.sumOf { it.distanceKm }) * 0.95
        if (own > 0 && own >= all) {
            val kwh = sure.sumOf { it.kwh!! }
            return Used(kwh, if (km >= JUDGE_KM) kwh / own * 100 else null, rough = false)
        }
        val known = trips.filter { it.sumKwh != null && it.source != "live" }
        val ownKm = known.sumOf { it.distanceKm }
        if (ownKm > 0 && ownKm >= all) {
            val kwh = known.sumOf { it.sumKwh!! }
            return Used(kwh, if (km >= JUDGE_KM) kwh / ownKm * 100 else null, rough = true)
        }
        if (socUsed == null || full == null) return null
        val kwh = socUsed / 100 * full
        return Used(kwh, if (km >= JUDGE_KM) kwh / km * 100 else null, rough = true)
    }

    /**
     * kWh the trips measure for 100 % of battery level, from the last 12 months; null below 30 % in
     * all. Only this fits the consumption of the same trips: the size measured at rest is smaller.
     * Trips without a reading between them share one: the first has the level before, the last the
     * one after. Small drops say too little in whole percents. A stretch that comes out far above
     * [capacityKwh] had a charge in it that the readings do not show, and is left out.
     */
    fun tripPackKwh(trips: List<Trip>, before: Long, capacityKwh: Double?): Double? {
        var drop = 0.0; var kwh = 0.0
        var start: Double? = null; var sum: Double? = 0.0
        trips.filter { it.startTs in (before - 365 * 86400L) until before }.sortedBy { it.startTs }.forEach { t ->
            if (t.startSoc != null) { start = t.startSoc; sum = 0.0 }
            sum = if (measured(t)) sum?.plus(t.kwh!!) else null
            val end = t.endSoc ?: return@forEach
            val from = start; val used = sum
            val fits = from != null && used != null && (capacityKwh == null || used / (from - end) * 100 <= capacityKwh * PACK_LIMIT)
            if (fits && from - end >= 5) { drop += from - end; kwh += used }
            start = null
        }
        return if (drop >= 30) (kwh / drop * 100).takeIf { it > 0 } else null
    }

    /**
     * kWh to count for 100 % where the battery level has to do: what the trips measure, so that estimates stand
     * beside measured trips on the same scale; without it the [capacityKwh]. Estimated trips never count for it.
     * [fixed]: always [capacityKwh], when it was typed in or the trips of this car measure too little.
     */
    fun fullKwh(trips: List<Trip>, now: Long, capacityKwh: Double?, fixed: Boolean): Double? = (if (fixed) null else packNow(trips, now, capacityKwh)) ?: capacityKwh

    /** [tripPackKwh] up to [now], rounded so that one more trip does not change every estimate a little. */
    fun packNow(trips: List<Trip>, now: Long, capacityKwh: Double?): Double? = tripPackKwh(trips, now + 1, capacityKwh)?.let { Math.round(it * 10) / 10.0 }

    /** Trips measure up to about 1.3 times the size worked out at rest; beyond this it is not one stretch any more. */
    private const val PACK_LIMIT = 1.6

    /** Own consumption at a temperature and the battery size that fits it. */
    data class OwnUse(val per100: Double, val packKwh: Double?)

    /** From measured trips when there are enough of them, otherwise from all, with [capacityKwh]. */
    fun ownUse(trips: List<Trip>, capacityKwh: Double?, temp: Double?, before: Long): OwnUse? {
        val pack = tripPackKwh(trips, before, capacityKwh)
        val per100 = if (pack == null) null else consumptionAt(trips.filter(::measured), temp, before)
        return if (per100 != null) OwnUse(per100, pack) else consumptionAt(trips, temp, before)?.let { OwnUse(it, capacityKwh) }
    }

    /** Charge-to-charge cycles, newest first. The running cycle ends "now" with the current state of charge. [full]: see [fullKwh]. */
    fun cycles(trips: List<Trip>, charges: List<Charge>, socNow: Double?, full: Double?, now: Long, odoNow: Double? = null): List<Cycle> {
        val asc = charges.filter { it.kind == "charge" && it.endTs != null && charged(it) }.sortedBy { it.startTs }
        val average = averageUse(trips)
        return asc.mapIndexed { i, c ->
            val next = asc.getOrNull(i + 1)
            val from = c.endTs ?: c.startTs
            val to = next?.startTs ?: now
            val seg = trips.filter { middle(it) in border(c) until (next?.let(::border) ?: Long.MAX_VALUE) }
            val km = kmBetween(c.odometerKm, if (next != null) next.odometerKm else odoNow) { seg }
            val endSoc = next?.socStart ?: socNow
            val used = c.socEnd?.let { e -> endSoc?.let { (e - it).coerceAtLeast(0.0) } }
            val e = energyUsed(seg, km, used, full)
            // Compared only when both sides are measured.
            val cons = if (e == null || e.rough) null
                else begin(seg, from).let { b -> consumptionAt(trips.filter { it.startTs < b && measured(it) }, seg.mapNotNull { it.temp }.takeIf { it.isNotEmpty() }?.average(), b) }
            val est = if (e?.per100 != null && cons != null && cons > 0) km * e.per100 / cons else null
            Cycle(c, next, km, used, e?.kwh, e?.per100, est, (to - from) / 86400.0, e?.rough == true, fits(km, used, full, average))
        }.reversed()
    }

    /** Consumption per 100 km over all trips, the measured ones when there are any. */
    private fun averageUse(trips: List<Trip>): Double? {
        val known = trips.filter { it.distanceKm > 0 && it.sumKwh != null }
        val from = known.filter(::measured).ifEmpty { known }
        val km = from.sumOf { it.distanceKm }
        return if (km > 0) (from.sumOf { it.sumKwh!! } / km * 100).takeIf { it > 0 } else null
    }

    /**
     * Whether [km] and the battery level [used] (%) can belong to one battery charge. With a charge missing in
     * between, many kilometres meet a few percent. From 0.6 to 1.6 times the [average] consumption is possible,
     * and a level in whole percents can be off by one. Without an average or a battery size nothing speaks against it.
     */
    fun fits(km: Double, used: Double?, packKwh: Double?, average: Double?): Boolean {
        if (used == null || packKwh == null || packKwh <= 0 || average == null) return true
        val expected = km * average / packKwh
        return used + 1 >= expected * 0.6 && used - 1 <= expected * 1.6
    }

    /** The [cycles] that count for the average consumption: a rough one only when it can be true. */
    fun counted(cycles: List<Cycle>): List<Cycle> = cycles.filter { it.kwhPer100 != null && it.drivenKm > 0 && (!it.rough || it.fits) }

    /** Kilometres from one charge to the next, over the finished cycles. */
    fun kmPerCharge(cycles: List<Cycle>): Double? = cycles.filter { it.next != null && it.fits }.map { it.drivenKm }.average().takeIf { !it.isNaN() }

    /**
     * Own consumption (kWh/100 km) at [temp] from earlier trips of the last 12 months: weighted by
     * distance and softly by temperature distance (Gaussian, σ = 4 °C). Null below 25 km of data.
     */
    fun consumptionAt(trips: List<Trip>, temp: Double?, before: Long): Double? = consumptionFrom(trips, temp, before)?.first

    /** [consumptionAt], and the kilometres it rests on (those at other temperatures count for less). */
    fun consumptionFrom(trips: List<Trip>, temp: Double?, before: Long): Pair<Double, Double>? {
        val sel = trips.filter { it.startTs in (before - 365 * 86400L) until before && ((it.kwh ?: 0.0) > 0 || it.byLevel && it.kwh != null) && it.distanceKm >= 2 }
        if (temp != null) {
            var num = 0.0; var den = 0.0
            sel.filter { it.temp != null }.forEach { t ->
                val w = exp(-((t.temp!! - temp) / 4.0).let { it * it })
                num += w * t.kwh!!; den += w * t.distanceKm
            }
            if (den >= 25) return num / den * 100 to den
        }
        val km = sel.sumOf { it.distanceKm }
        return if (km >= 25) sel.sumOf { it.kwh!! } / km * 100 to km else null
    }

    /** Own range estimate in km from the state of charge and the own consumption at the current temperature, see [ownUse]. */
    fun ownRange(trips: List<Trip>, soc: Double?, capacityKwh: Double?, temp: Double?, now: Long): Pair<Double, Double>? {
        val own = ownUse(trips, capacityKwh, temp, now + 1) ?: return null
        if (soc == null || own.packKwh == null || own.per100 <= 0) return null
        return soc / 100 * own.packKwh / own.per100 * 100 to own.per100
    }

    /** Efficiency of one trip compared with the own average at its temperature (+ = more efficient). [history] with comparable energy (see [TripEnergy]). */
    fun ecoPct(group: TripGroup, history: List<Trip>): Double? {
        val ids = group.ids.filter { it != 0L }.toSet()
        val same = if (ids.isEmpty()) emptyMap() else history.filter { it.id in ids }.associateBy { it.id }
        val per = TripGroup(group.trips.map { same[it.id] ?: it }).kwhPer100 ?: return null
        if (group.distanceKm < 2) return null
        val expected = consumptionAt(history, group.temp, group.startTs) ?: return null
        return (expected - per) / expected * 100
    }

    /** A trip against the own average, seen as consumption: [pct] above zero used more. Below 5 % either way it is as usual. */
    data class VsUsual(val pct: Double) {
        val usual: Boolean get() = kotlin.math.abs(pct) < 5
        val less: Boolean get() = pct < 0
    }

    /** [ecoPct] the way the app shows it, everywhere with the same sign. */
    fun vsUsual(group: TripGroup, history: List<Trip>): VsUsual? = ecoPct(group, history)?.let { VsUsual(-it) }

    /** Temperature bands for "consumption by temperature" (°C, lower bound inclusive). */
    val tempBands: List<Pair<String, ClosedFloatingPointRange<Double>>> = listOf(
        "< 0" to -100.0..-0.000001, "0–10" to 0.0..9.999999, "10–20" to 10.0..19.999999,
        "20–30" to 20.0..29.999999, "> 30" to 30.0..100.0,
    )

    /** Below this distance (km) and battery use (%) since the charge, its consumption says too little to be judged; up to [ROUGH_KM] only roughly. */
    const val JUDGE_KM = 5.0
    const val JUDGE_SOC = 3.0
    const val ROUGH_KM = 15.0

    /**
     * [per100] (kWh or, with [fuel], L per 100 km since the charge or refuel at [since]) against the
     * trips before it: those of the last 12 months in the same temperature band, or without enough of
     * them all of the 30 days before. The temperature is that of the trips since then, otherwise
     * [outside]. Null without enough earlier trips. [per100] is measured, so for energy only
     * measured trips count.
     */
    fun versusOwn(trips: List<Trip>, since: Long, per100: Double, outside: Double?, fuel: Boolean): Versus? {
        fun used(t: Trip) = if (fuel) t.fuelL else t.kwh
        fun average(sel: List<Trip>): Double? {
            val km = sel.sumOf { it.distanceKm }
            return if (tooFew(sel.size, km)) null else (sel.sumOf { used(it)!! } / km * 100).takeIf { it > 0 }
        }
        val now = trips.filter { it.startTs >= since && it.temp != null && it.distanceKm > 0 }
        val km = now.sumOf { it.distanceKm }
        val temp = if (km > 0) now.sumOf { it.temp!! * it.distanceKm } / km else outside
        val before = trips.filter { it.startTs < since && it.startTs >= since - 365 * 86400L && it.distanceKm >= 5 && (used(it) ?: 0.0) > 0 && (fuel || measured(it)) }
        val i = temp?.let(::tempBand)
        val same = if (i == null) null else average(before.filter { t -> t.temp?.let(::tempBand) == i })
        val avg = same ?: average(before.filter { it.startTs >= since - 30 * 86400L }) ?: return null
        return Versus(avg, (per100 - avg) / avg * 100, same != null)
    }

    /** From so many trips and kilometres on, their average says something; a single trip can be off by a third from whole battery percents alone. */
    const val ENOUGH_TRIPS = 3
    const val ENOUGH_KM = 25.0
    fun tooFew(trips: Int, km: Double): Boolean = trips < ENOUGH_TRIPS || km < ENOUGH_KM

    /** Average consumption ([per100]) in a temperature band; [trips] as the user has them merged. */
    data class TempUse(val per100: Double, val trips: Int, val km: Double) {
        val thin: Boolean get() = tooFew(trips, km)
    }

    /** Position in [tempBands]. */
    internal fun tempBand(temp: Double): Int = when { temp < 0 -> 0; temp < 10 -> 1; temp < 20 -> 2; temp < 30 -> 3; else -> 4 }

    /**
     * Average consumption per outside-temperature band, from trips of at least 5 km since [from]
     * (null = all). kWh/100 km, or L/100 km when [fuel] is true. Null for a band without data; a band
     * with few trips stays in, marked as [TempUse.thin], and is shown without its value.
     */
    fun byTemperature(groups: List<TripGroup>, from: Long?, fuel: Boolean): List<TempUse?> {
        val sel = groups.map { g -> g.trips.filter { it.distanceKm >= 5 && it.temp != null && (from == null || it.startTs >= from) && (if (fuel) it.fuelL != null else it.kwh != null) } }
        return tempBands.map { (_, range) ->
            val parts = sel.map { l -> l.filter { it.temp!! in range } }.filter { it.isNotEmpty() }
            val band = parts.flatten()
            val km = band.sumOf { it.distanceKm }
            if (km <= 0) null else TempUse(band.sumOf { if (fuel) it.fuelL!! else it.kwh!! } / km * 100, parts.size, km)
        }
    }

    /** Neighbouring bands without any trip, as one: "> 10", "< 0", "0–20". Keyed by the first of them; empty when no band has data. */
    fun tempGaps(bands: List<TempUse?>): Map<Int, String> {
        if (bands.all { it == null }) return emptyMap()
        val firsts = bands.indices.filter { bands[it] == null && (it == 0 || bands[it - 1] != null) }
        return firsts.associateWith { from ->
            val to = (from..bands.lastIndex).takeWhile { bands[it] == null }.last()
            when {
                from == 0 -> "< ${to * 10}"
                to == bands.lastIndex -> "> ${(from - 1) * 10}"
                else -> "${(from - 1) * 10}–${to * 10}"
            }
        }
    }

    /** The value of a full bar: the highest average, as [shown], that rests on enough trips. */
    fun fullBar(bands: List<TempUse?>, shown: (Double) -> Double = { it }): Double =
        bands.filterNotNull().filter { !it.thin }.maxOfOrNull { shown(it.per100) }?.takeIf { it > 0 } ?: 1.0

    /** There are trips, but no band has enough of them for an average. */
    fun noAverageYet(bands: List<TempUse?>): Boolean = bands.any { it != null } && bands.all { it == null || it.thin }

    /** The band with the lowest consumption, when at least two rest on enough trips. */
    fun bestBand(bands: List<TempUse?>): Int? {
        val sure = bands.indices.filter { bands[it]?.thin == false }
        return if (sure.size < 2) null else sure.minByOrNull { bands[it]!!.per100 }
    }

    fun perDay(trips: List<Trip>, days: Int, today: LocalDate): List<DayBar> {
        val byDay = trips.groupBy { date(it.startTs) }.mapValues { (_, v) -> v.sumOf { it.distanceKm } }
        return (days - 1 downTo 0).map { today.minusDays(it.toLong()) }.map { DayBar(it, byDay[it] ?: 0.0) }
    }

    /**
     * Real and estimated range at 100 % from finished cycles that used at least 5 %. Both from the same
     * cycles, those with an estimate; without any there is only the real one.
     */
    fun rangeAt100(cycles: List<Cycle>): Pair<Double?, Double?> {
        val done = cycles.filter { it.next != null && it.fits && (it.socUsed ?: 0.0) >= 5 }
        val withEst = done.filter { it.estimateKm != null }
        val sel = withEst.ifEmpty { done }
        val used = sel.sumOf { it.socUsed!! }
        if (used <= 0) return null to null
        return sel.sumOf { it.drivenKm } / used * 100 to if (withEst.isEmpty()) null else sel.sumOf { it.estimateKm!! } / used * 100
    }

    /**
     * Average speed while driving (km/h). A trip put together from several parts of the history, or taken from
     * a file, can have the time in between in it: over half an hour below 5 km/h is standing, not driving.
     */
    fun avgSpeed(trips: List<Trip>): Double? {
        val drives = trips.filter { it.durationSec <= 1800 || it.distanceKm / (it.durationSec / 3600.0) >= 5 }
        val h = drives.sumOf { it.durationSec } / 3600.0
        return if (h > 0) drives.sumOf { it.distanceKm } / h else null
    }

    fun tripsIn(trips: List<Trip>, from: LocalDate, toExclusive: LocalDate) =
        trips.filter { val d = date(it.startTs); !d.isBefore(from) && d.isBefore(toExclusive) }

    fun cyclesIn(cycles: List<Cycle>, from: LocalDate, toExclusive: LocalDate) =
        cycles.filter { val d = date(it.charge.startTs); !d.isBefore(from) && d.isBefore(toExclusive) }
}
