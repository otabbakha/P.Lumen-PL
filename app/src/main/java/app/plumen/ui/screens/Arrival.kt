package app.plumen.ui.screens

import app.plumen.car.AutoRoute
import app.plumen.car.Chargers
import app.plumen.domain.ChargeTarget
import app.plumen.domain.StopsDone
import app.plumen.domain.VehicleStatus
import app.plumen.route.RoutePlanner
import app.plumen.route.RoutePoint

/**
 * The battery level (%) on arrival at one place of the route. [about]: worked out from how the drive went so far.
 * [soc] is null when the battery does not last ([low]) or when nobody knows ([unknown]).
 */
internal data class Arrival(val soc: Double?, val about: Boolean = false, val low: Boolean = false, val unknown: Boolean = false)

/** The planned consumption of this many km slows down how quickly the real one counts. */
private const val STEADY_KM = 30.0
private const val LEAST = 0.7
private const val MOST = 1.3
/** This far beyond the next place (km), the drive has nothing to do with the plan any more. */
private const val BEYOND_KM = 10.0
/** When this much (%) should be used and the level has not even fallen by [FELL_SOC], the car does not report it on the way. */
private const val STUCK_SOC = 5.0
private const val FELL_SOC = 1.0
/** A position this much older (s) than the mileage lies too far back. */
private const val SAME_TIME_SEC = 120L
/** A mileage this old (s) no longer tells where the car is now. */
private const val FRESH_SEC = 300L
/** With a mileage this old (s) the rest of the way would be far off. */
private const val REST_SEC = 900L

/**
 * The level on arrival at every stop and, last, at the destination. The next open place follows the car ([s]): what is in the
 * battery now, less what the plan needs for the rest of the way, more or less by how the car used it so far. The ones behind it
 * stay as planned, because the car charges before; only with more in the battery than planned it goes on with that.
 */
internal fun Planned.arrivals(done: StopsDone, s: VehicleStatus?): List<Arrival> {
    val stops = plan.stops
    val list = stops.map { Arrival(it.arriveSoc) }.toMutableList()
    list += Arrival(plan.arriveSoc, low = low(plan.arriveSoc))
    val next = done.firstOpen(stops.size)
    list[next] = following(next, done, s) ?: departed(next, done, list[next])
    var before = list[next]
    for (i in next + 1..stops.size) {
        val extra = (before.soc ?: 0.0) - stops[i - 1].departSoc
        if (extra <= 0) break
        val soc = (list[i].soc!! + extra).coerceAtMost(100.0)
        before = Arrival(soc, about = true, low = i == stops.size && low(soc))
        list[i] = before
    }
    return list
}

/** Without the car's values: as planned, only with the level it really went on with after the last stop. */
private fun Planned.departed(next: Int, done: StopsDone, planned: Arrival): Arrival {
    if (next == 0 || next - 1 !in done.done) return planned
    if (done.unknown) return Arrival(null, unknown = true)
    if (done.short == 0.0) return planned
    return level(planned.soc!! - done.short)
}

/** By the number that is shown: a stop often lies right at the reserve. */
private fun Planned.low(soc: Double) = Math.round(soc) < input.minArriveSoc

private fun Planned.level(soc: Double) = Arrival(soc.coerceAtMost(100.0).takeIf { it >= 0 }, about = true, low = low(soc))

/**
 * How far the car is along the road ([km]), out of its position when it is new ([seen]), else out of its mileage. [gone]: the way
 * since the start or the last charge, [back] of it from that stop back to the road.
 */
private class Way(val km: Double, val gone: Double?, val back: Double, val seen: Boolean)

/** Null when the car does not say enough. */
private fun Planned.way(done: StopsDone, s: VehicleStatus): Way? {
    val from = done.from
    val fromKm = if (from == null) 0.0 else from.km
    val fromOdo = if (from == null) input.startOdo else from.odoKm
    val back = from?.stop?.let { plan.stops.getOrNull(it) }?.let { it.at.detourKm / 2 } ?: 0.0
    val gone = if (fromOdo == null) null else s.odometerKm?.let { (it - fromOdo).coerceAtLeast(0.0) }
    val seen = AutoRoute.driven(this, s.latitude, s.longitude)?.takeIf {
        val at = s.positionAt
        at != null && at > this.at && at >= (s.odometerAt ?: s.updatedAt ?: Long.MAX_VALUE) - SAME_TIME_SEC && it >= (fromKm ?: 0.0) - BEYOND_KM
    }
    val pos = seen ?: if (fromKm == null || gone == null) return null else fromKm + (gone - back).coerceAtLeast(0.0)
    return Way(pos, gone, back, seen != null)
}

/**
 * The place on the planned road the car has come to by its mileage and the usual speed since then, while its last position lies further back. Null when
 * the position is as new as the mileage, and when it is not certain that the car is still on that road.
 */
internal fun Planned.placeOnRoad(done: StopsDone, s: VehicleStatus, now: Long): RoutePoint? {
    val odoAt = s.odometerAt ?: return null
    val posAt = s.positionAt ?: return null
    if (done.hold != null || now - odoAt > FRESH_SEC || posAt >= odoAt - SAME_TIME_SEC) return null
    val lat = s.latitude ?: return null; val lon = s.longitude ?: return null
    // A station it charged at can lie further from the road.
    val last = AutoRoute.driven(this, lat, lon)
        ?: places().firstOrNull { Chargers.distanceKm(lat, lon, it.lat, it.lon) <= ChargeTarget.AT_STOP_KM }?.km ?: return null
    val way = way(done, s) ?: return null
    if ((way.gone ?: 0.0) < StopsDone.MOVED_KM || last > way.km + BEYOND_KM) return null
    val stop = plan.stops.getOrNull(done.firstOpen(plan.stops.size))
    // Much further than the next stop: it went another way, or past it.
    if (way.km > (stop?.at?.let { it.alongKm + it.detourKm / 2 } ?: plan.road.km) + BEYOND_KM) return null
    // It has driven on since the mileage: a station it has passed is worse at the top than one too many at the end.
    val since = (now - odoAt).coerceAtLeast(0) / 60.0 * plan.road.km / plan.road.minutes.coerceAtLeast(1.0)
    return plan.road.at((way.km + since).coerceAtMost(maxOf(way.km, stop?.at?.alongKm ?: plan.road.km)))
}

/**
 * The way (km) from the car to the stop [target], behind the last one to the destination, by its mileage or a new position.
 * Null when it is not certain where the car is: without a mileage now or at the start or the last charge, with an old one, at a charger, and past the place.
 */
internal fun Planned.restKm(target: Int, done: StopsDone, s: VehicleStatus, now: Long): Double? {
    val at = s.odometerAt ?: s.updatedAt ?: return null
    if (done.hold != null || now - at > REST_SEC) return null
    val way = way(done, s) ?: return null
    val stop = plan.stops.getOrNull(target)
    val goal = stop?.at?.alongKm ?: plan.road.km
    val off = stop?.let { it.at.detourKm / 2 } ?: 0.0
    val over = (way.km - goal).coerceAtLeast(0.0)
    if (over > off + BEYOND_KM) return null
    return (goal - way.km).coerceAtLeast(0.0) + (off - over).coerceAtLeast(0.0) + (way.back - (way.gone ?: way.back)).coerceAtLeast(0.0)
}

/** Null when the car does not say enough. */
private fun Planned.following(next: Int, done: StopsDone, s: VehicleStatus?): Arrival? {
    val hold = done.hold
    // Already there: the level it came with.
    if (hold != null && hold.stop == next) return hold.soc?.let { Arrival(it, low = low(it)) }
    // The level rises, nothing is worked out from it.
    if (hold != null && hold.running && hold.stop != null) return null
    val soc = (if (hold?.running == true) hold.soc else s?.soc) ?: return null
    if (s == null) return null

    val from = done.from
    val fromKm = if (from == null) 0.0 else from.km
    val fromOdo = if (from == null) input.startOdo else from.odoKm
    val way = way(done, s) ?: return null
    val pos = way.km; val gone = way.gone; val back = way.back
    val moved = (gone ?: (pos - (fromKm ?: 0.0))) >= StopsDone.MOVED_KM
    if (from == null && !moved && soc == input.startSoc) return null

    val stop = plan.stops.getOrNull(next)
    val goal = stop?.at?.alongKm ?: plan.road.km
    val off = stop?.let { it.at.detourKm / 2 } ?: 0.0
    val over = (pos - goal).coerceAtLeast(0.0)
    if (over > off + BEYOND_KM) return Arrival(null, unknown = true)

    val use = RoutePlanner.Use(plan.road, input)
    val here = minOf(pos, goal)
    val aside = use.extra((off - over).coerceAtLeast(0.0) + (back - (gone ?: back)).coerceAtLeast(0.0))
    val rest = use.between(here, goal) + aside
    val fromSoc = done.left?.takeIf { it.odoKm == fromOdo }?.soc ?: if (from == null) input.startSoc else from.soc
    val f = if (fromSoc == null || fromKm == null || !moved) 1.0 else {
        val steady = use.between(0.0, plan.road.km) / plan.road.km.coerceAtLeast(1.0) * STEADY_KM
        val plannedUse = use.between(fromKm, here) + use.extra(minOf(gone ?: back, back))
        if (plannedUse >= STUCK_SOC && fromSoc - soc < FELL_SOC) return null
        // Down a long hill there is next to nothing to compare with.
        if (plannedUse + steady <= 0 || plannedUse < -steady / 2) 1.0 else ((fromSoc - soc + steady) / (plannedUse + steady)).coerceIn(LEAST, MOST)
    }
    // What comes back downhill is not made more by a high consumption.
    val arrive = soc - if (rest > 0) rest * f else rest
    // On top of a hill something must be left as well.
    val lowest = soc - (use.needed(here, goal) + aside) * f
    return level(if (lowest < 0) minOf(lowest, arrive) else arrive)
}
