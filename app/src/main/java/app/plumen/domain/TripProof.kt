package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

/**
 * Now and then a car reports the energy of a single trip wrongly by far, for example when it drives off right
 * after charging. Each longer trip is therefore held against what the battery lost by the car's own readings
 * ([SocLog]). Only where both are far apart the value from the battery takes its place, marked as estimated;
 * what was reported stays in [Trip.reportedWh]. Cars whose reported energy is always too low: see [LevelUse].
 */
object TripProof {
    /** kv key, with the car: trips that ended before are left as they are. */
    const val SINCE = "trip_proof"
    /** A smaller loss (%) says too little. */
    const val MIN_PERCENT = 10.0
    /** So far apart (share of the battery's value, and kWh) the reported energy is wrong. */
    private const val OFF_SHARE = 0.25
    private const val OFF_KWH = 2.0
    /** The energy left may be measured this much before the report (s). */
    private const val ENERGY_AGE_SEC = 600L
    /** The level rose by more (%) than downhill driving explains: charged on the way. */
    private const val CHARGED = 4.0

    /** What the battery lost (kWh) on [t] by the readings [log]; null when they do not cover the trip well enough. [factor]: see [StatusParser.KWH_FACTOR]. */
    fun fromBattery(log: List<SocPoint>, t: Trip, charges: List<Charge>, factor: Double, sizeKwh: Double?): Double? {
        val from = t.startOdo ?: return null; val to = t.endOdo ?: return null
        if (to - from < 1) return null
        if (charges.any { it.kind == "charge" && it.startTs > t.startTs && it.startTs < t.endTs }) return null
        val before = log.lastOrNull { it.ts <= t.startTs } ?: return null
        val after = log.firstOrNull { it.ts >= t.endTs } ?: return null
        if (after.ts - t.endTs > SocLog.MAX_GAP_SEC) return null
        val road = log.filter { it.ts > before.ts && it.ts < after.ts && !it.charging && it.odo != null && it.odo >= from - SocLog.ODO_TOLERANCE_KM && it.odo <= to + SocLog.ODO_TOLERANCE_KM }
        // Charged until it drove off, or heated before: the first reading on the road counts.
        val parked = !before.charging && !before.precond
        val a = if (parked) before else road.firstOrNull() ?: return null
        val b = if (!after.charging) after else road.lastOrNull() ?: return null
        if (b.ts <= a.ts) return null
        // The mileage must fit. A parked car often reports without it: then the nearest reading that has one.
        if (parked && !near(log.lastOrNull { it.ts <= before.ts && it.odo != null }?.odo, from)) return null
        if (!after.charging && !near(log.firstOrNull { it.ts >= after.ts && it.odo != null }?.odo, to)) return null
        val between = log.filter { it.ts in a.ts..b.ts }
        if (between.any { it.charging } || between.zipWithNext().any { (x, y) -> y.soc - x.soc > CHARGED }) return null
        val seen = (if (after.charging) b.odo!!.coerceIn(from, to) else to) - (if (parked) from else a.odo!!.coerceIn(from, to))
        if (seen < (to - from) * SocLog.MIN_SEEN) return null
        val left = residual(a)?.let { x -> residual(b)?.let { y -> x - y } }
        val percent = left?.let { l -> (a.load?.capacityWh ?: b.load?.capacityWh)?.takeIf { it > 0 }?.let { l / it * 100 } } ?: (a.soc - b.soc)
        if (percent < MIN_PERCENT) return null
        val kwh = left?.let { it / 1000 * factor } ?: sizeKwh?.takeIf { it > 0 }?.let { percent / 100 * it } ?: return null
        return (kwh * (to - from) / seen).takeIf { it > 0 }
    }

    private fun near(odo: Double?, km: Double) = odo != null && abs(odo - km) <= SocLog.ODO_TOLERANCE_KM
    private fun residual(p: SocPoint) = p.load?.residualWh?.takeIf { it > 0 && (p.load.at == null || abs(p.ts - p.load.at) <= ENERGY_AGE_SEC) }

    fun off(reported: Double, battery: Double) = abs(reported - battery).let { it > OFF_KWH && it > battery * OFF_SHARE }

    /** The [trips] that change: those over since [since] with a wrong energy, and those whose reported energy was corrected later. */
    fun update(log: List<SocPoint>, trips: List<Trip>, charges: List<Charge>, factor: Double, sizeKwh: Double?, since: Long, now: Long): List<Trip> = trips.mapNotNull { t ->
        if (t.endTs < since || t.source != "cloud" || t.byLevel || t.socEntry != null || t.fuelL != null) return@mapNotNull null
        if (t.endTs > now - TripImporter.RUNNING_SEC && !SocLog.over(log, t)) return@mapNotNull null
        if (t.kwhEstimated && !t.reportedOff) return@mapNotNull null
        val reported = t.reportedWh?.takeIf { it > 0 }?.let { it / 1000 * factor } ?: return@mapNotNull null
        val battery = fromBattery(log, t, charges, factor, sizeKwh) ?: return@mapNotNull null
        when {
            off(reported, battery) == t.reportedOff -> null
            t.reportedOff -> t.copy(kwh = reported, kwhEstimated = false, reportedOff = false)
            else -> t.copy(kwh = Math.round(battery * 100) / 100.0, kwhEstimated = true, reportedOff = true)
        }
    }

    /** What [update] would do with the trips that ended before [since]; null when there are none. */
    fun plan(log: List<SocPoint>, trips: List<Trip>, charges: List<Charge>, factor: Double, sizeKwh: Double?, since: Long, now: Long): TripRecalc.Plan? {
        val before = trips.filter { it.endTs < since }.associateBy { it.id }
        val changes = update(log, before.values.toList(), charges, factor, sizeKwh, Long.MIN_VALUE, now).filter { it.reportedOff }.map { TripRecalc.Change(before.getValue(it.id), it, scaled = false) }
        if (changes.isEmpty()) return null
        return TripRecalc.Plan(
            sizeKwh ?: 0.0, sizeKwh ?: 0.0, changes.groupBy { YearMonth.from(Stats.date(it.before.startTs)) }.map { (m, c) -> TripRecalc.Month(m, c) }.sortedByDescending { it.month },
            measured = 0, noLevel = 0, proof = true,
        )
    }

    /** For a problem report: no times and no places. */
    fun summary(trips: List<Trip>, factor: Double): List<String> = trips.filter { it.reportedOff && it.kwh != null }.sortedByDescending { it.startTs }.take(10).map {
        String.format(Locale.ROOT, "%.1f km · reported %.1f kWh · from battery %.1f kWh", it.distanceKm, (it.reportedWh ?: 0.0) / 1000 * factor, it.kwh)
    }
}
