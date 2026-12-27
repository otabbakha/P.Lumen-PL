package app.plumen.domain

import app.plumen.car.Chargers
import app.plumen.db.Charge
import kotlinx.serialization.Serializable

/**
 * Which charging stops of the planned route are behind the user, by their position in the plan. Kept apart from
 * the route, because the map holds that one in memory and writes it back.
 */
@Serializable
data class StopsDone(
    /** When the route was planned: for another one all of this says nothing. */
    val at: Long,
    val done: Set<Int> = emptySet(),
    /** Those the user has seen vanish: they are not shown leaving a second time. */
    val seen: Set<Int> = emptySet(),
    /** Taken back by hand: P.Lumen does not mark them again by itself. */
    val kept: Set<Int> = emptySet(),
    /** One was done since the user last opened a place in the navigation app: now the first open one is next. */
    val moved: Boolean = false,
    /** How much less than planned (%) the car had when it left the last stop that is done. */
    val short: Double = 0.0,
    /** The last stop that is done was driven past, or nobody knows with how much the car left it: no level at the next one. */
    val unknown: Boolean = false,
) {
    /** A stop of the plan: where, how far along the road (km), and the level (%) the plan goes on with. */
    data class Place(val lat: Double, val lon: Double, val km: Double, val departSoc: Double)

    fun firstOpen(count: Int): Int = (0 until count).firstOrNull { it !in done } ?: count

    /** The place to open next in a navigation app, where [next] was the one after the last opened. */
    fun next(next: Int, count: Int): Int = if (moved || next in done) firstOpen(count) else next

    /** Done by hand or by driving on: the stops before it are behind the user as well. [short] is null when it is not known. */
    fun with(index: Int, short: Double? = 0.0): StopsDone {
        val all = done + (0..index).filter { it !in kept } + index
        return if (all == done) this else copy(done = all, kept = kept - index, moved = true, short = if (index == all.max()) short ?: 0.0 else this.short, unknown = if (index == all.max()) short == null else unknown)
    }

    fun without(index: Int) = copy(done = done - index, seen = seen - index, kept = kept + index, short = 0.0, unknown = false)

    /** Another station for the stop [index]: from there on the plan is a new one. */
    fun before(index: Int): StopsDone = StopsDone(at, done.before(index), seen.before(index), kept.before(index), moved, short, unknown)

    private fun Set<Int>.before(index: Int) = filterTo(mutableSetOf()) { it < index }

    /**
     * With the latest mileage [odoKm] and the way driven on the planned road [drivenKm], null when the car is not on it.
     * A stop is done when the car charged there and has gone on, or, after charging elsewhere, when it is well past it.
     */
    fun follow(stops: List<Place>, charges: List<Charge>, odoKm: Double?, drivenKm: Double?): StopsDone {
        fun free(i: Int) = i !in done && i !in kept
        // The last charge at each stop.
        val last = charges.filter { it.startTs >= at }.sortedBy { it.startTs }.mapNotNull { c ->
            val lat = c.latitude ?: return@mapNotNull null; val lon = c.longitude ?: return@mapNotNull null
            val near = stops.map { Chargers.distanceKm(lat, lon, it.lat, it.lon) }.withIndex().minByOrNull { it.value } ?: return@mapNotNull null
            if (near.value <= ChargeTarget.AT_STOP_KM) near.index to c else null
        }.toMap()
        fun short(i: Int) = last[i]?.socEnd?.let { (stops[i].departSoc - it).coerceAtLeast(0.0) }
        val charged = last.filterValues { c -> odoKm != null && c.odometerKm != null && odoKm - c.odometerKm >= GONE_KM }.keys.maxOrNull()
        val passed = if (drivenKm == null) -1 else stops.indexOfLast { it.km + GONE_KM <= drivenKm }
        var next = this
        if (charged != null && free(charged)) next = next.with(charged, short(charged))
        if (passed >= 0 && next.let { n -> passed !in n.done && passed !in n.kept }) next = next.with(passed, short(passed))
        return next
    }

    companion object {
        /** A "raw:" entry: not in backups. */
        const val KEY = "raw:stops_done"
        /** The car has gone on when it is this much further (km). */
        const val GONE_KM = 2.0
    }
}
