package app.plumen.car

import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.Stations

/** A charging stop on the way, levels in %. */
internal data class AutoStop(val name: String, val lat: Double, val lon: Double, val km: Double, val arriveSoc: Double, val departSoc: Double, val chargeMin: Int)

/**
 * The planned route as the car shows it. [target] is the stop the car is heading for, or their number
 * for the destination; [drivenKm] how far the car's last reported position lies along the road.
 */
internal data class AutoRoute(
    val stops: List<AutoStop>, val name: String, val lat: Double, val lon: Double, val km: Double,
    /** At the destination; null when the plan does not get there. */
    val arriveSoc: Double?,
    val target: Int, val drivenKm: Double?,
) {
    /** Level on arrival at the next stop, or at the destination after the last one. */
    val nextSoc: Double? get() = stops.getOrNull(target)?.arriveSoc ?: arriveSoc.takeIf { target >= stops.size }

    companion object {
        /** The car's position belongs to the route when it is at most this far from the road (km). */
        private const val ON_ROAD_KM = 2.0
        /** A station lies a little before or behind the point where the car reports to be parked. */
        private const val AT_STOP_KM = 1.5

        /**
         * Null when the car has arrived. While driving many cars only report where they were parked last. That is
         * enough here: a car that charged at a stop is on the way to the next one.
         */
        fun of(p: Planned, lat: Double?, lon: Double?): AutoRoute? {
            val road = p.plan.road
            val driven = if (lat == null || lon == null) null else road.points
                .map { it.km to Chargers.distanceKm(lat, lon, it.lat, it.lon) }.minByOrNull { it.second }?.takeIf { it.second <= ON_ROAD_KM }?.first
            if (driven != null && road.km > 2 * AT_STOP_KM && driven >= road.km - AT_STOP_KM) return null
            val stops = p.plan.stops.map { AutoStop(it.at.charger.name, it.at.charger.lat, it.at.charger.lon, it.at.alongKm, it.arriveSoc, it.departSoc, it.chargeMin) }
            val passed = driven?.let { d -> stops.count { it.km <= d + AT_STOP_KM } } ?: 0
            val complete = p.plan.reachable && p.stations != Stations.LOADING && p.stations != Stations.FAILED
            // The one opened last in the navigation app is on the way as well.
            return AutoRoute(stops, p.dest.name, p.dest.lat, p.dest.lon, p.plan.distanceKm, p.plan.arriveSoc.takeIf { complete },
                maxOf(passed, minOf(p.next - 1, stops.size - 1)).coerceAtLeast(0), driven)
        }
    }
}

/** [size] entries, at most [most] of them: those behind the car go first, then the ones before the last. */
internal fun shownStops(size: Int, target: Int, most: Int): List<Int> {
    if (size <= most) return (0 until size).toList()
    val from = minOf(target, size - most)
    return (from until from + most - 1).toList() + (size - 1)
}
