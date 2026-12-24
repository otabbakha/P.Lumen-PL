package app.plumen.domain

import app.plumen.db.Trip

/**
 * Where trips really ended. For some cars the trip history names the place of the start as the end,
 * also after a long way. Then the end is where the next trip starts when the mileage goes straight
 * on, for the newest trip where the car is parked, and otherwise not known. A round trip is known
 * as one by the next start. Only for showing: nothing of it is saved.
 */
object TripEnds {
    /** The car's latest position; [at]: its time, null when the car did not say. */
    data class Parked(val lat: Double, val lon: Double, val alt: Double?, val at: Long?, val odometerKm: Double?)

    enum class Source { REPORTED, NEXT_START, PARKED, UNKNOWN }

    /** So close to the start that the end may just be a copy of it. */
    private const val COPY_M = 50.0
    /** A way this short can really end there. */
    private const val SHORT_KM = 0.3
    /** Mileage is rounded in the history. */
    private const val SAME_KM = 0.5
    /** The clocks of the position and of the trip may differ a little. */
    private const val EARLY_SEC = 120L

    /** [trips] in any order, with their ends put right; the order stays. */
    fun resolve(trips: List<Trip>, parked: Parked?): List<Trip> {
        val ends = sources(trips, parked)
        return trips.map { t -> ends[t]?.second ?: t }
    }

    /** What each trip's end is taken from, with the trip as it is to be shown. */
    fun sources(trips: List<Trip>, parked: Parked?): Map<Trip, Pair<Source, Trip>> {
        val asc = trips.sortedBy { it.startTs }
        return asc.withIndex().associate { (i, t) -> t to end(t, asc.getOrNull(i + 1), parked) }
    }

    private fun end(t: Trip, next: Trip?, parked: Parked?): Pair<Source, Trip> {
        // From a file: there are addresses, but no positions.
        if (t.source == TripFile.SOURCE) return Source.UNKNOWN to t
        val from = point(t.startLat, t.startLon)
        val to = point(t.endLat, t.endLon)
        val copied = from != null && to != null && metres(from, to) <= COPY_M
        if (to != null && (!copied || t.distanceKm <= SHORT_KM)) return Source.REPORTED to t
        fun at(p: DayPlan.Point?, alt: Double?) = t.copy(endLat = p?.lat, endLon = p?.lon, endAlt = alt)
        val odo = t.endOdo
        if (next != null) {
            val start = point(next.startLat, next.startLon)
            val on = odo != null && next.startOdo != null && kotlin.math.abs(next.startOdo - odo) <= SAME_KM && next.startTs >= t.endTs - 60
            return if (on && start != null) Source.NEXT_START to at(start, next.startAlt) else Source.UNKNOWN to at(null, null)
        }
        // The car keeps the place of the start while it drives: only another one, or a later one, is the end.
        val here = parked?.takeIf { odo != null && it.odometerKm != null && kotlin.math.abs(it.odometerKm - odo) <= SAME_KM && (it.at == null || it.at >= t.endTs - EARLY_SEC) }
            ?.let { DayPlan.Point(it.lat, it.lon) }?.takeIf { from == null || metres(from, it) > DayPlan.SAME_PLACE_M }
        return if (here != null) Source.PARKED to at(here, parked.alt) else Source.UNKNOWN to at(null, null)
    }

    private fun point(lat: Double?, lon: Double?) = if (lat != null && lon != null) DayPlan.Point(lat, lon) else null
    private fun metres(a: DayPlan.Point, b: DayPlan.Point) = MyPlaces.distanceM(a.lat, a.lon, b.lat, b.lon)
}
