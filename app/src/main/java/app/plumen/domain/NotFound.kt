package app.plumen.domain

/**
 * Something the cloud answered with 404. For some cars that never changes, so it is asked for again
 * only after [WAIT_SEC], and the same [reply] is logged once a day.
 */
data class NotFound(val at: Long, val loggedAt: Long, val reply: String) {
    fun encode() = "$at;$loggedAt;$reply"

    companion object {
        const val KEY = "not_found"
        const val WAIT_SEC = 6 * 3600L
        const val LOG_SEC = 86400L

        fun decode(s: String?): NotFound? = s?.split(';', limit = 3)?.takeIf { it.size == 3 }?.let { (at, logged, reply) ->
            NotFound(at.toLongOrNull() ?: return null, logged.toLongOrNull() ?: return null, reply)
        }

        /** A time in the future comes from a clock that was set back. */
        fun due(last: NotFound?, now: Long) = last == null || now - last.at !in 0 until WAIT_SEC

        /** What to keep after another 404, and whether to log it. */
        fun after(last: NotFound?, reply: String, now: Long): Pair<NotFound, Boolean> {
            val log = last == null || last.reply != reply || now - last.loggedAt !in 0 until LOG_SEC
            return NotFound(now, if (log) now else last!!.loggedAt, reply) to log
        }
    }
}
