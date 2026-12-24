package app.plumen.domain

import kotlin.math.floor

/**
 * How the battery health compares with that of other electric cars of the same age. A rough guide:
 * on average they lose [LOSS_PER_YEAR] % per year (Geotab, 22,700 electric vehicles).
 */
data class HealthForAge(val years: Int, val pct: Double) {
    /** [UNKNOWN]: the oldest choice has no upper end, so a lower value may well be typical. */
    enum class Verdict { BETTER, TYPICAL, BELOW, UNKNOWN }

    val typical: Double = 100 - LOSS_PER_YEAR * years

    val verdict: Verdict = when {
        pct - typical >= MARGIN -> Verdict.BETTER
        years >= OLDEST -> Verdict.UNKNOWN
        pct - typical <= -MARGIN -> Verdict.BELOW
        else -> Verdict.TYPICAL
    }

    /** Lower end of the scale up to 100 %: 85 %, or less where one of the values is lower. */
    val scaleFrom: Int = minOf(85, floor(minOf(pct, typical) / 5).toInt() * 5)

    /** Place of a value on the scale, 0..1. */
    fun place(value: Double): Float = ((value - scaleFrom) / (100 - scaleFrom)).coerceIn(0.0, 1.0).toFloat()

    companion object {
        const val LOSS_PER_YEAR = 2.3
        private const val MARGIN = 2.0

        /** The last choice stands for this age and more. */
        const val OLDEST = 8

        private const val YEAR = 365.25 * 86_400

        /** Kept as the time the car was new, so the age goes on by itself. */
        fun newAt(years: Int, now: Long): Long = now - (years * YEAR).toLong()

        fun years(newAt: Long, now: Long): Int = floor((now - newAt + 60) / YEAR).toInt().coerceIn(1, OLDEST)
    }
}
