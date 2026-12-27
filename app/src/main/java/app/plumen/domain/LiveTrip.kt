package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import kotlinx.serialization.Serializable

/**
 * Where the drive under way began: the last reading before it, or for a car that was charging then the
 * first one after. The trip history often only has a drive after it ended, so the car display works out
 * the running one from the mileage and the energy in the battery. Nothing here is saved as a trip.
 * After a short stop, also at a charger, it goes on: the parts [before] count like merged trips.
 */
@Serializable
data class LiveTrip(
    /** Time of the reading before the drive. */
    val at: Long,
    /** Mileage at the start; null when P.Lumen did not see it. */
    val odoKm: Double? = null,
    /** Energy in the battery at the start (kWh, corrected like that of trips when [corrected]) and its level; null when unknown. */
    val kwh: Double? = null,
    val soc: Double? = null,
    val corrected: Boolean = false,
    /** The latest reading on the road. */
    val lastAt: Long,
    /** The car said that it is parked. */
    val ended: Boolean = false,
    /** The latest reading on the road, or the first one after parking: where this part ends for now. */
    val last: End? = null,
    /** The parts of this drive before short stops, oldest first. */
    val before: List<LiveTrip> = emptyList(),
    /** Parked at a fast charger after this part ... */
    val fast: Boolean = false,
    /** ... and the first reading after charging; null while it still charged at the latest one. */
    val fastEnd: Long? = null,
    /** When it left at the earliest, by the way until the first reading on the road; [at] can be much older. */
    val left: Long? = null,
) {
    @Serializable
    data class End(val at: Long, val odoKm: Double? = null, val kwh: Double? = null, val soc: Double? = null, val corrected: Boolean = false, val temp: Double? = null) {
        constructor(s: VehicleStatus) : this(s.fetchedAt, s.odometerKm, s.energyNowKwh, s.soc, s.kwhCorrected, s.outsideTemp)
    }

    fun running(now: Long) = !ended && now - lastAt < PAUSE_SEC

    /** Like [trip], with the parts before short stops, newest last; null when the part under way is unknown. */
    fun trips(s: VehicleStatus, vehicleId: String, sizeKwh: Double?): List<Trip>? {
        val now = trip(s, vehicleId, sizeKwh) ?: return null
        return before.mapNotNull { p -> p.last?.let { p.trip(it, s.powertrain, vehicleId, sizeKwh) } } + now
    }

    /**
     * This part so far as a trip, for calculating only; null when its start or the mileage is unknown.
     * [sizeKwh] for cars whose trips are worked out from the battery level, see [LevelUse].
     */
    fun trip(s: VehicleStatus, vehicleId: String, sizeKwh: Double?): Trip? = trip(End(s), s.powertrain, vehicleId, sizeKwh)

    private fun trip(s: End, powertrain: Powertrain, vehicleId: String, sizeKwh: Double?): Trip? {
        val km = odoKm?.let { a -> s.odoKm?.let { it - a } }?.takeIf { it >= 0 } ?: return null
        val used = when {
            powertrain != Powertrain.ELECTRIC -> null
            sizeKwh != null -> soc?.let { a -> s.soc?.let { a - it } }?.takeIf { it >= SocLog.MIN_DROP }?.let { it / 100 * sizeKwh }
            corrected != s.corrected -> null
            else -> kwh?.let { a -> s.kwh?.let { a - it } }?.takeIf { it > 0 }
        }
        return Trip(vehicleId = vehicleId, startTs = at, endTs = s.at, distanceKm = km, startOdo = odoKm, endOdo = s.odoKm, kwh = used, kwhEstimated = used != null && sizeKwh != null, temp = s.temp)
    }

    /**
     * The whole drive with the part under way last: what the trip list already has comes from there, so that
     * both show the same numbers. [parts] are those of [trips], [saved] the trips of the history. Also the
     * trips that the list would merge with this drive belong to it, when P.Lumen did not see the stop itself.
     */
    fun whole(parts: List<Trip>, saved: List<Trip>, pauseMin: Int, charges: List<Charge>): List<Trip> {
        val now = parts.last()
        val from = now.startOdo ?: return parts
        val known = saved.filter { it.vehicleId == now.vehicleId && it.distanceKm > 0 && it.startOdo != null && it.endOdo != null && it.endOdo <= from + SocLog.ODO_TOLERANCE_KM }.sortedBy { it.startTs }
        val done = parts.dropLast(1).flatMap { p ->
            val a = p.startOdo; val b = p.endOdo
            if (a == null || b == null) return@flatMap listOf(p)
            val same = known.filter { it.startOdo!! >= a - SocLog.ODO_TOLERANCE_KM && it.endOdo!! <= b + SocLog.ODO_TOLERANCE_KM }
            // Only when the history has all of it.
            if (same.isNotEmpty() && kotlin.math.abs(same.sumOf { it.distanceKm } - p.distanceKm) <= SocLog.ODO_TOLERANCE_KM) same else listOf(p)
        }.distinct()
        val first = done.firstOrNull() ?: now
        // The list has its first part: then the drive begins where the list says, also one that an older version of P.Lumen saw begin.
        if (first in known) {
            val group = Stats.merge(saved.filter { it.vehicleId == now.vehicleId && it.distanceKm > 0 }, pauseMin, charges).first { first in it.trips }
            return group.trips.takeWhile { it != first && it !in done } + done + now
        }
        val leftAt = (before.firstOrNull() ?: this).left
        val earlier = known.filter { it.endOdo!! <= first.startOdo!! + SocLog.ODO_TOLERANCE_KM && it !in done }
        // Something in between that the history does not have yet: the stop is not known.
        if (leftAt == null || earlier.isEmpty() || first.startOdo!! - earlier.last().endOdo!! > SocLog.ODO_TOLERANCE_KM) return done + now
        // The time of a reading can be from long before.
        val start = first.copy(startTs = maxOf(leftAt, earlier.last().endTs), category = earlier.last().category)
        val group = Stats.merge(earlier + start, pauseMin, charges).first().trips
        return group.dropLast(1) + done + now
    }

    /**
     * Average speed (km/h) of the drive so far, whose parts are those of [whole]: only the time on the road
     * counts, like in the trip list. Null while the drive is short, as [left] is a guess too, or when P.Lumen
     * does not know when a part began.
     */
    fun kmh(parts: List<Trip>): Double? {
        val sec = parts.sumOf { t ->
            // The time of a part from here is that of a reading, which can be from long before.
            val own = if (t.id != 0L) null else (before + this).firstOrNull { it.at == t.startTs && it.odoKm == t.startOdo }
            if (own == null) t.durationSec else t.endTs - (own.left ?: return null)
        }
        val km = parts.sumOf { it.distanceKm }
        return if (km < SPEED_KM || sec < SPEED_SEC) null else km / (sec / 3600.0)
    }

    companion object {
        /** From here on an average speed says something. */
        private const val SPEED_KM = 5.0
        private const val SPEED_SEC = 300L
        /** kv key, followed by the vehicle. A "raw:" entry: not in backups. */
        const val KEY = "raw:live_trip:"
        /** Without a reading on the road for so long, the drive is over even if the car did not say so. */
        const val PAUSE_SEC = 1200L
        /** After a longer time without a reading, a whole trip can be missing between two of them ... */
        private const val GAP_SEC = 3600L
        /** ... if the car has gone further than this (km). */
        private const val MISSED_KM = 5.0
        /** A first reading after parking that comes later than this says nothing about when the car stopped. */
        private const val PARKED_SEC = 300L

        /**
         * What is known after the reading [new], with [prev] before it. [lastEndKm]: the highest mileage
         * at the end of a trip in the history. A start that is not certain stays unknown. After a stop of
         * up to [pauseMin] minutes, or longer at a fast charger, the drive goes on, as trips are merged in the list.
         */
        fun next(run: LiveTrip?, prev: VehicleStatus?, new: VehicleStatus, lastEndKm: Double?, pauseMin: Int = 0): LiveTrip? {
            val now = new.fetchedAt
            if (!new.inUse) return run?.let { (if (new.ignition == "Stop" || new.connected) it.parked(new) else it).charged(new) }
            if (run != null && run.running(now)) return run.copy(lastAt = now, last = End(new))
            if (run != null && pauseMin > 0) goOn(run, prev, new, pauseMin)?.let { return it }
            return begin(prev, new, lastEndKm)
        }

        /** Only the first reading after parking is the end; energy that already came from a charger is not. */
        private fun LiveTrip.parked(s: VehicleStatus): LiveTrip {
            if (ended) return this
            val road = last ?: return copy(ended = true, last = End(s))
            val end = End(s)
            val more = s.charging || (end.soc ?: 0.0) > (road.soc ?: 100.0) || (end.kwh ?: 0.0) > (road.kwh ?: Double.MAX_VALUE)
            return copy(
                ended = true,
                last = (if (more) road else end).copy(at = if (end.at - road.at <= PARKED_SEC) end.at else road.at, odoKm = end.odoKm ?: road.odoKm),
            )
        }

        private fun LiveTrip.charged(s: VehicleStatus): LiveTrip = when {
            s.charging && s.dcCharging -> copy(fast = true, fastEnd = null)
            fast && fastEnd == null && !s.charging -> copy(fastEnd = s.fetchedAt)
            else -> this
        }

        /** The drive after a short stop, or null when it is a new one. */
        private fun goOn(run: LiveTrip, prev: VehicleStatus?, new: VehicleStatus, pauseMin: Int): LiveTrip? {
            val end = run.last ?: return null
            val to = new.odometerKm ?: return null
            val km = to - (end.odoKm?.takeIf { run.odoKm != null } ?: return null)
            if (km < 0) return null
            // The first reading on the road can be late: a minute for each kilometre since the stop.
            val left = maxOf(new.fetchedAt - (km * 60).toLong(), end.at, prev?.takeIf { !it.inUse }?.fetchedAt ?: 0L)
            val pause = left - end.at
            if (pause > pauseMin * 60L && !(run.fast && FastStop.goesOn(pause, left - (run.fastEnd ?: left), pauseMin))) return null
            // Without a reading while parked the end of the part before is the last one known.
            val at = prev?.takeIf { !it.inUse && it.odometerKm != null }
                ?: VehicleStatus(fetchedAt = end.at, odometerKm = end.odoKm, energyNowKwh = end.kwh, soc = end.soc, kwhCorrected = end.corrected)
            return startAt(at, end.odoKm, to, new).copy(before = run.before + run.copy(ended = true, before = emptyList()))
        }

        private fun begin(prev: VehicleStatus?, new: VehicleStatus, lastEndKm: Double?): LiveTrip {
            val now = new.fetchedAt
            val unknown = LiveTrip(now, lastAt = now, last = End(new))
            val from = prev?.takeIf { !it.inUse }?.odometerKm ?: return unknown
            val to = new.odometerKm ?: return unknown
            if (to < from || now - prev.fetchedAt > GAP_SEC && to - from > MISSED_KM) return unknown
            // A trip in between that only the history knows: the drive begins where that one ended.
            if (lastEndKm != null && lastEndKm > from + 1) return LiveTrip(prev.fetchedAt, lastEndKm.takeIf { it <= to }, lastAt = now, last = End(new))
            return startAt(prev, from, to, new)
        }

        /** Begins at [prev], the last reading while parked, with the mileage [from]. */
        private fun startAt(prev: VehicleStatus, from: Double, to: Double, new: VehicleStatus): LiveTrip {
            val start = LiveTrip(prev.fetchedAt, from, prev.energyNowKwh, prev.soc, prev.kwhCorrected, new.fetchedAt, last = End(new), left = maxOf(prev.fetchedAt, new.fetchedAt - ((to - from) * 60).toLong()))
            val charged = prev.charging || (new.soc ?: 0.0) > (prev.soc ?: 100.0) || (new.energyNowKwh ?: 0.0) > (prev.energyNowKwh ?: Double.MAX_VALUE)
            // The energy of the last minutes at the charger is not in the reading before.
            return if (!charged) start
            else if (to - from <= 2) start.copy(kwh = new.energyNowKwh, soc = new.soc, corrected = new.kwhCorrected)
            else start.copy(kwh = null, soc = null)
        }
    }
}
