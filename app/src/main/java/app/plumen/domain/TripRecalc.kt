package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import java.time.YearMonth

/**
 * Trips whose energy an older app version, or another trip log, calculated from the battery level
 * with the nominal battery size: what they become with the measured usable one. Only a preview,
 * nothing is changed here. Distances, times and battery levels always stay.
 */
object TripRecalc {
    data class Change(val before: Trip, val after: Trip, /** Without its own two levels: scaled by usable ÷ nominal. */ val scaled: Boolean)

    data class Month(val month: YearMonth, val changes: List<Change>) {
        val scaled get() = changes.any { it.scaled }
        val per100Before get() = per100 { it.before }
        val per100After get() = per100 { it.after }
        private fun per100(of: (Change) -> Trip): Double? {
            val known = changes.map(of).filter { it.sumKwh != null }
            val km = known.sumOf { it.distanceKm }
            return if (km > 0) known.sumOf { it.sumKwh!! } / km * 100 else null
        }
    }

    /** [byLevel]: the reported energy is replaced, see [LevelUse]; [proof]: that of single trips, see [TripProof]. [months] newest first; [measured] and [noLevel]: older trips that stay as they are, with the reason. */
    data class Plan(val nominalKwh: Double, val usableKwh: Double, val months: List<Month>, val measured: Int, val noLevel: Int, val byLevel: Boolean = false, val proof: Boolean = false)

    /** Null when there is nothing to do, or no measured size to do it with ([energy] then has no time from which it applies). */
    fun plan(trips: List<Trip>, energy: TripEnergy, nominalKwh: Double?, charges: List<Charge>): Plan? {
        val usable = energy.capacityKwh?.takeIf { it > 0 } ?: return null
        if (nominalKwh == null || nominalKwh <= 0) return null
        val earlier = trips.filter { it.startTs < energy.since }
        val old = earlier.filter { energy.old(it) }
        // Levels typed in for several trips together: their energy is shared out again as a whole.
        val entered = earlier.filter { it.socEntry != null }.groupBy { it.vehicleId to it.socEntry }.values
            .flatMap { ManualSoc.recalculate(it, usable, charges) }.associateBy { it.id }
        val changes = old.mapNotNull { t ->
            val drop = if (t.startSoc != null && t.endSoc != null) t.startSoc - t.endSoc else null
            val scaled = t.socEntry == null && drop == null && t.source == "cloud"
            val kwh = when {
                t.socEntry != null -> entered[t.id]?.kwh
                drop != null -> (drop / 100 * usable).takeIf { drop > 0 }
                scaled -> t.kwh!! * usable / nominalKwh
                else -> null
            } ?: return@mapNotNull null
            Change(t, t.copy(kwh = Math.round(kwh * 100) / 100.0, packKwh = usable), scaled)
        }
        if (changes.isEmpty()) return null
        return Plan(
            nominalKwh, usable,
            changes.groupBy { YearMonth.from(Stats.date(it.before.startTs)) }.map { (m, c) -> Month(m, c) }.sortedByDescending { it.month },
            measured = earlier.count { it.kwh != null && it !in old }, noLevel = old.size - changes.size,
        )
    }
}
