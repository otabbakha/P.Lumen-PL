package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip

/**
 * Battery levels the user typed in for a trip (or for merged trips as a whole) without a measured
 * consumption. The energy is calculated from them like the automatic estimate and marked the same
 * way; a measured value from the trip history still replaces it. All trips of one entry carry the
 * same [Trip.socEntry], and [SocLog] leaves them alone.
 */
object ManualSoc {
    /** So many percent more than where the car was parked: it was charged there. */
    private const val CHARGED = 2.0

    /**
     * [trips] (one shown trip, oldest first) divided wherever the car was charged on the way: only within such a
     * stretch does the fall of the level say what was used. By the [charges], or by a level that rose while parked.
     */
    fun stretches(trips: List<Trip>, charges: List<Charge>): List<List<Trip>> {
        val out = mutableListOf<MutableList<Trip>>()
        for (t in trips) {
            val last = out.lastOrNull()?.last()
            if (last == null || charged(last, t, charges)) out += mutableListOf(t) else out.last() += t
        }
        return out
    }

    private fun charged(a: Trip, b: Trip, charges: List<Charge>): Boolean =
        a.endSoc != null && b.startSoc != null && b.startSoc - a.endSoc >= CHARGED || charges.any {
            it.kind == "charge" && it.vehicleId == a.vehicleId && it.startTs > a.startTs && it.startTs < b.startTs && FastStop.end(it, b.startTs) > a.endTs && FastStop.belongs(it, a.endTs)
        }

    /**
     * The stretch whose levels can be typed in: one with a trip that has no energy of its own, best one without any
     * value. Without a charge on the way that is the whole trip. Null when every stretch was measured.
     */
    fun editable(trips: List<Trip>, charges: List<Charge>): List<Trip>? {
        val all = stretches(trips, charges)
        val open = all.filter { s -> s.any { !measured(it) && !it.byLevel && !it.reportedOff } }
        return all.singleOrNull() ?: open.firstOrNull { s -> s.any { it.kwh == null && !it.byLevel } } ?: open.firstOrNull() ?: all.firstOrNull { s -> s.any { it.socEntry != null } }
    }

    /** The trips that "Clear" hands back with those of [stretch]: an entry of an older version can reach over a charge. */
    fun entryOf(stretch: List<Trip>, trips: List<Trip>): List<Trip> {
        val entries = stretch.mapNotNull { it.socEntry }.toSet()
        return trips.filter { it.socEntry in entries }
    }

    /** Whether [kwh] for all [trips] leaves something for those without a measured value. */
    fun fits(trips: List<Trip>, kwh: Double): Boolean = trips.all { measured(it) } || kwh > trips.filter { measured(it) }.sumOf { it.kwh!! }

    /** Energy for a drop from [start] to [end] %, or null when it cannot be calculated. */
    fun kwh(start: Double, end: Double, capacityKwh: Double?): Double? =
        if (capacityKwh == null || capacityKwh <= 0 || start <= end) null else (start - end) / 100 * capacityKwh

    /** [trips] (one shown trip, oldest first) with the levels: the first gets the start, the last the end. */
    fun set(trips: List<Trip>, start: Double, end: Double, capacityKwh: Double?): List<Trip> {
        val entry = trips.first().startTs
        val out = trips.mapIndexed { i, t ->
            t.copy(
                startSoc = if (i == 0) start else t.startSoc,
                endSoc = if (i == trips.lastIndex) end else t.endSoc,
                socEntry = entry,
                // What the user typed in counts now.
                reportedOff = false,
            )
        }
        return share(out, kwh(start, end, capacityKwh))
    }

    /** Hands the levels back to the app: what was typed in and calculated from it is removed, measured energy stays. */
    fun clear(trips: List<Trip>): List<Trip> = trips.map { t ->
        if (t.socEntry == null) t
        else t.copy(startSoc = null, endSoc = null, socEntry = null, kwh = t.kwh.takeIf { measured(t) }, kwhEstimated = false, packKwh = t.packKwh.takeIf { t.byLevel })
    }

    /**
     * After an import: when the history measured some trips of an entry, the others share what is
     * left of its energy, so together they never use more than the battery lost. Only the changed ones,
     * and none of an entry that reaches over a charge.
     */
    fun reshare(all: List<Trip>, capacityKwh: Double?, charges: List<Charge> = emptyList()): List<Trip> =
        all.filter { it.socEntry != null }.groupBy { it.vehicleId to it.socEntry }.values.flatMap { g ->
            val trips = g.sortedBy { it.startTs }
            if (trips.none { measured(it) } || trips.all { measured(it) } || stretches(trips, charges).size > 1) return@flatMap emptyList()
            val start = trips.first().startSoc ?: return@flatMap emptyList()
            val end = trips.last().endSoc ?: return@flatMap emptyList()
            val total = kwh(start, end, capacityKwh) ?: return@flatMap emptyList()
            share(trips, total).filterIndexed { i, t -> t != trips[i] }
        }

    /** The same with the size each entry was worked out with: the saved one ([Trip.packKwh]), otherwise [sizeAt] the start of the entry. */
    fun reshare(all: List<Trip>, sizeAt: (Long) -> Double?, charges: List<Charge> = emptyList()): List<Trip> =
        all.filter { it.socEntry != null }.groupBy { it.vehicleId to it.socEntry }.values
            .flatMap { g -> reshare(g, g.firstNotNullOfOrNull { it.packKwh } ?: sizeAt(g.first().socEntry!!), charges) }

    /** The [trips] of one entry with their energy worked out for [capacityKwh]; empty when the levels do not allow it, or the car was charged in between. */
    fun recalculate(trips: List<Trip>, capacityKwh: Double, charges: List<Charge>): List<Trip> {
        val sorted = trips.sortedBy { it.startTs }
        if (stretches(sorted, charges).size > 1) return emptyList()
        val total = kwh(sorted.first().startSoc ?: return emptyList(), sorted.last().endSoc ?: return emptyList(), capacityKwh)
        return if (total == null) emptyList() else share(sorted, total)
    }

    fun measured(t: Trip) = t.kwh != null && !t.kwhEstimated

    /** Shares [total], minus what was measured, by kilometres among the trips without a measured value. When nothing is left they keep what they have. */
    private fun share(trips: List<Trip>, total: Double?): List<Trip> {
        val km = trips.filterNot { measured(it) }.sumOf { it.distanceKm }
        val rest = total?.let { it - trips.filter { t -> measured(t) }.sumOf { t -> t.kwh!! } }?.takeIf { it > 0 && km > 0 }
        return trips.map { t ->
            if (measured(t) || rest == null) t
            else t.copy(kwh = Math.round(rest * t.distanceKm / km * 100) / 100.0, kwhEstimated = true)
        }
    }
}
