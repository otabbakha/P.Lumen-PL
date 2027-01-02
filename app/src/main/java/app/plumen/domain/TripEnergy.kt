package app.plumen.domain

import app.plumen.db.Trip

/**
 * Energy of trips that was calculated from the battery level is only as right as the battery size it
 * was calculated with. Trips before [since] still have the nominal size (or that of another trip
 * log), newer ones the measured [capacityKwh]. Side by side the old ones look much too thirsty, so
 * comparisons go through here, unless they were worked out again and saved ([Trip.packKwh], see
 * [TripRecalc]). Nothing is saved here. [since] is 0 when the size never changed.
 */
data class TripEnergy(
    val capacityKwh: Double?, val since: Long,
    /** New trips are worked out from the battery level (see [LevelUse]); the ones before have an energy that is too low. */
    val byLevel: Boolean = false,
) {
    /** From the battery level: marked as such, or saved by another trip log that worked it out that way (see [Trip.source]). */
    private fun byLevel(t: Trip) = t.kwh != null && (t.kwhEstimated || t.source == "live")
    /** A corrected trip (see [TripProof]) keeps its value: it comes from what the battery lost, not from its size. */
    fun old(t: Trip) = byLevel(t) && t.startTs < since && t.packKwh == null && !t.reportedOff

    /**
     * [trips] with energy values of one kind: old ones worked out again from their own two levels.
     * Where a level is missing (trips that share one reading), the energy is left out.
     */
    fun comparable(trips: List<Trip>): List<Trip> = trips.map { t ->
        if (byLevel && reported(t)) capacityKwh?.let { LevelUse.apply(t, it) }?.let { it.copy(kwh = it.sumKwh) } ?: t.copy(kwh = null)
        else if (!old(t)) LevelUse.tiny(t)?.let { t.copy(kwh = it) } ?: t
        else {
            val drop = if (t.startSoc != null && t.endSoc != null) t.startSoc - t.endSoc else 0.0
            t.copy(kwh = if (drop > 0 && capacityKwh != null) drop / 100 * capacityKwh else null)
        }
    }

    /** Old values stand next to others in [trips]: their average is only rough and no reason for praise or blame. */
    fun mixed(trips: List<Trip>): Boolean =
        trips.any(::old) && trips.any { it.kwh != null && !old(it) } || trips.any { it.byLevel && it.sumKwh != null } && trips.any(::reported)

    /** With the energy as the trip history reported it. */
    private fun reported(t: Trip) = t.kwh != null && !t.kwhEstimated && !t.byLevel && t.source == "cloud" && t.socEntry == null
}
