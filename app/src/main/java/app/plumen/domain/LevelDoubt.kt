package app.plumen.domain

import kotlin.math.abs

/**
 * Right after a command or when it drives off, some cars report a battery level once that is wrong by
 * many percent, while the energy left in the battery is the same as before. Such a level is held back
 * until the car reports again. Cars that do not report the energy are left alone.
 */
data class LevelDoubt(
    /** When the car reported [said], and the level (%) that was kept instead. */
    val ts: Long, val said: Double, val kept: Double,
) {
    fun encode() = "$ts;$said;$kept"

    companion object {
        /** kv key with the car: the last level that was held back. */
        const val KEY = "level_doubt"
        private const val JUMP = 3.0
        /** As a part of the capacity. */
        private const val SAME_ENERGY = 0.01

        fun decode(s: String?): LevelDoubt? = s?.split(';')?.takeIf { it.size == 3 }?.let { (a, b, c) ->
            LevelDoubt(a.toLongOrNull() ?: return null, b.toDoubleOrNull() ?: return null, c.toDoubleOrNull() ?: return null)
        }

        /** The doubt about [now], where [last] is the reading kept before it and [held] the last doubt; null when its level counts. */
        fun of(last: SocPoint?, now: SocPoint, held: LevelDoubt?): LevelDoubt? {
            if (last == null || now.ts <= last.ts || abs(now.soc - last.soc) < JUMP) return null
            // A newer report than the one held back: the car has had its second chance.
            if (held != null && held.ts > last.ts && now.ts > held.ts) return null
            val a = last.load?.residualWh ?: return null
            val b = now.load?.residualWh ?: return null
            val size = (now.load.capacityWh ?: last.load.capacityWh)?.takeIf { it > 0 } ?: return null
            // The energy is still the one of the reading before: then it says nothing about this level.
            if (now.load.at != null && now.load.at == last.load.at) return null
            return if (a > 0 && b > 0 && abs(a - b) < size * SAME_ENERGY) LevelDoubt(now.ts, now.soc, last.soc) else null
        }
    }
}
