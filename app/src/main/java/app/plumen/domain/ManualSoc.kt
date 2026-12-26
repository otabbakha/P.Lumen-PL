package app.plumen.domain

import app.plumen.db.Trip

/**
 * Battery levels the user typed in for a trip (or for merged trips as a whole) without a measured
 * consumption. The energy is calculated from them like the automatic estimate and marked the same
 * way; a measured value from the trip history still replaces it. All trips of one entry carry the
 * same [Trip.socEntry], and [SocLog] leaves them alone.
 */
object ManualSoc {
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
     * left of its energy, so together they never use more than the battery lost. Only the changed ones.
     */
    fun reshare(all: List<Trip>, capacityKwh: Double?): List<Trip> =
        all.filter { it.socEntry != null }.groupBy { it.vehicleId to it.socEntry }.values.flatMap { g ->
            val trips = g.sortedBy { it.startTs }
            if (trips.none { measured(it) } || trips.all { measured(it) }) return@flatMap emptyList()
            val start = trips.first().startSoc ?: return@flatMap emptyList()
            val end = trips.last().endSoc ?: return@flatMap emptyList()
            val total = kwh(start, end, capacityKwh) ?: return@flatMap emptyList()
            share(trips, total).filterIndexed { i, t -> t != trips[i] }
        }

    /** The same with the size each entry was worked out with: the saved one ([Trip.packKwh]), otherwise [sizeAt] the start of the entry. */
    fun reshare(all: List<Trip>, sizeAt: (Long) -> Double?): List<Trip> =
        all.filter { it.socEntry != null }.groupBy { it.vehicleId to it.socEntry }.values
            .flatMap { g -> reshare(g, g.firstNotNullOfOrNull { it.packKwh } ?: sizeAt(g.first().socEntry!!)) }

    /** The [trips] of one entry with their energy worked out for [capacityKwh]; empty when the levels do not allow it. */
    fun recalculate(trips: List<Trip>, capacityKwh: Double): List<Trip> {
        val sorted = trips.sortedBy { it.startTs }
        val total = kwh(sorted.first().startSoc ?: return emptyList(), sorted.last().endSoc ?: return emptyList(), capacityKwh)
        return if (total == null) emptyList() else share(sorted, total)
    }

    fun measured(t: Trip) = t.kwh != null && !t.kwhEstimated

    /** Shares [total], minus what was measured, by kilometres among the trips without a measured value. */
    private fun share(trips: List<Trip>, total: Double?): List<Trip> {
        val km = trips.filterNot { measured(it) }.sumOf { it.distanceKm }
        val rest = total?.let { it - trips.filter { t -> measured(t) }.sumOf { t -> t.kwh!! } }?.takeIf { it > 0 && km > 0 }
        return trips.map { t ->
            if (measured(t)) t
            else t.copy(kwh = rest?.let { Math.round(it * t.distanceKm / km * 100) / 100.0 }, kwhEstimated = rest != null)
        }
    }
}
