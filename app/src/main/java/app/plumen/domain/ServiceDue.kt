package app.plumen.domain

import app.plumen.db.Trip

/** Which part of the next service comes first: the distance or the days. */
object ServiceDue {
    /** About 13,000 km a year, until the trips show how much the car is really driven. */
    const val TYPICAL_KM_PER_DAY = 35.0
    private const val DAY = 86_400L
    private const val LOOK_BACK_DAYS = 90
    private const val MIN_DAYS = 14

    /**
     * [km] and [days] are negative once overdue. [left]: what comes first as a distance, so days
     * and kilometres share one scale and one colour rule.
     */
    data class Due(val km: Double?, val days: Double?, val kmFirst: Boolean, val left: Double) {
        val overdue: Boolean get() = left < 0
    }

    /** Average distance per day over the last 90 days; fewer than 14 days of trips say too little. */
    fun kmPerDay(trips: List<Trip>, now: Long): Double {
        val first = trips.minOfOrNull { it.startTs } ?: return TYPICAL_KM_PER_DAY
        val span = ((now - first).toDouble() / DAY).coerceAtMost(LOOK_BACK_DAYS.toDouble())
        if (span < MIN_DAYS) return TYPICAL_KM_PER_DAY
        val from = now - LOOK_BACK_DAYS * DAY
        return (trips.filter { it.startTs >= from }.sumOf { it.distanceKm } / span).coerceAtLeast(1.0)
    }

    /** [answered]: there was an answer once. [failed]: how the last request ended ("HTTP 404 · …"), empty when it went well. */
    fun notReported(answered: Boolean, failed: String?): Boolean =
        if (failed.isNullOrEmpty()) answered else Regex("HTTP 404\\b").containsMatchIn(failed)

    /** Null when the car reports neither. */
    fun of(km: Double?, days: Double?, kmPerDay: Double): Due? {
        val byDays = days?.let { it * kmPerDay }
        return when {
            km == null && byDays == null -> null
            byDays == null || km != null && km <= byDays -> Due(km, days, true, km!!)
            else -> Due(km, days, false, byDays)
        }
    }
}
