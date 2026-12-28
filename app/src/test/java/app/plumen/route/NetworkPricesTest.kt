package app.plumen.route

import app.plumen.car.Charger
import app.plumen.data.Currency
import app.plumen.db.Charge
import org.junit.Assert.assertEquals
import org.junit.Test

/** Made-up networks and prices. */
class NetworkPricesTest {
    private val now = 1_800_000_000L
    private fun charge(daysAgo: Int, price: Double?, lat: Double = 10.0, dc: Boolean? = true, manual: Boolean = true, kind: String = "charge") =
        Charge(vehicleId = "v", startTs = now - daysAgo * 86_400L, pricePerKwh = price, latitude = lat, longitude = 20.0, kind = kind, dc = dc, priceManual = manual)
    // 0.001 degrees are 111 m.
    private fun station(name: String, lat: Double) = Charger(name, lat, 20.0, 0.0, 4, 150.0, true, false, name)
    private fun prices(charges: List<Charge>, vararg stations: Charger) = NetworkPrices.of(NetworkPrices.paid(charges, now), stations.toList()).map { it.name to it.price }

    @Test fun theLastOwnPriceOfEachNetwork() {
        val a = station("Net A \u00b7 Park", 10.0005); val b = station("Net B", 11.0)
        assertEquals(listOf("Net A \u00b7 Park" to 0.44, "Net B" to 0.61), prices(listOf(charge(90, 0.66), charge(3, 0.44), charge(9, 0.61, 11.0)), a, b))
        // Too far away, or nobody knows the station.
        assertEquals(emptyList<Any>(), prices(listOf(charge(3, 0.44, 10.003)), a))
    }

    @Test fun onlyFastChargesWithAPriceTypedInWithinAYear() {
        val a = station("Net A", 10.0)
        val not = listOf(charge(400, 0.44), charge(3, 0.44, dc = false), charge(3, 0.44, manual = false), charge(3, null), charge(3, 0.44, kind = "refuel"), charge(3, 0.0), charge(3, 0.09))
        assertEquals(emptyList<Any>(), prices(not, a))
        assertEquals(1, prices(not + charge(300, 0.52), a).size)
    }

    @Test fun twoNetworksSideBySideAreUnclear() {
        val c = listOf(charge(3, 0.44))
        assertEquals(emptyList<Any>(), prices(c, station("Net A", 10.0002), station("Net B", 10.0004)))
        assertEquals(listOf("Net A" to 0.44), prices(c, station("Net A", 10.0002), station("Net A \u00b7 2", 10.0003), station("Net B", 10.0012)))
    }

    @Test fun aCarefulGuessForOthers() {
        assertEquals(0.79, NetworkPrices.foreign(0.59, Currency.EUR), 0.0)
        assertEquals(0.85, NetworkPrices.foreign(0.85, Currency.EUR), 0.0)
        assertEquals(0.81, NetworkPrices.foreign(0.60, Currency.GBP), 1e-9)
    }
}
