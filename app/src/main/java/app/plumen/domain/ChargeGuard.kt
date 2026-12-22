package app.plumen.domain

import kotlin.math.max
import kotlin.math.min

/**
 * Decides what the charge-limit guard does next. The car reports only now and then while it
 * charges, so the battery level is carried forward with the charging speed: the car is woken for a
 * fresh value when the limit should be reached, not only when the last report is an hour old.
 */
object ChargeGuard {
    enum class Act { NONE, WAKE, STOP }

    /** Charging speed in % per hour: the faster and the slower of the known values (the same if there is only one). */
    data class Rate(val fast: Double, val slow: Double)

    data class Input(
        val now: Long,
        /** When the car itself last reported. */
        val reportedAt: Long,
        val soc: Double?,
        /** 0 = no limit. */
        val limit: Int,
        val charging: Boolean,
        val dc: Boolean = false,
        val rate: Rate? = null,
        val lastWake: Long = 0,
        val lastStop: Long = 0,
        val stopTries: Int = 0,
        /** The user started charging again at the limit: do not stop this charge. */
        val released: Boolean = false,
        /** Wake a plugged-in car that is not charging every hour (setting). */
        val wakeIdle: Boolean = true,
    )

    /** [delaySec]: next check. [alarmAt]: the check that must not be missed while the phone sleeps. */
    data class Step(val act: Act, val delaySec: Long, val alarmAt: Long)

    const val HOUR = 3600L
    /** Between two wake-ups near the limit; longer when the car did not answer the last one. */
    const val WAKE_GAP = 300L
    const val WAKE_GAP_SILENT = 600L
    /** Between two stop commands of one charge. */
    const val STOP_GAP = 600L
    const val MAX_STOPS = 6
    /** Time a car gets to report after a command. */
    const val ANSWER = 90L
    /** Used only to plan the next wake-up while the real speed is unknown (11 kW and 150 kW into 50 kWh). */
    const val FALLBACK_AC = 22.0
    const val FALLBACK_DC = 300.0

    fun next(i: Input): Step {
        val silent = i.lastWake > i.reportedAt
        if (!i.charging) {
            val due = max(i.reportedAt, i.lastWake) + HOUR
            if (i.wakeIdle && i.now >= due) return Step(Act.WAKE, ANSWER, i.now + HOUR)
            return Step(Act.NONE, 900, max(due, i.now + 900))
        }
        val limited = i.limit in 1..99 && !i.released && i.soc != null
        if (limited) {
            val soc = i.soc!!
            val estimate = soc + (i.rate?.slow ?: 0.0) * (i.now - i.reportedAt) / HOUR
            // Without an answer to the wake-up, the measured speed has to do (2 % margin).
            val reached = soc >= i.limit || (estimate >= i.limit + 2 && silent && i.now - i.lastWake >= ANSWER)
            if (reached && i.stopTries < MAX_STOPS) {
                val since = i.now - i.lastStop
                if (i.lastStop > 0 && since < STOP_GAP) {
                    // Sent: ask the car whether it stopped before trying again.
                    if (since >= ANSWER && i.reportedAt <= i.lastStop && i.lastWake <= i.lastStop) return Step(Act.WAKE, ANSWER, i.lastStop + STOP_GAP)
                    return Step(Act.NONE, min(120, STOP_GAP - since).coerceAtLeast(30), i.lastStop + STOP_GAP)
                }
                return Step(Act.STOP, ANSWER, i.now + STOP_GAP)
            }
        }
        val hourly = i.reportedAt + HOUR
        val reach = if (limited && i.stopTries < MAX_STOPS) reachAt(i) else Long.MAX_VALUE
        val near = reach < hourly
        val gap = if (!near) HOUR else if (silent) WAKE_GAP_SILENT else WAKE_GAP
        val due = max(min(reach, hourly), i.lastWake + gap)
        if (i.now >= due) return Step(Act.WAKE, ANSWER, i.now + if (near) WAKE_GAP_SILENT else HOUR)
        return Step(Act.NONE, (due - i.now).coerceIn(30, 120), due)
    }

    /** When the limit is reached at the latest, by the faster speed. */
    private fun reachAt(i: Input): Long {
        val perHour = i.rate?.fast ?: if (i.dc) FALLBACK_DC else FALLBACK_AC
        return i.reportedAt + ((i.limit - i.soc!!).coerceAtLeast(0.0) / perHour * HOUR).toLong()
    }

    /**
     * The charging speed from the remaining time the car reports and from its last readings
     * ([log], oldest first), whichever are known.
     */
    fun rate(s: VehicleStatus, log: List<SocPoint>): Rate? {
        val soc = s.soc ?: return null
        val byCar = s.remainingChargeSec?.takeIf { it > 0 && soc < 100 }?.let { (100 - soc) / it * HOUR }
        val run = log.takeLastWhile { it.charging }
        val last = run.lastOrNull()
        val first = last?.let { l -> run.firstOrNull { l.ts - it.ts in 600..2 * HOUR } }
        val byLog = if (first != null && last.soc > first.soc) (last.soc - first.soc) / (last.ts - first.ts) * HOUR else null
        val known = listOfNotNull(byCar, byLog).filter { it in 1.0..600.0 }
        return if (known.isEmpty()) null else Rate(known.max(), known.min())
    }

    /**
     * "Stop" is a delayed start for the car: it goes on charging at the start time. If the own
     * start time [own] comes within the next 12 hours (or there is none), a time that has just
     * passed is used, so that charging does not go on the same night. Null keeps [own].
     */
    fun holdTime(nowMinute: Int, own: Pair<Int, Int>?): Pair<Int, Int>? {
        if (own != null && Math.floorMod(own.first * 60 + own.second - nowMinute, 1440) >= 720) return null
        val m = Math.floorMod(nowMinute - 20, 1440) / 10 * 10
        return m / 60 to m % 60
    }
}
