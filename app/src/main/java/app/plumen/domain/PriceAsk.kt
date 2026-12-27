package app.plumen.domain

import app.plumen.db.Charge
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** The question what a kWh costs at a fast charger, once per charge; in a notification and on the vehicle page. */
@Serializable
data class PriceAsk(
    /** Start of the charge it is about. Not its id: two parts of one charge are joined, and one id is gone then. */
    val startTs: Long,
    /** Prices to tap, the likeliest first. */
    val prices: List<Double>,
    /** Not answered and not put away. */
    val open: Boolean = true,
    /** The car has driven on: the vehicle page no longer asks, the notification stays. */
    val left: Boolean = false,
) {
    val onPage: Boolean get() = open && !left

    fun about(c: Charge): Boolean = c.kind == "charge" && c.startTs <= startTs && startTs <= (c.endTs ?: Long.MAX_VALUE)

    companion object {
        const val NEAR_M = 300.0
        private const val MOST = 2

        /** Whether to ask now. The car only reports a fast charger while energy flows, so a cable alone is not enough. */
        fun due(c: Charge, charging: Boolean, driving: Boolean, atHome: Boolean?, last: PriceAsk?): Boolean =
            charging && !driving && c.dc == true && atHome != true && !c.priceManual && last?.about(c) != true

        /** The own price last used here, otherwise the last one anywhere; then another own one, otherwise the [default]. */
        fun prices(charges: List<Charge>, lat: Double?, lon: Double?, default: Double): List<Double> {
            val own = charges.filter { it.kind == "charge" && it.dc == true && it.priceManual && it.pricePerKwh != null }.sortedByDescending { it.startTs }
            val here = own.firstOrNull { c ->
                val la = c.latitude; val lo = c.longitude
                lat != null && lon != null && la != null && lo != null && MyPlaces.distanceM(lat, lon, la, lo) <= NEAR_M
            }
            return (listOfNotNull(here) + own).map { it.pricePerKwh!! }.plus(default).distinctBy { (it * 1000).roundToInt() }.take(MOST)
        }

        /** As in the sheet of a charge. */
        fun valid(price: Double) = price.isFinite() && price >= 0
    }
}
