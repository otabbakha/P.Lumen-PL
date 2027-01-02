package app.plumen.domain

import app.plumen.car.Chargers
import app.plumen.db.Charge
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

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
    /** How much less than planned (%) the car had when it left the last stop that is done; below 0 it had more. */
    val short: Double = 0.0,
    /** The last stop that is done was driven past, or nobody knows with how much the car left it: no level at the next one. */
    val unknown: Boolean = false,
    /** Where the car last went on after a charge; null: where the route was planned. */
    val from: From? = null,
    /** The charge the car has not driven on from. */
    val hold: Hold? = null,
    /** The level the car drove off with, see [Left]. */
    val left: Left? = null,
    /**
     * When (epoch seconds) the car had the planned level at an open stop where it charges. Soon after that the stop is not shown
     * any more, see [shown]; [done] waits until the car has gone on, because the level it leaves with counts for the arrival.
     */
    val reached: Map<Int, Long> = emptyMap(),
) {
    /** Where on the road (km), with which mileage and level (%), as far as known. [stop]: at this planned stop. */
    @Serializable
    data class From(val km: Double? = null, val odoKm: Double? = null, val soc: Double? = null, val stop: Int? = null)

    /** What is used while standing at the mileage [odoKm], like heating before the drive, says nothing about the drive: [soc] is the last level there. */
    @Serializable
    data class Left(val odoKm: Double, val soc: Double)

    /** Charging, or charged at an open [stop] of the plan, their number for the destination. [soc]: the level the car came with. */
    @Serializable
    data class Hold(val soc: Double? = null, val stop: Int? = null, val running: Boolean = false)

    /** A stop of the plan: where, how far along the road (km), and the level (%) the plan goes on with. Not [enough]: that does not get the car to the destination. */
    data class Place(val lat: Double, val lon: Double, val km: Double, val departSoc: Double, val enough: Boolean = true)

    fun firstOpen(count: Int): Int = (0 until count).firstOrNull { it !in done } ?: count

    /** The place to open next in a navigation app, where [next] was the one after the last opened. */
    fun next(next: Int, count: Int): Int = if (moved || next in done) firstOpen(count) else next

    /** What is [Marks.next] and where the car is, of the [stops] as [shown]; [opened] is the place after the last one opened in a navigation app, [driving]: a drive is under way. */
    fun marks(opened: Int, stops: List<Place>, s: VehicleStatus?, now: Long, driving: Boolean = false): Marks {
        val here = (if (driving) null else here(stops, s, now)) ?: return Marks(null, next(opened, stops.size))
        return Marks(here, (here + 1 until stops.size).firstOrNull { it !in done } ?: stops.size)
    }

    /** The places of the route with a word behind their name, the number of stops for the destination. */
    data class Marks(val here: Int?, val next: Int)

    /** The open stop the car stands at: it charges or charged there, or it has parked there since the route was planned. */
    private fun here(stops: List<Place>, s: VehicleStatus?, now: Long): Int? {
        if (s == null || s.moving) return null
        val i = hold?.stop ?: parkedAt(stops, s, now) ?: return null
        val odo = from?.takeIf { hold?.running == false && it.stop == i }?.odoKm
        val gone = odo != null && s.odometerKm != null && s.odometerKm - odo >= MOVED_KM
        return i.takeIf { it in stops.indices && it !in done && !gone }
    }

    private fun parkedAt(stops: List<Place>, s: VehicleStatus, now: Long): Int? {
        val lat = s.latitude ?: return null; val lon = s.longitude ?: return null; val seen = s.positionAt ?: return null
        // On the road the car can keep an old position, and an old report does not tell where it is now.
        if (s.ignitionOn || seen <= at || seen < (s.odometerAt ?: 0) - SAME_TIME_SEC || now - s.fetchedAt > VehicleStatus.FRESH) return null
        val near = stops.map { Chargers.distanceKm(lat, lon, it.lat, it.lon) }.withIndex().filter { it.index !in done }.minByOrNull { it.value } ?: return null
        return near.index.takeIf { near.value <= ChargeTarget.AT_STOP_KM }
    }

    /** As the lists show it at [now]: a stop with the planned level is behind the user as well, like those before it that were not brought back. */
    fun shown(now: Long): StopsDone {
        val last = reached.filter { (i, since) -> i !in done && now - since >= REACHED_SEC }.keys.maxOrNull() ?: return this
        return copy(done = done + (0..last).filter { it !in kept })
    }

    /** With the car's level [soc] at [now]: remembers when it was the planned one at the stop where it charges. A higher or lower one later changes nothing. */
    fun charging(stops: List<Place>, soc: Double?, now: Long): StopsDone {
        val i = hold?.stop?.takeIf { it in stops.indices && it !in done && it !in kept && it !in reached } ?: return this
        return if (soc == null || !stops[i].enough || soc.roundToInt() < stops[i].departSoc.roundToInt()) this else copy(reached = reached + (i to now))
    }

    /** Done by hand or by driving on: the stops before it are behind the user as well. [short] is null when it is not known. */
    fun with(index: Int, short: Double? = 0.0): StopsDone {
        val all = done + (0..index).filter { it !in kept } + index
        return if (all == done) this else copy(done = all, kept = kept - index, moved = true, short = if (index == all.max()) short ?: 0.0 else this.short, unknown = if (index == all.max()) short == null else unknown)
    }

    /** Brought back by the user: it stays until it is done by hand, and it is next when it is the first open one. */
    fun without(index: Int) = copy(done = done - index, seen = seen - index, kept = kept + index, moved = true, short = 0.0, unknown = false, reached = reached - index)

    /** Another station for the stop [index]: from there on the plan is a new one. */
    fun before(index: Int): StopsDone = copy(
        done = done.before(index), seen = seen.before(index), kept = kept.before(index),
        from = from?.let { if ((it.stop ?: -1) >= index) it.copy(stop = null) else it }, hold = hold?.takeIf { (it.stop ?: -1) < index }, reached = reached.filterKeys { it < index },
    )

    private fun Set<Int>.before(index: Int) = filterTo(mutableSetOf()) { it < index }

    /**
     * With the latest mileage [odoKm] and the way driven on the planned road [drivenKm], null when the car is not on it.
     * A stop is done when the car charged there and has gone on, or, after charging elsewhere, when it is well past it.
     */
    fun follow(stops: List<Place>, charges: List<Charge>, odoKm: Double?, drivenKm: Double?): StopsDone {
        fun free(i: Int) = i !in done && i !in kept
        // The last charge at each stop.
        val last = charges.filter { it.startTs >= at }.sortedBy { it.startTs }.mapNotNull { c -> stopOf(c, stops)?.let { it to c } }.toMap()
        fun short(i: Int) = last[i]?.socEnd?.let { stops[i].departSoc - it }
        val charged = last.filterValues { c -> odoKm != null && c.odometerKm != null && odoKm - c.odometerKm >= GONE_KM }.keys.maxOrNull()
        val passed = if (drivenKm == null) -1 else stops.indexOfLast { it.km + GONE_KM <= drivenKm }
        var next = this
        if (charged != null && free(charged)) next = next.with(charged, short(charged))
        if (passed >= 0 && next.let { n -> passed !in n.done && passed !in n.kept }) next = next.with(passed, short(passed))
        return next
    }

    /** The planned stop where [c] was. */
    private fun stopOf(c: Charge, stops: List<Place>): Int? {
        val lat = c.latitude ?: return null; val lon = c.longitude ?: return null
        val near = stops.map { Chargers.distanceKm(lat, lon, it.lat, it.lon) }.withIndex().minByOrNull { it.value } ?: return null
        return near.index.takeIf { near.value <= ChargeTarget.AT_STOP_KM }
    }

    /**
     * Remembers the last charge that went on after planning: from its end on the level on arrival is worked out. The route was
     * planned with [startSoc] and [startOdo]; [driven] tells how far along the road (km) a place is, null away from it.
     * A charge at the destination, [endKm], does not start anything new.
     */
    fun charged(stops: List<Place>, charges: List<Charge>, startSoc: Double, startOdo: Double?, endKm: Double = Double.MAX_VALUE, driven: (Double?, Double?) -> Double?): StopsDone {
        val all = charges.filter { it.kind == "charge" && (it.endTs ?: Long.MAX_VALUE) > at }.sortedBy { it.startTs }
        val c = all.lastOrNull() ?: return copy(from = null, hold = null)
        fun stop(c: Charge) = when {
            c.startTs < at -> null
            endKm > 2 * AT_END_KM && (driven(c.latitude, c.longitude) ?: 0.0) >= endKm - AT_END_KM -> stops.size
            else -> stopOf(c, stops)
        }
        val ended = all.lastOrNull { it.endTs != null && stop(it) != stops.size }?.let { e ->
            val i = stop(e)
            val km = when {
                i != null -> stops[i].km
                e.startTs < at -> 0.0
                else -> driven(e.latitude, e.longitude) ?: if (startOdo == null) null else e.odometerKm?.let { (it - startOdo).coerceAtLeast(0.0) }
            }
            From(km, e.odometerKm, e.socEnd, i)
        }
        val i = stop(c)
        val came = if (c.startTs < at) startSoc else if (i == null) c.socStart else all.first { stop(it) == i }.socStart
        return copy(from = ended, hold = if (c.endTs == null || i != null && i !in done) Hold(came, i, c.endTs == null) else null)
    }

    /** With the car's level [soc] at the mileage [odoKm]: as long as it has not driven on, that is the level it drives off with. */
    fun standing(startOdo: Double?, odoKm: Double?, soc: Double?): StopsDone {
        val base = (if (from == null) startOdo else from.odoKm) ?: return copy(left = null)
        if (odoKm != null && soc != null && odoKm - base < MOVED_KM) return copy(left = Left(base, soc))
        return if (left?.odoKm == base) this else copy(left = null)
    }

    companion object {
        /** Below this way (km) the car has not driven. */
        const val MOVED_KM = 0.5
        /** A charger at the destination lies up to this far before the end of the road (km). */
        private const val AT_END_KM = 1.5
        /** A "raw:" entry: not in backups. */
        const val KEY = "raw:stops_done"
        /** The car has gone on when it is this much further (km). */
        const val GONE_KM = 2.0
        /** With the planned level, a stop is still shown this long (s): time to unplug. */
        const val REACHED_SEC = 180L
        /** A position this much older (s) than the mileage is from before. */
        private const val SAME_TIME_SEC = 120L
    }
}
