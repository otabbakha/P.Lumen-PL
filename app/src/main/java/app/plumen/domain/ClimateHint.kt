package app.plumen.domain

import app.plumen.weather.WeatherNow
import java.time.Instant
import java.time.ZoneId

/**
 * The climate schedule is on, but the forecast for its next start is mild. The app only says so:
 * it never changes the schedule, sends nothing to the car and never uses the car's own temperature.
 */
data class ClimateHint(val startTs: Long, val tempC: Double, val key: String) {
    companion object {
        /** First values, not measured ones: in this range most people need neither heating nor cooling. */
        const val MIN_C = 15.0
        const val MAX_C = 22.0
        const val AHEAD_SEC = 86_400L
        const val MAX_AGE_SEC = 6 * 3600L
        const val MAX_DISTANCE_M = 20_000.0
        const val QUIET_SEC = 7 * 86_400L

        /**
         * The hint for the next start within a day, or null. [quiet]: programs the user wants to keep on,
         * with the time until which nothing is said about them.
         */
        fun of(
            programs: List<ClimateProgram>, forecast: WeatherNow?, carLat: Double?, carLon: Double?,
            now: Long, zone: ZoneId, quiet: Map<String, Long> = emptyMap(),
        ): ClimateHint? {
            val lat = forecast?.lat ?: return null
            val lon = forecast.lon ?: return null
            if (carLat == null || carLon == null || MyPlaces.distanceM(lat, lon, carLat, carLon) > MAX_DISTANCE_M) return null
            if (now - forecast.fetchedAt > MAX_AGE_SEC) return null
            // Only the next start counts, also when a later one would be mild.
            val (program, start) = programs.mapNotNull { p -> nextStart(p, now, zone)?.let { p to it } }.minByOrNull { it.second } ?: return null
            if (start - now > AHEAD_SEC) return null
            val temp = tempAt(forecast.hours, start) ?: return null
            if (temp < MIN_C || temp > MAX_C) return null
            val key = key(program)
            if ((quiet[key] ?: 0) > now) return null
            return ClimateHint(start, temp, key)
        }

        /** When [p] starts next after [now]; null when it is off, empty or has no day. */
        fun nextStart(p: ClimateProgram, now: Long, zone: ZoneId): Long? {
            if (!p.on || p.empty || p.minute !in 0..59) return null
            val today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
            return (0L..7L).asSequence().map { today.plusDays(it) }
                .filter { p.days[it.dayOfWeek.value - 1] }
                .map { it.atTime(p.hour, p.minute).atZone(zone).toEpochSecond() }
                .firstOrNull { it > now }
        }

        /** Between two hours of the forecast in a straight line; null outside of it. */
        fun tempAt(hours: Map<Long, Double>, ts: Long): Double? {
            hours[ts]?.let { return it }
            val a = hours.keys.filter { it < ts }.maxOrNull() ?: return null
            val b = hours.keys.filter { it > ts }.minOrNull() ?: return null
            if (b - a > 3600) return null
            val from = hours.getValue(a)
            return from + (hours.getValue(b) - from) * (ts - a) / (b - a)
        }

        /** Days and time, not the slot: a changed program counts as a new one. */
        fun key(p: ClimateProgram) = p.days.joinToString("") { if (it) "1" else "0" } + "-${p.hour}:${p.minute}"

        fun encodeQuiet(m: Map<String, Long>, now: Long) = m.filterValues { it > now }.entries.joinToString(";") { "${it.key}=${it.value}" }

        fun decodeQuiet(s: String?): Map<String, Long> = s.orEmpty().split(";").mapNotNull { e ->
            val until = e.substringAfter("=", "").toLongOrNull() ?: return@mapNotNull null
            e.substringBefore("=") to until
        }.toMap()
    }
}
