package app.plumen.car

import app.plumen.domain.StopsDone
import app.plumen.domain.VehicleStatus
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.Stations
import app.plumen.ui.screens.arrivals
import app.plumen.ui.screens.restKm

/** A charging stop on the way, levels in %. [about]: the one on arrival follows the drive. */
internal data class AutoStop(val name: String, val lat: Double, val lon: Double, val km: Double, val arriveSoc: Double?, val departSoc: Double, val chargeMin: Int, val about: Boolean = false)

/**
 * The planned route as the car shows it. [target] is the stop the car is heading for, or their number
 * for the destination; [drivenKm] how far the car's last reported position lies along the road.
 */
internal data class AutoRoute(
    val stops: List<AutoStop>, val name: String, val lat: Double, val lon: Double, val km: Double,
    /** At the destination; null when the plan does not get there. */
    val arriveSoc: Double?,
    val target: Int, val drivenKm: Double?,
    /** Stops that are behind the car, see [StopsDone]. */
    val done: Set<Int> = emptySet(),
    /** Nobody knows the level at the next place. */
    val unknown: Boolean = false,
    /** [arriveSoc] follows the drive. */
    val about: Boolean = false,
    /** From the car to the next stop, or to the destination after the last one; null when it is not certain. */
    val restKm: Double? = null,
) {
    /** Level on arrival at the next stop, or at the destination after the last one. */
    val nextSoc: Double? get() = if (target < stops.size) stops[target].arriveSoc else arriveSoc

    companion object {
        /** The car's position belongs to the route when it is at most this far from the road (km). */
        private const val ON_ROAD_KM = 2.0
        /** A station lies a little before or behind the point where the car reports to be parked. */
        private const val AT_STOP_KM = 1.5

        /** How far along the planned road the car is (km); null when its place does not belong to it. */
        fun driven(p: Planned, lat: Double?, lon: Double?): Double? = if (lat == null || lon == null) null else p.plan.road.points
            .map { it.km to Chargers.distanceKm(lat, lon, it.lat, it.lon) }.minByOrNull { it.second }?.takeIf { it.second <= ON_ROAD_KM }?.first

        /**
         * Null when the car has arrived. While driving many cars only report where they were parked last. That is
         * enough here: a car that charged at a stop is on the way to the next one.
         */
        fun of(p: Planned, lat: Double?, lon: Double?, behind: StopsDone? = null, s: VehicleStatus? = null, now: Long = System.currentTimeMillis() / 1000): AutoRoute? {
            val road = p.plan.road
            val driven = driven(p, lat, lon)
            val done = behind?.takeIf { it.at == p.at } ?: StopsDone(p.at)
            val open = done.firstOpen(p.plan.stops.size)
            if (driven != null && road.km > 2 * AT_STOP_KM && driven >= road.km - AT_STOP_KM) return null
            val arrive = p.arrivals(done, s)
            val stops = p.plan.stops.mapIndexed { i, it -> AutoStop(it.at.charger.name, it.at.charger.lat, it.at.charger.lon, it.at.alongKm, arrive[i].soc, it.departSoc, it.chargeMin, arrive[i].about) }
            val passed = driven?.let { d -> stops.count { it.km <= d + AT_STOP_KM } } ?: 0
            val complete = p.plan.reachable && p.stations != Stations.LOADING && p.stations != Stations.FAILED
            // The one opened last in the navigation app is on the way as well.
            var target = maxOf(passed, done.next(p.next, stops.size) - 1, open).coerceAtMost(stops.size)
            while (target in done.done) target++
            return AutoRoute(stops, p.dest.name, p.dest.lat, p.dest.lon, p.plan.distanceKm, arrive.last().soc?.takeIf { complete && it >= 0 },
                target, driven, done.done, arrive[open].unknown, arrive.last().about, s?.takeIf { complete }?.let { p.restKm(target, done, it, now) })
        }
    }
}

/** [size] entries, at most [most] of them: those behind the car go first, then the ones before the last. */
internal fun shownStops(size: Int, target: Int, most: Int): List<Int> {
    if (size <= most) return (0 until size).toList()
    val from = minOf(target, size - most)
    return (from until from + most - 1).toList() + (size - 1)
}
