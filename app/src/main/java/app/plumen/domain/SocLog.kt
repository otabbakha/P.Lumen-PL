package app.plumen.domain

import app.plumen.db.Trip
import java.util.Locale

/** One reading of the battery level: when the car reported it, and whether it was charging or preconditioning. */
data class SocPoint(val ts: Long, val soc: Double, val charging: Boolean = false, val precond: Boolean = false)

/**
 * Battery levels from the status readings of the last days, kept only on the phone. Used to
 * calculate the energy of trips for which the trip history has no consumption, the way the
 * battery level drops between the last reading before a trip and the first one after it.
 */
object SocLog {
    const val KEY = "soc_log"
    const val KEEP_SEC = 7 * 86400L
    /** A reading further away from the trip than this is not used. */
    const val MAX_GAP_SEC = 3600L
    /** Below this drop (in %) a single trip gets no energy value: 1 % is almost half a kWh. */
    const val MIN_DROP = 2.0
    /** Trips shorter than this are not calculated. */
    const val MIN_KM = 1.0

    fun decode(s: String?): List<SocPoint> =
        s.orEmpty().split(';').mapNotNull { e ->
            val p = e.split(',')
            if (p.size < 2) return@mapNotNull null
            val ts = p[0].toLongOrNull() ?: return@mapNotNull null
            val soc = p[1].toDoubleOrNull() ?: return@mapNotNull null
            SocPoint(ts, soc, p.getOrNull(2) == "1", p.getOrNull(3) == "1")
        }

    fun encode(list: List<SocPoint>): String =
        list.joinToString(";") { "${it.ts},${String.format(Locale.US, "%.1f", it.soc)},${if (it.charging) 1 else 0},${if (it.precond) 1 else 0}" }

    /** [list] with [p] added (a reading with the same time replaces the earlier one), sorted, older than 7 days dropped. */
    fun add(list: List<SocPoint>, p: SocPoint, now: Long): List<SocPoint> =
        (list.filter { it.ts != p.ts } + p).filter { it.ts >= now - KEEP_SEC }.sortedBy { it.ts }

    /** Battery levels around a trip, and its energy if the drop is large enough. */
    data class Estimate(val startSoc: Double, val endSoc: Double, val kwh: Double?)

    /**
     * Estimate for [trip] from [log]: the last reading at or before the start and the first at or
     * after the end, each at most an hour away. Nothing when the car charged in between, when it
     * was preconditioning before leaving (that energy is not the trip's), or when the level did
     * not drop. The energy only from a drop of [MIN_DROP] % on.
     */
    fun estimate(log: List<SocPoint>, trip: Trip, capacityKwh: Double?): Estimate? {
        if (trip.distanceKm < MIN_KM) return null
        val before = log.lastOrNull { it.ts <= trip.startTs } ?: return null
        val after = log.firstOrNull { it.ts >= trip.endTs } ?: return null
        if (trip.startTs - before.ts > MAX_GAP_SEC || after.ts - trip.endTs > MAX_GAP_SEC) return null
        val span = log.filter { it.ts in before.ts..after.ts }
        if (span.any { it.charging }) return null
        if (before.precond) return null
        val drop = before.soc - after.soc
        if (drop <= 0) return null
        val kwh = if (drop >= MIN_DROP && capacityKwh != null && capacityKwh > 0) drop / 100 * capacityKwh else null
        return Estimate(before.soc, after.soc, kwh)
    }

    /**
     * [trip] with the battery levels and, where the history has none, the calculated energy
     * (marked as estimated). A measured energy is never replaced. Null when nothing changes.
     */
    fun apply(trip: Trip, e: Estimate?): Trip? {
        if (e == null) return null
        val measured = trip.kwh != null && !trip.kwhEstimated
        val out = trip.copy(
            startSoc = trip.startSoc ?: e.startSoc,
            endSoc = trip.endSoc ?: e.endSoc,
            kwh = if (measured) trip.kwh else e.kwh?.let { Math.round(it * 100) / 100.0 } ?: trip.kwh,
            kwhEstimated = if (measured) false else (e.kwh != null || trip.kwhEstimated),
        )
        return out.takeIf { it != trip }
    }
}
