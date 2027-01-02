package app.plumen.domain

import app.plumen.db.Trip

/** The car has never told where it is: once it says so itself, or when several trips came without any place. */
object NoPlace {
    private const val TRIPS = 3

    /** [trips] as they are saved. */
    fun silent(s: VehicleStatus?, trips: List<Trip>): Boolean {
        if (app.plumen.tmpPage == "ohneort") return true
        if (s == null || s.latitude != null && s.longitude != null) return false
        val last = trips.filter { it.source != TripFile.SOURCE }.sortedByDescending { it.startTs }.take(TRIPS)
        return s.locationOff || last.size == TRIPS && last.all { it.startLat == null && it.endLat == null }
    }
}
