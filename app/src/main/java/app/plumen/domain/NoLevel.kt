package app.plumen.domain

/**
 * Some cars answer, but never send a battery level, mostly because a paid service is not active. After some
 * time a card on the vehicle page says so. [since]: the last level, or the first answer without one;
 * [replies]: the answers without one since; [had]: this car has sent a level before.
 */
data class NoLevel(val since: Long, val replies: Int = 0, val had: Boolean = false, val closed: Boolean = false) {
    fun encode() = "$since;$replies;${if (had) 1 else 0};${if (closed) 1 else 0}"

    /** Long enough, and with enough answers, to say it. Failed requests do not count. */
    fun tells(now: Long): Boolean = replies >= MIN_REPLIES && now - since >= if (had) AFTER_LEVEL_SEC else NEVER_SEC

    companion object {
        /** kv key, with the car. */
        const val KEY = "no_level"
        private const val MIN_REPLIES = 5
        private const val NEVER_SEC = 86400L
        private const val AFTER_LEVEL_SEC = 3 * 86400L

        fun decode(s: String?): NoLevel? = s?.split(';')?.takeIf { it.size == 4 }?.let { p ->
            NoLevel(p[0].toLongOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2] == "1", p[3] == "1")
        }

        /** After an answer of the car at [now], with or without a [level]. [known]: older readings have one. */
        fun after(last: NoLevel?, level: Boolean, known: Boolean, now: Long): NoLevel = when {
            level -> NoLevel(now, had = true)
            last == null -> NoLevel(now, 1, known)
            else -> last.copy(replies = last.replies + 1)
        }
    }
}
