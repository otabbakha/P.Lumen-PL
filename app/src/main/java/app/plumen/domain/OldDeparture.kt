package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.core.bool
import app.plumen.core.num

/**
 * "Plan departure" was removed. A plan saved by an older version may have changed the car's delayed
 * charging; this reads what the car had before, so it can be put back.
 */
object OldDeparture {
    /** The user's own delayed charging: on or off, and its start time. */
    data class Own(val delayed: Boolean, val hour: Int, val minute: Int)

    /** Null when there is nothing to put back (or the plan is so old that it was put back long ago). */
    fun own(saved: String, now: Long): Own? {
        val o = runCatching { AppJson.parseToJsonElement(saved) }.getOrNull() ?: return null
        if (o.bool("delayedSet") != true) return null
        if ((o.num("departTs") ?: 0.0) < now - 7 * 86400) return null
        return Own(o.bool("prevDelayed") ?: false, o.num("prevHour")?.toInt() ?: 23, o.num("prevMinute")?.toInt() ?: 0)
    }
}
