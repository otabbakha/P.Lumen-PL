package app.plumen.domain

import app.plumen.car.Chargers
import kotlin.math.roundToInt

/** The level (%) at which a charge at a fast charger is enough, and why. At other chargers only the charge limit counts. */
internal data class ChargeTarget(val soc: Int, val why: Why) {
    enum class Why { NEXT_STOP, DESTINATION, LIMIT, SLOWER }

    /** A charging stop of the planned route: where, and the level (%) it goes on with. [enough]: that gets the car to the next stop, or after the [last] to the destination. */
    data class PlannedStop(val lat: Double, val lon: Double, val departSoc: Double, val last: Boolean, val enough: Boolean = true)

    companion object {
        /** A station lies a little away from where the car reports to be parked (km). */
        const val AT_STOP_KM = 1.5
        /** From here on nearly every car charges slower. */
        private const val SLOWER_SOC = 80
        /** The place has to be from this charge: on the road the car can keep an old one for more than an hour. */
        private const val ARRIVING_SEC = 900L

        /** The planned stop where the car charges since [since], or null: then nothing is guessed. */
        fun stop(s: VehicleStatus, since: Long, stops: List<PlannedStop>): PlannedStop? {
            val lat = s.latitude ?: return null; val lon = s.longitude ?: return null
            if ((s.positionAt ?: return null) < since - ARRIVING_SEC) return null
            return stops.map { it to Chargers.distanceKm(lat, lon, it.lat, it.lon) }.filter { it.second <= AT_STOP_KM }.minByOrNull { it.second }?.first
        }

        /** Only for a fast charger. [limit]: 0 = none. */
        fun of(limit: Int, stop: PlannedStop?): ChargeTarget = when {
            stop != null && stop.enough -> ChargeTarget(stop.departSoc.roundToInt(), if (stop.last) Why.DESTINATION else Why.NEXT_STOP)
            limit in 1..99 -> ChargeTarget(limit, Why.LIMIT)
            else -> ChargeTarget(SLOWER_SOC, Why.SLOWER)
        }

        /** The limit for a charge at a planned [stop]: the plan may need more, then the car is not stopped before. */
        fun limitAt(limit: Int, stop: PlannedStop?): Int =
            if (limit !in 1..99 || stop == null) limit else maxOf(limit, stop.departSoc.roundToInt())

        /** The level the user was told about in the charge [c], from what was [stored] then: its start and the level. The start may have been moved back since. */
        fun told(stored: String?, c: app.plumen.db.Charge): Int? {
            val at = stored?.split(' ') ?: return null
            return if ((at[0].toLongOrNull() ?: return null) !in c.startTs..(c.endTs ?: Long.MAX_VALUE)) null else at.getOrNull(1)?.toIntOrNull() ?: 100
        }

        /** Told once per charge, and again only for a higher target: [told] is the level of the last time in this charge. Above it from the start: nothing to tell. */
        fun open(target: ChargeTarget, startSoc: Double?, told: Int?): Boolean =
            (startSoc == null || startSoc < target.soc) && (told == null || target.soc > told)
    }
}
