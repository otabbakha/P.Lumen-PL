package app.plumen.route

import app.plumen.car.Charger
import app.plumen.car.Chargers
import app.plumen.data.Currency
import app.plumen.db.Charge
import kotlin.math.max

/** What a kWh costs at the charging networks, as far as the user's own charges tell. */
object NetworkPrices {
    /** So close (km) to a station the car has charged there. */
    const val NEAR_KM = 0.2
    /** Another network this much further away (km) may just as well have been the one. */
    private const val UNCLEAR_KM = 0.05
    /** The newest charges are enough, and quick. */
    private const val MOST = 40
    /** Less was a gift, no price for the whole network. */
    private const val LEAST = 0.10
    private const val YEAR_SEC = 366 * 86_400L

    /** Usual price without a contract in Germany, from ADAC's list of 15 December 2026 (0.69 to 0.79). */
    private const val FOREIGN_EUR = 0.79
    /** In other currencies so many times the user's own price. */
    private const val FOREIGN_TIMES = 1.35

    /** The fast charges of the last twelve months with a price entered by hand and a place, the newest first. */
    fun paid(charges: List<Charge>, now: Long): List<Charge> = charges
        .filter { it.kind == "charge" && it.dc == true && it.priceManual && (it.pricePerKwh ?: 0.0) >= LEAST && it.latitude != null && it.longitude != null && it.startTs > now - YEAR_SEC }
        .sortedByDescending { it.startTs }.take(MOST)

    /** The last price at each network of the [paid] charges: the one of the nearest of [stations], unless another is about as near. */
    fun of(paid: List<Charge>, stations: List<Charger>): List<NetworkPrice> {
        val found = mutableListOf<NetworkPrice>()
        for (c in paid) {
            val near = stations.filter { it.name.isNotEmpty() }.map { it to Chargers.distanceKm(c.latitude!!, c.longitude!!, it.lat, it.lon) }
                .filter { it.second <= NEAR_KM }.sortedBy { it.second }
            val (at, km) = near.firstOrNull() ?: continue
            if (near.any { (s, d) -> d <= km + UNCLEAR_KM && !Chargers.sameOperator(s.name, at.name) }) continue
            if (found.none { Chargers.sameOperator(it.name, at.name) }) found += NetworkPrice(at.name, at.operator, c.pricePerKwh!!)
        }
        return found
    }

    /** A careful guess for a network the user has no price for. */
    fun foreign(own: Double, currency: Currency): Double = if (currency == Currency.EUR) max(own, FOREIGN_EUR) else own * FOREIGN_TIMES
}
