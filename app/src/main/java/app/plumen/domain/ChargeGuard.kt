package app.plumen.domain

import app.plumen.core.isoDurationSeconds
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
        /**
         * The last try to wake the car, also one that never reached Stellantis: it sets the pace of
         * the tries. It is no count of wake-ups used up; a daily or monthly count must leave such tries out.
         */
        val lastWake: Long = 0,
        val lastStop: Long = 0,
        val stopTries: Int = 0,
        /** The user started charging again at the limit: do not stop this charge. */
        val released: Boolean = false,
        /** Wake a plugged-in car that is not charging every hour (setting); only with a limit, there is nothing to stop without one. */
        val wakeIdle: Boolean = true,
        /** The 12 V battery is weak ([VehicleStatus.low12v]): a car that is not charging is left asleep. */
        val low12v: Boolean = false,
        /** Level at which the user is told that it is enough, see [ChargeTarget]: the car is asked again when it should be there. 0 = none, or told already. */
        val target: Int = 0,
    )

    /** [delaySec]: next check. [alarmAt]: the check that must not be missed while the phone sleeps. [gaveUp]: the car stayed silent too long, only reading goes on. [spared]: a wake-up was due, but the 12 V battery is weak. */
    data class Step(val act: Act, val delaySec: Long, val alarmAt: Long, val gaveUp: Boolean = false, val spared: Boolean = false)

    const val HOUR = 3600L
    /**
     * While it charges, the car's data must never be older than an hour. The wake-up starts five
     * minutes before, because the phone needs a moment to get up and the car one to answer.
     */
    const val FRESH = 3300L
    /**
     * So long a car that does not answer is asked again every [WAKE_GAP_SILENT]; then less often, and
     * after [GIVE_UP] not at all until it reports by itself or the user wakes it: Stellantis may
     * ration wake-ups, and then the user's own commands would fail too.
     */
    const val SILENT_FOR = 2 * HOUR
    const val SILENT_FOR_IDLE = HOUR + 1800
    const val WAKE_GAP_LOST = 1800L
    const val LOST_FOR = 6 * HOUR
    const val GIVE_UP = 24 * HOUR
    /** Parked without the cable: how often to look whether it is plugged in, and for how long after a drive. */
    const val PARKED_GAP = 1800L
    const val PARKED_FOR = 12 * HOUR
    /** Between two wake-ups near the limit; longer when the car did not answer the last one. */
    const val WAKE_GAP = 300L
    const val WAKE_GAP_SILENT = 600L
    /** Between two stop commands of one charge. */
    const val STOP_GAP = 600L
    const val MAX_STOPS = 6
    const val MAX_RESTORES = 5
    const val DRIVEN_KM = 0.5
    const val REPLUG_BELOW = 3.0
    /** Held at the limit, but the car says there is no cable: it may be wrong and charge again, so it is looked at more often. */
    const val HELD_GAP = 600L
    /** For so long after the stop, a held car that says it has no cable is still woken every hour; and one whose "plugged in" is not believed ([CableTrust]). */
    const val HELD_WAKE_FOR = 6 * HOUR
    /** Stops sent with a time that has just passed, before a later one is tried (see [holdTime]). */
    const val PAST_TRIES = 2
    /** Time a car gets to report after a command. */
    const val ANSWER = 90L
    /** Used only to plan the next wake-up while the real speed is unknown (11 kW and 150 kW into 50 kWh). */
    const val FALLBACK_AC = 22.0
    const val FALLBACK_DC = 300.0

    fun next(i: Input): Step {
        val silent = i.lastWake > i.reportedAt
        val gaveUp = silent && i.now - i.reportedAt >= GIVE_UP
        if (!i.charging) {
            val wakeIdle = i.wakeIdle && i.limit in 1..99
            if (gaveUp) return Step(Act.NONE, 900, i.now + HOUR, gaveUp = wakeIdle)
            // Nothing to do but read; an alarm at [due] would be in the past and wake the phone every minute.
            if (!wakeIdle) return Step(Act.NONE, 900, i.now + HOUR)
            // It may have started charging without telling: the same hour counts.
            val gap = wakeGap(i, silent)
            val due = max(i.reportedAt + FRESH, i.lastWake + gap)
            // Every wake-up takes from the 12 V battery. While the car charges, that battery is charged too.
            if (i.low12v && i.now >= due) return Step(Act.NONE, 900, i.now + HOUR, spared = true)
            if (i.now >= due) return Step(Act.WAKE, ANSWER, i.now + WAKE_GAP_SILENT)
            return Step(Act.NONE, 900, max(due, i.now + 60))
        }
        val limited = i.limit in 1..99 && !i.released && i.soc != null
        if (limited) {
            val soc = i.soc!!
            val reached = soc >= i.limit || estimatedAt(i, i.limit)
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
        if (gaveUp) return Step(Act.NONE, 900, i.now + HOUR, gaveUp = true)
        val hourly = i.reportedAt + FRESH
        val reach = minOf(
            if (limited && i.stopTries < MAX_STOPS) reachAt(i, i.limit) else Long.MAX_VALUE,
            if (i.soc != null && i.target > i.soc) reachAt(i, i.target) else Long.MAX_VALUE,
        )
        val due = max(min(reach, hourly), i.lastWake + wakeGap(i, silent))
        if (i.now >= due) return Step(Act.WAKE, ANSWER, i.now + WAKE_GAP_SILENT)
        return Step(Act.NONE, (due - i.now).coerceIn(30, 120), due)
    }

    /** Without an answer to the wake-up, the measured speed has to do for [level] (2 % margin). */
    fun estimatedAt(i: Input, level: Int): Boolean =
        i.charging && i.soc != null && i.soc + (i.rate?.slow ?: 0.0) * (i.now - i.reportedAt) / HOUR >= level + 2 &&
            i.lastWake > i.reportedAt && i.now - i.lastWake >= ANSWER

    /** The shortest time between two wake-ups: the longer the car has been silent, the longer. */
    private fun wakeGap(i: Input, silent: Boolean): Long {
        val age = i.now - i.reportedAt
        return when {
            !silent -> WAKE_GAP
            age < (if (i.charging) SILENT_FOR else SILENT_FOR_IDLE) -> WAKE_GAP_SILENT
            i.charging && age < LOST_FOR -> WAKE_GAP_LOST
            else -> HOUR
        }
    }

    /** The next look at a car parked without the cable (reading only, no wake-up); null when its last drive is long ago or unknown. [heldSince]: stopped at the limit then and not driven since. */
    fun parkedCheck(now: Long, lastDrive: Long?, heldSince: Long? = null): Long? = when {
        heldSince != null && now - heldSince in 0 until PARKED_FOR -> now + HELD_GAP
        lastDrive != null && now - lastDrive in 0 until PARKED_FOR -> now + PARKED_GAP
        else -> null
    }

    /**
     * Wake a car that was stopped at the limit [heldSince], was not driven since and says that there
     * is no cable? A wrong "no cable" stays until the car reports again; seen on an e-2008, which
     * charged in that time and said nothing for almost two hours.
     */
    fun wakeHeld(now: Long, reportedAt: Long, lastWake: Long, heldSince: Long): Boolean =
        now - heldSince in 0 until HELD_WAKE_FOR && now - reportedAt >= FRESH && now - lastWake >= FRESH

    /** When [level] is reached at the earliest, by the faster speed. */
    private fun reachAt(i: Input, level: Int): Long {
        val perHour = i.rate?.fast ?: if (i.dc) FALLBACK_DC else FALLBACK_AC
        return i.reportedAt + ((level - i.soc!!).coerceAtLeast(0.0) / perHour * HOUR).toLong()
    }

    /**
     * The charging speed from the remaining time the car reports and from its last readings
     * ([log], oldest first), whichever are known.
     */
    fun rate(s: VehicleStatus, log: List<SocPoint>): Rate? {
        val soc = s.soc ?: return null
        val end = s.chargeTo ?: 100
        val byCar = s.remainingChargeSec?.takeIf { it > 0 && soc < end }?.let { (end - soc) / it * HOUR }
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
     *
     * A car could also take a time earlier than now as "start at once"; the stop then does nothing.
     * So after two tries without effect ([tries]), a time late today is used: it holds either way.
     */
    fun holdTime(nowMinute: Int, own: Pair<Int, Int>?, tries: Int = 0): Pair<Int, Int>? {
        if (tries >= PAST_TRIES) return if (nowMinute < 23 * 60 + 30) 23 to 50 else 12 to 0
        if (own != null && Math.floorMod(own.first * 60 + own.second - nowMinute, 1440) >= 720) return null
        val m = Math.floorMod(nowMinute - 20, 1440) / 10 * 10
        return m / 60 to m % 60
    }

    /** What decides whether the car gets the user's own delayed charging back now. */
    data class Restore(
        val now: Long,
        val connected: Boolean,
        /** The car has left the place where the guard stopped it (see [driven]). */
        val driven: Boolean,
        /** The car says it was plugged in again since the stop. */
        val newPlugIn: Boolean,
        /** The user's own setting: delayed charging on. Off is sent as "charge now". */
        val delayed: Boolean,
        val soc: Double?,
        /** 0 = no limit. */
        val limit: Int,
        val tries: Int = 0,
        val lastTry: Long = 0,
    )

    /**
     * Whether the car has been driven since the guard stopped it at the mileage [odoAtStop].
     * Seen on an e-2008: at the limit, an hour after the stop, the car said "not plugged in" with
     * the cable still in it, and "charge now" started it again. So only driving counts as unplugged.
     * Null when the mileage is not known.
     */
    fun driven(odoAtStop: Double?, odo: Double?, moving: Boolean): Boolean? =
        if (moving) true else if (odoAtStop == null || odo == null) null else odo - odoAtStop >= DRIVEN_KM

    fun restoreNow(r: Restore): Boolean = when {
        // Plugged in again without a drive: only clearly below the limit, for example after it was raised.
        !r.driven && !(r.connected && r.newPlugIn && (r.limit !in 1..99 || (r.soc ?: 100.0) <= r.limit - REPLUG_BELOW)) -> false
        // Would start charging a car that is full enough.
        r.connected && !r.delayed && r.limit > 0 && (r.soc ?: 0.0) >= r.limit -> false
        r.now - r.lastTry < STOP_GAP -> false
        // Not again and again: without the cable the car sleeps, and with it every try uses up a command.
        // With the cable, a new plug-in starts counting again ([Restore.tries]).
        else -> r.tries < MAX_RESTORES
    }

    /**
     * The car already shows the user's own setting, so nothing has to be sent again. Only a report
     * newer than the last try counts: before that, it may still be the one from before the stop.
     */
    fun restored(s: VehicleStatus, delayed: Boolean, own: Pair<Int, Int>?, lastTry: Long): Boolean {
        if (lastTry <= 0 || (s.updatedAt ?: 0) <= lastTry) return false
        if (!delayed) return s.charging
        val sec = isoDurationSeconds(s.nextDelayedTime) ?: return false
        return own != null && sec == own.first * 3600L + own.second * 60L
    }
}
