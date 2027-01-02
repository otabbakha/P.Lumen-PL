package app.plumen.domain

import java.util.Locale

/**
 * The battery readings of the last 12 months, to compare battery and range over the year: time, level, mileage, temperature
 * outside and whether the car was charging. Never a place. Only on this phone: one "raw:" entry per day and car, so neither
 * in backups nor in problem reports. Nothing is calculated from them, that is what [SocLog] with its 7 days is for.
 */
object Readings {
    const val KEY = "raw:readings:"
    /** Set once the days of [SocLog] were taken over, so that they do not come back after the readings were deleted. */
    const val BEGUN = "raw:readings_begun"
    const val KEEP_DAYS = 365L
    /** The same values again are kept once an hour at most. */
    private const val SAME_SEC = 3600L
    private const val DAY = 86_400L

    data class Reading(val ts: Long, val soc: Double, val odo: Double? = null, val temp: Double? = null, val charging: Boolean = false) {
        internal fun sameAs(o: Reading) = copy(ts = 0) == o.copy(ts = 0)
    }

    fun of(p: SocPoint) = Reading(p.ts, r1(p.soc), p.odo?.let(::r1), p.temp?.let(::r1), p.charging)

    private fun r1(v: Double) = Math.round(v * 10) / 10.0

    /** The entry a reading of [ts] belongs to. The day comes first, so that the keys sort by time. */
    fun key(ts: Long, vehicleId: String): String = "$KEY${day(ts)}:$vehicleId"

    private fun day(ts: Long) = String.format(Locale.ROOT, "%05d", Math.floorDiv(ts, DAY))

    /** Every key before this one is too old. */
    fun oldest(now: Long): String = KEY + day(now - KEEP_DAYS * DAY)

    /** When the day of [key] began. */
    fun dayOf(key: String): Long? = key.removePrefix(KEY).substringBefore(':').toLongOrNull()?.times(DAY)

    /** The entry of a day with [r] added; null when it says nothing new or is not newer than the last one. */
    fun add(entry: String?, r: Reading): String? {
        val last = decode(entry?.substringAfterLast(';')).lastOrNull()
        if (last != null && (r.ts <= last.ts || r.sameAs(last) && r.ts - last.ts < SAME_SEC)) return null
        return if (entry.isNullOrEmpty()) encode(r) else "$entry;${encode(r)}"
    }

    private fun encode(r: Reading): String {
        fun n(v: Double?) = v?.let { if (it == Math.rint(it)) it.toLong().toString() else it.toString() }.orEmpty()
        return "${r.ts},${n(r.soc)},${n(r.odo)},${n(r.temp)}" + if (r.charging) ",1" else ""
    }

    fun decode(entry: String?): List<Reading> = entry.orEmpty().split(';').mapNotNull { e ->
        val p = e.split(',')
        Reading(p[0].toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null, p.getOrNull(2)?.toDoubleOrNull(), p.getOrNull(3)?.toDoubleOrNull(), p.getOrNull(4) == "1")
    }
}
