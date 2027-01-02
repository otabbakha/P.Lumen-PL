package app.plumen.domain

import kotlin.math.abs

/** When the car has [level] %. [about]: worked out by P.Lumen and not certain, shown with "≈". */
data class ChargeAt(val level: Int, val at: Long, val about: Boolean)

/**
 * What the remaining charging time of the car stands for. Some cars stop at 80 % by themselves and then
 * report the time until 80 %, others the one until 100 %. The car does not say which, so it is found out
 * from how the level rises. Every place that shows such a time asks [VehicleStatus.reachAt].
 */
object ChargeTimes {
    /** Where a car that protects its battery stops. */
    const val CARE = 80
    /** So long the readings of a charge must cover before they tell anything (s). */
    private const val MIN_SEC = 600L
    /** Between two readings of one charge at most this much time (s). */
    private const val MAX_GAP_SEC = 2 * 3600L
    /** For a speed from the readings: at least so many percent in so many seconds, in the last [SPEED_SEC]. */
    private const val MIN_RISE = 2.0
    private const val MIN_SPEED_SEC = 1200L
    private const val SPEED_SEC = 2 * 3600L
    /** The level comes in whole percent, and the power is not the same all the time. */
    private const val STEP = 1.0
    private const val SHARE = 0.1

    /** [s] with what the readings [log] (oldest first, [s] is the last) tell about the charge under way. */
    fun with(s: VehicleStatus, log: List<SocPoint>): VehicleStatus =
        if (!s.charging || s.soc == null) s.copy(chargeTo = null, chargeSpeed = null)
        else run(log).let { s.copy(chargeTo = end(s.soc, s.dcCharging, it), chargeSpeed = speed(it)) }

    /** The readings of the charge under way. */
    fun run(log: List<SocPoint>): List<SocPoint> {
        val all = log.takeLastWhile { it.charging }
        val cut = all.zipWithNext().indexOfLast { (a, b) -> b.soc < a.soc || b.ts - a.ts > MAX_GAP_SEC }
        return all.drop(cut + 1)
    }

    /**
     * 80 or 100: the level the reported time ends with. Both are compared with how much the level rose in
     * the [run]; null as long as both or none fit. A fast charger gets slower towards the end, so there the
     * rise can only prove 80.
     */
    fun end(soc: Double, dc: Boolean, run: List<SocPoint>): Int? {
        if (soc > CARE) return 100
        // Heating or cooling takes a part of the power: the rise says nothing then.
        if (run.any { it.precond }) return null
        val pairs = run.zipWithNext().filter { (a, b) -> usable(a) && usable(b) }
        if (pairs.sumOf { (a, b) -> b.ts - a.ts } < MIN_SEC) return null
        val rise = pairs.sumOf { (a, b) -> b.soc - a.soc }
        fun fits(end: Int): Boolean {
            val expected = pairs.sumOf { (a, b) -> (perSec(a, end) + perSec(b, end)) / 2 * (b.ts - a.ts) }
            return abs(rise - expected) <= STEP + SHARE * expected
        }
        val care = fits(CARE); val full = fits(100)
        return when {
            care && !full -> CARE
            full && !care && !dc -> 100
            else -> null
        }
    }

    /** In the last minutes the reported time is too coarse. */
    private fun usable(p: SocPoint) = (p.leftSec ?: 0) >= MIN_SEC && p.soc < CARE
    private fun perSec(p: SocPoint, end: Int) = (end - p.soc) / p.leftSec!!

    /** Percent per hour from the readings. */
    fun speed(run: List<SocPoint>): Double? {
        val last = run.lastOrNull() ?: return null
        val first = run.firstOrNull { last.ts - it.ts <= SPEED_SEC } ?: return null
        return if (last.ts - first.ts < MIN_SPEED_SEC || last.soc - first.soc < MIN_RISE) null else (last.soc - first.soc) / (last.ts - first.ts) * 3600
    }
}
