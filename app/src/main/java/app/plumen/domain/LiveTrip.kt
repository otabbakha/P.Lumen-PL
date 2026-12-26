package app.plumen.domain

import app.plumen.db.Trip
import kotlinx.serialization.Serializable

/**
 * Where the drive under way began: the last reading before it, or for a car that was charging then the
 * first one after. The trip history often only has a drive after it ended, so the car display works out
 * the running one from the mileage and the energy in the battery. Nothing here is saved as a trip.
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
) {
    fun running(now: Long) = !ended && now - lastAt < PAUSE_SEC

    /**
     * The drive so far as a trip, for calculating only; null when its start or the mileage is unknown.
     * [sizeKwh] for cars whose trips are worked out from the battery level, see [LevelUse].
     */
    fun trip(s: VehicleStatus, vehicleId: String, sizeKwh: Double?): Trip? {
        val km = odoKm?.let { a -> s.odometerKm?.let { it - a } }?.takeIf { it >= 0 } ?: return null
        val used = when {
            s.powertrain != Powertrain.ELECTRIC -> null
            sizeKwh != null -> soc?.let { a -> s.soc?.let { a - it } }?.takeIf { it >= SocLog.MIN_DROP }?.let { it / 100 * sizeKwh }
            corrected != s.kwhCorrected -> null
            else -> kwh?.let { a -> s.energyNowKwh?.let { a - it } }?.takeIf { it > 0 }
        }
        return Trip(vehicleId = vehicleId, startTs = at, endTs = s.fetchedAt, distanceKm = km, kwh = used, kwhEstimated = used != null && sizeKwh != null, temp = s.outsideTemp)
    }

    companion object {
        /** kv key, followed by the vehicle. A "raw:" entry: not in backups. */
        const val KEY = "raw:live_trip:"
        /** Without a reading on the road for so long, the drive is over even if the car did not say so. */
        const val PAUSE_SEC = 1200L
        /** After a longer time without a reading, a whole trip can be missing between two of them ... */
        private const val GAP_SEC = 3600L
        /** ... if the car has gone further than this (km). */
        private const val MISSED_KM = 5.0

        /**
         * What is known after the reading [new], with [prev] before it. [lastEndKm]: the highest mileage
         * at the end of a trip in the history. A start that is not certain stays unknown.
         */
        fun next(run: LiveTrip?, prev: VehicleStatus?, new: VehicleStatus, lastEndKm: Double?): LiveTrip? {
            val now = new.fetchedAt
            if (!new.inUse) return run?.let { if (new.ignition == "Stop" || new.plugged || new.charging) it.copy(ended = true) else it }
            if (run != null && run.running(now)) return run.copy(lastAt = now)
            val unknown = LiveTrip(now, lastAt = now)
            val from = prev?.takeIf { !it.inUse }?.odometerKm ?: return unknown
            val to = new.odometerKm ?: return unknown
            if (to < from || now - prev.fetchedAt > GAP_SEC && to - from > MISSED_KM) return unknown
            val start = LiveTrip(prev.fetchedAt, from, prev.energyNowKwh, prev.soc, prev.kwhCorrected, now)
            // A trip in between that only the history knows: the drive begins where that one ended.
            if (lastEndKm != null && lastEndKm > from + 1) return start.copy(odoKm = lastEndKm.takeIf { it <= to }, kwh = null, soc = null)
            val charged = prev.charging || (new.soc ?: 0.0) > (prev.soc ?: 100.0) || (new.energyNowKwh ?: 0.0) > (prev.energyNowKwh ?: Double.MAX_VALUE)
            // The energy of the last minutes at the charger is not in the reading before.
            return if (!charged) start
            else if (to - from <= 2) start.copy(kwh = new.energyNowKwh, soc = new.soc, corrected = new.kwhCorrected)
            else start.copy(kwh = null, soc = null)
        }
    }
}
