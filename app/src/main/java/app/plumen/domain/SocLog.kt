package app.plumen.domain

import app.plumen.db.Trip
import java.util.Locale

/** One reading of the battery level: when the car reported it, whether it was charging or preconditioning, the mileage (km), the temperature outside (°C) and the remaining charging time the car reported (s). */
data class SocPoint(
    val ts: Long, val soc: Double, val charging: Boolean = false, val precond: Boolean = false, val odo: Double? = null, val load: BatteryLoad? = null, val temp: Double? = null,
    val leftSec: Long? = null,
)

/**
 * What the car says about the energy in the battery, exactly as reported (Wh, no correction factor):
 * the energy left, the capacity, its health in %, and the time of these values. Only collected so
 * far, to find out whether they are a better base for the estimate than the level in percent.
 */
data class BatteryLoad(val residualWh: Double?, val capacityWh: Double?, val healthPct: Double?, val at: Long? = null)

/**
 * Battery levels from the status readings of the last days, kept only on the phone. Used to
 * calculate the energy of trips for which the trip history has no consumption, the way the
 * battery level drops between the last reading before a trip and the first one after it.
 */
object SocLog {
    const val KEY = "soc_log"
    /** Only the temperature outside, for cars that report no battery level. */
    const val TEMP_KEY = "temp_log"
    /** Kept for a problem report. */
    const val KEEP_SEC = 14 * 86400L
    /** What the app calculates with, see [recent]. */
    const val USE_SEC = 7 * 86400L
    /** The first reading after a trip must not be later than this. */
    const val MAX_GAP_SEC = 3600L
    /**
     * The last reading before a trip is often old: a parked car sleeps and reports nothing until it
     * is used again. The mileage proves that nothing was driven in between, so then any age is fine.
     * Without a mileage on either side, the reading may be at most this old.
     */
    const val MAX_PARKED_SEC = 3 * 86400L
    /** Mileage of a reading and of the trip history may differ by this much (km). */
    const val ODO_TOLERANCE_KM = 1.0
    /** Mileage and battery level have their own times; further apart than this they do not belong together. */
    const val ODO_MAX_AGE_SEC = 300L
    /** The car may report its last level shortly before the history ends the trip. */
    const val END_TOLERANCE_SEC = 120L
    /** Below this drop (in %) a single trip gets no energy value: 1 % is almost half a kWh. */
    const val MIN_DROP = 2.0
    /** Trips shorter than this are not calculated. */
    const val MIN_KM = 1.0
    /** Charged right before or after a trip, its readings on the road must cover at least this part of the way. */
    const val MIN_SEEN = 0.75

    fun decode(s: String?): List<SocPoint> =
        s.orEmpty().split(';').mapNotNull { e ->
            val p = e.split(',')
            if (p.size < 2) return@mapNotNull null
            val ts = p[0].toLongOrNull() ?: return@mapNotNull null
            val soc = p[1].toDoubleOrNull() ?: return@mapNotNull null
            SocPoint(ts, soc, p.getOrNull(2) == "1", p.getOrNull(3) == "1", p.getOrNull(4)?.toDoubleOrNull(), decodeLoad(p.drop(5)), p.getOrNull(9)?.toDoubleOrNull(), p.getOrNull(10)?.toLongOrNull())
        }

    private fun decodeLoad(p: List<String>): BatteryLoad? {
        fun n(i: Int) = p.getOrNull(i)?.toDoubleOrNull()
        if (n(0) == null && n(1) == null && n(2) == null) return null
        return BatteryLoad(n(0), n(1), n(2), p.getOrNull(3)?.toLongOrNull())
    }

    private fun encodeRest(p: SocPoint): String {
        fun n(v: Double?) = v?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()
        val l = p.load
        return (listOf(n(p.odo), n(l?.residualWh), n(l?.capacityWh), n(l?.healthPct), l?.at?.toString().orEmpty(), n(p.temp), p.leftSec?.toString().orEmpty()))
            .dropLastWhile { it.isEmpty() }.joinToString("") { ",$it" }
    }

    /** The newest [n] readings with energy values for a problem report, newest first, without times. */
    fun summary(list: List<SocPoint>, n: Int = 20): List<String> = list.filter { it.load != null }.takeLast(n).reversed().map(::text)

    /** Every reading of the last [KEEP_SEC], newest first, each with its time as [time] writes it. */
    fun all(list: List<SocPoint>, now: Long, time: (Long) -> String): List<String> =
        list.filter { it.ts >= now - KEEP_SEC }.sortedByDescending { it.ts }.map { time(it.ts) + " · " + text(it) }

    private fun text(p: SocPoint): String {
        fun v(x: Double?) = x?.let { String.format(Locale.US, "%.1f", it) } ?: "–"
        val l = p.load
        return "level ${v(p.soc)} % · residual ${v(l?.residualWh)} Wh · capacity ${v(l?.capacityWh)} Wh · health ${v(l?.healthPct)} %" +
            " · energy time ${l?.at?.let { "${it - p.ts} s" } ?: "–"}" + if (p.charging) " · charging · remaining ${p.leftSec?.let { "${it / 60} min" } ?: "–"}" else ""
    }

    fun encode(list: List<SocPoint>): String =
        list.joinToString(";") { "${it.ts},${String.format(Locale.US, "%.1f", it.soc)},${if (it.charging) 1 else 0},${if (it.precond) 1 else 0}" + encodeRest(it) }

    /**
     * [list] with [p] added at the end. Readings older than 14 days are dropped, except the newest of
     * them: it is the level a car was parked with that has not reported since. A reading that is not
     * newer than the last one is ignored, so the log never runs backwards.
     */
    fun add(list: List<SocPoint>, p: SocPoint, now: Long): List<SocPoint> {
        val sorted = list.sortedBy { it.ts }
        val all = if ((sorted.lastOrNull()?.ts ?: Long.MIN_VALUE) >= p.ts) sorted else sorted + p
        return since(all, now - KEEP_SEC)
    }

    /**
     * The part of the log the app calculates with: 7 days. The older ones are only for a problem
     * report, so that keeping them does not change any calculated value.
     */
    fun recent(list: List<SocPoint>, now: Long): List<SocPoint> = since(list.sortedBy { it.ts }, now - USE_SEC)

    /** From [from] on, with the newest reading before it. */
    private fun since(sorted: List<SocPoint>, from: Long) = sorted.drop((sorted.count { it.ts < from } - 1).coerceAtLeast(0))

    /** The mileage for a reading taken at [ts], or null when the car reported it at another time. */
    fun mileageAt(ts: Long, odo: Double?, odoAt: Long?): Double? =
        odo?.takeIf { odoAt != null && kotlin.math.abs(odoAt - ts) <= ODO_MAX_AGE_SEC }

    /** Battery levels around a trip (only real readings, so null inside a chain) and its energy. */
    data class Estimate(val startSoc: Double?, val endSoc: Double?, val kwh: Double?)

    /**
     * Estimates for [trips] from [log], by trip id. Trips with no reading between them form a
     * chain: the battery level can only be read before the first and after the last, so the drop
     * belongs to the whole chain. Its energy, minus what the trip history measured for trips of the
     * chain, is shared out by kilometres among the trips without a measured value, so the trips
     * together never use more than the battery lost.
     *
     * The readings: the last at or before the start and the first after the end (at most an hour
     * later), each with the mileage the trip starts or ends with. A difference means that the trip
     * history lacks a trip, whose energy must not go to this one. Nothing when the car charged in between, when it was preconditioning
     * before leaving (that energy is not the trip's), or when the level did not drop. Where the reading at
     * one end was taken while charging, the readings on the road count, see [drop]. The energy
     * only from a drop of [MIN_DROP] % on.
     */
    fun estimateAll(log: List<SocPoint>, trips: List<Trip>, capacityKwh: Double?): Map<Long, Estimate> {
        val out = HashMap<Long, Estimate>()
        chains(log, trips.sortedBy { it.startTs }).forEach { chain ->
            // No estimate possible (any more): an earlier one is removed.
            val none = { chain.filter { !imported(it) && (it.kwhEstimated || it.startSoc != null || it.endSoc != null) }.forEach { out[it.id] = Estimate(null, null, null) } }
            val first = chain.first(); val last = chain.last()
            // No reading before or after (not yet, or an older log came back from a backup): leave as is.
            val before = log.lastOrNull { it.ts <= first.startTs } ?: return@forEach
            // Shortly before the end it only counts when the car was there already.
            val seen = log.firstOrNull { it.ts >= endOf(last) && (it.ts >= last.endTs || sameMileage(it.odo, last.endOdo) != false) } ?: return@forEach
            // Where the trip ended the level was lower already: the car charged since, whatever it says about that.
            val after = log.lastOrNull { it.ts > before.ts && it.ts < seen.ts && !it.charging && sameMileage(it.odo, last.endOdo) == true }?.takeIf { it.soc < seen.soc } ?: seen
            val sameStart = sameMileage(before.odo, first.startOdo)
            val tooOld = sameStart == null && first.startTs - before.ts > MAX_PARKED_SEC
            if (tooOld || sameStart == false || sameMileage(after.odo, last.endOdo) == false || missingKm(chain) || after.ts - last.endTs > MAX_GAP_SEC ||
                log.any { it.ts > before.ts && it.ts < after.ts && it.charging } || before.precond) {
                none(); return@forEach
            }
            val fall = drop(log, before, after, first, last)?.takeIf { it.percent > 0 } ?: run { none(); return@forEach }
            val total = if (fall.percent >= MIN_DROP && capacityKwh != null && capacityKwh > 0) fall.percent / 100 * capacityKwh else null
            val open = chain.filter { !known(it) }
            val rest = total?.let { t -> t - chain.filter { known(it) }.sumOf { it.kwh!! } }
            val km = open.sumOf { it.distanceKm }
            chain.filterNot { imported(it) }.forEach { t ->
                val share = if (rest != null && rest > 0 && km > 0 && t in open && t.distanceKm >= MIN_KM) rest * t.distanceKm / km else null
                val e = Estimate(if (t === first) fall.start else null, if (t === last) fall.end else null, share)
                // An earlier estimate is always recalculated, so a trip that later joined a chain gives up its old value.
                if (t.distanceKm >= MIN_KM && (e.startSoc != null || e.endSoc != null || e.kwh != null) || t.kwhEstimated || t.startSoc != null || t.endSoc != null) out[t.id] = e
            }
        }
        return out
    }

    /** The mean temperature outside during [t], from the readings on the way; null with fewer than two. */
    fun temperature(log: List<SocPoint>, t: Trip): Double? =
        log.filter { it.ts in t.startTs..t.endTs }.mapNotNull { it.temp }.takeIf { it.size >= 2 }?.let { Math.round(it.average() * 10) / 10.0 }

    /** By how much the level fell over a chain (%); [start] and [end] only where a reading has them. */
    private class Drop(val percent: Double, val start: Double?, val end: Double?)

    /**
     * A reading taken while charging does not have the level at the start or the end: the car took in more
     * before it left, or already did after it arrived. Then the readings on the road tell how fast the level
     * fell, and the rest of the way counts the same. Only by the mileage; null when they cover too little of
     * the way or the level hardly fell between them.
     */
    private fun drop(log: List<SocPoint>, before: SocPoint, after: SocPoint, first: Trip, last: Trip): Drop? {
        if (!before.charging && !after.charging) return Drop(before.soc - after.soc, before.soc, after.soc)
        val from = first.startOdo ?: return null; val to = last.endOdo ?: return null
        if (to <= from) return null
        val road = log.filter { it.ts > before.ts && it.ts < after.ts && it.odo != null && it.odo >= from - ODO_TOLERANCE_KM && it.odo <= to + ODO_TOLERANCE_KM }
        val a = if (before.charging) road.firstOrNull() ?: return null else before
        val b = if (after.charging) road.lastOrNull() ?: return null else after
        val seen = (if (after.charging) b.odo!!.coerceIn(from, to) else to) - (if (before.charging) a.odo!!.coerceIn(from, to) else from)
        if (seen < (to - from) * MIN_SEEN || a.soc - b.soc < MIN_DROP) return null
        return Drop((a.soc - b.soc) * (to - from) / seen, before.soc.takeIf { !before.charging }, after.soc.takeIf { !after.charging })
    }

    /**
     * [t] is over even if it ended only a moment ago: the car charges, or a minute later it still stands
     * where the trip ended.
     */
    fun over(log: List<SocPoint>, t: Trip) = t.endOdo != null && log.any {
        it.odo != null && kotlin.math.abs(it.odo - t.endOdo) <= ODO_TOLERANCE_KM && it.ts >= t.endTs && (it.charging || it.ts >= t.endTs + 60)
    }

    /** Whether the two mileages match; null when one is unknown. */
    private fun sameMileage(a: Double?, b: Double?): Boolean? =
        if (a == null || b == null) null else kotlin.math.abs(a - b) <= ODO_TOLERANCE_KM

    /** Kilometres were driven inside the chain that none of its trips has. */
    private fun missingKm(chain: List<Trip>): Boolean {
        val from = chain.first().startOdo ?: return false
        val to = chain.last().endOdo ?: return false
        return to - from - chain.sumOf { it.distanceKm } > ODO_TOLERANCE_KM
    }

    /** From here on a reading counts as after [t]. */
    private fun endOf(t: Trip) = maxOf(t.startTs + 1, t.endTs - END_TOLERANCE_SEC)

    /**
     * Its energy came with another trip log (source "live"), from the level the history reports (LevelUse), from the battery instead of a wrong report ([TripProof]) or from levels the user typed in, which is not recalculated here.
     * A trip from a file never gets an estimate: it only has whole minutes and kilometres.
     */
    private fun imported(t: Trip) = t.socEntry != null || t.byLevel || t.reportedOff || t.source == TripFile.SOURCE || (t.kwh != null && t.source == "live")

    private fun known(t: Trip) = t.kwh != null && (!t.kwhEstimated || imported(t))

    /** Groups [sorted] trips into chains: a new chain starts where a reading lies between two trips. */
    private fun chains(log: List<SocPoint>, sorted: List<Trip>): List<List<Trip>> {
        val out = mutableListOf<MutableList<Trip>>()
        sorted.forEach { t ->
            val cur = out.lastOrNull()
            val prev = cur?.last()
            if (prev != null && log.none { it.ts in endOf(prev)..t.startTs }) cur.add(t) else out.add(mutableListOf(t))
        }
        return out
    }

    /**
     * [trip] with the battery levels and, where the history has none, the calculated energy
     * (marked as estimated; an earlier estimate is replaced by this one, also by none). The trip
     * history has no battery levels, so they come from the log and are set anew each time (a trip
     * that joined a chain in front takes over the start level). A measured energy is never
     * replaced, and a trip with one only gets missing levels. Null when nothing changes.
     */
    fun apply(trip: Trip, e: Estimate?): Trip? {
        if (e == null || trip.socEntry != null) return null
        val measured = trip.kwh != null && !trip.kwhEstimated
        val out = trip.copy(
            startSoc = if (measured) trip.startSoc ?: e.startSoc else e.startSoc,
            endSoc = if (measured) trip.endSoc ?: e.endSoc else e.endSoc,
            kwh = if (measured) trip.kwh else e.kwh?.let { Math.round(it * 100) / 100.0 },
            kwhEstimated = !measured && e.kwh != null,
        )
        return out.takeIf { it != trip }
    }
}
