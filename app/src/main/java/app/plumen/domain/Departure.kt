package app.plumen.domain

import app.plumen.data.AppSettings
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A one-off departure: when, how full the battery should be, whether to warm or cool the car,
 * and what P.Lumen does for it (start charging at [startTs], ready at [readyTs], climate on at
 * [climateTs]). Times are Unix seconds. [startTs] null = no charging needed.
 */
@Serializable
data class DeparturePlan(
    val departTs: Long,
    val target: Int,
    val precondition: Boolean,
    val startTs: Long? = null,
    val readyTs: Long? = null,
    val climateTs: Long? = null,
    val fromSoc: Double? = null,
    /** Set when charging cannot reach [target] before departure: the level expected by then (%). */
    val reachSoc: Double? = null,
    /** P.Lumen changed the car's delayed-charging setting for this plan and must put it back afterwards. */
    val delayedSet: Boolean = false,
    /** The car's delayed charging before the plan: on/off and its start time. */
    val prevDelayed: Boolean = false,
    val prevHour: Int = 23,
    val prevMinute: Int = 0,
)

object Departure {
    /** Spare time so a slower charge is still ready in time. */
    const val BUFFER_SEC = 30 * 60L
    /** Climate starts this long before departure. */
    const val CLIMATE_LEAD_SEC = 20 * 60L
    /** Home charging power when nothing better is known (kW). */
    const val DEFAULT_KW = 7.4

    /** The next time [hour]:[minute] comes, today or tomorrow. */
    fun next(now: Long, hour: Int, minute: Int, zone: ZoneId = Stats.zone): Long {
        val n = Instant.ofEpochSecond(now).atZone(zone)
        var t: ZonedDateTime = n.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!t.isAfter(n)) t = t.plusDays(1)
        return t.toEpochSecond()
    }

    /**
     * Plans charging and climate for a departure. Charging takes the cheapest window that still
     * ends [BUFFER_SEC] before departure (tariff hours or spot prices if set), and among equally
     * cheap windows the latest one, so the battery does not wait full for long.
     */
    fun plan(
        now: Long, departTs: Long, soc: Double?, target: Int, precondition: Boolean,
        capacityKwh: Double, kw: Double, settings: AppSettings, spot: List<SpotSlot> = emptyList(),
    ): DeparturePlan {
        val climate = if (precondition) (departTs - CLIMATE_LEAD_SEC).coerceAtLeast(now) else null
        val from = soc ?: return DeparturePlan(departTs, target, precondition, climateTs = climate)
        if (from >= target) return DeparturePlan(departTs, target, precondition, climateTs = climate, fromSoc = from)
        val kwh = (target - from) / 100.0 * capacityKwh.coerceAtLeast(10.0)
        val dur = (kwh / kw.coerceIn(1.0, 22.0) * 3600).toLong()
        val latest = departTs - dur - BUFFER_SEC
        val start = if (latest <= now) now else cheapestStart(now, latest, dur, settings, spot)
        // Not enough time left: say how full the battery gets by departure.
        val reach = if (start + dur > departTs) (from + (departTs - start).coerceAtLeast(0) / 3600.0 * kw.coerceIn(1.0, 22.0) / capacityKwh.coerceAtLeast(10.0) * 100).coerceAtMost(target.toDouble()) else null
        return DeparturePlan(departTs, target, precondition, start, start + dur, climate, from, reach)
    }

    private fun cheapestStart(now: Long, latest: Long, dur: Long, s: AppSettings, spot: List<SpotSlot>): Long {
        var best = latest
        var bestPrice = Pricing.average(s, latest, latest + dur, spot)
        // Every 15 minutes from the latest possible start back to now.
        var t = latest - 900
        while (t >= now) {
            val price = Pricing.average(s, t, t + dur, spot)
            if (price < bestPrice - 0.0005) { best = t; bestPrice = price }
            t -= 900
        }
        return best
    }

    /**
     * Charging power at home from the charge curves of recent AC charges (kW): the median of
     * (battery % per hour × pack size). Null when no curve is long enough.
     */
    fun homeKw(curves: List<List<Pair<Long, Double>>>, capacityKwh: Double): Double? {
        val rates = curves.mapNotNull { c ->
            if (c.size < 2) return@mapNotNull null
            val (t0, s0) = c.first(); val (t1, s1) = c.last()
            val h = (t1 - t0) / 3600.0
            if (h < 0.33 || s1 - s0 < 5) null else (s1 - s0) / 100 * capacityKwh / h
        }.sorted()
        if (rates.isEmpty()) return null
        return rates[rates.size / 2].coerceIn(1.0, 22.0)
    }
}
