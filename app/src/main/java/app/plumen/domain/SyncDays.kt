package app.plumen.domain

import java.time.LocalDate

/**
 * Whether reading from the cloud worked, per day of the last 7 days, stored as "epochDay:1;…"
 * (1 = worked at least once, 0 = only failures). Kept only on the phone (a "raw:" entry).
 */
object SyncDays {
    fun mark(saved: String?, day: LocalDate, ok: Boolean): String {
        val map = decode(saved)
        map[day.toEpochDay()] = ok || map[day.toEpochDay()] == true
        return map.filterKeys { it > day.toEpochDay() - 7 }.entries.sortedBy { it.key }.joinToString(";") { "${it.key}:${if (it.value) 1 else 0}" }
    }

    /** The days on which nothing could be read. */
    fun failed(saved: String?): Set<LocalDate> = decode(saved).filterValues { !it }.keys.map { LocalDate.ofEpochDay(it) }.toSet()

    private fun decode(s: String?): MutableMap<Long, Boolean> =
        s.orEmpty().split(';').mapNotNull { e ->
            val p = e.split(':')
            p[0].toLongOrNull()?.let { it to (p.getOrNull(1) == "1") }
        }.toMap().toMutableMap()
}
