package app.plumen.domain

import app.plumen.db.Charge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceAskTest {
    private fun charge(start: Long = 1000, end: Long? = null, dc: Boolean? = true, price: Double? = 0.5, own: Boolean = false, lat: Double? = 10.0) =
        Charge(vehicleId = "v", startTs = start, endTs = end, dc = dc, pricePerKwh = price, priceManual = own, latitude = lat, longitude = 20.0)

    private fun due(c: Charge = charge(), charging: Boolean = true, driving: Boolean = false, home: Boolean? = false, last: PriceAsk? = null) = PriceAsk.due(c, charging, driving, home, last)

    @Test fun `only while energy flows at a fast charger away from home`() {
        assertTrue(due())
        assertTrue("home is not set", due(home = null))
        assertFalse("only plugged in", due(charging = false))
        assertFalse(due(driving = true))
        assertFalse(due(charge(dc = false)))
        assertFalse(due(charge(dc = null)))
        assertFalse(due(home = true))
        assertFalse(due(charge(own = true)))
    }

    @Test fun `once per charge, also when two parts of it are joined`() {
        val last = PriceAsk(1000, listOf(0.5), open = false)
        assertFalse(due(charge(1000), last = last))
        assertFalse("joined with an earlier part", due(charge(400), last = last))
        assertTrue("the next charge", due(charge(9000), last = last))
        assertFalse(last.about(charge(400, end = 900)))
    }

    @Test fun `the first time only the default price`() {
        assertEquals(listOf(0.59), PriceAsk.prices(emptyList(), 10.0, 20.0, 0.59))
        assertEquals("prices the app chose do not count", listOf(0.59), PriceAsk.prices(listOf(charge(price = 0.7)), 10.0, 20.0, 0.59))
    }

    @Test fun `the own price from here first, then another own one`() {
        val here = charge(1000, price = 0.39, own = true)
        val away = charge(2000, price = 0.61, own = true, lat = 11.0)
        assertEquals(listOf(0.39, 0.61), PriceAsk.prices(listOf(here, away), 10.001, 20.0, 0.59))
        assertEquals(listOf(0.61, 0.39), PriceAsk.prices(listOf(here, away), 12.0, 20.0, 0.59))
        assertEquals(listOf(0.61, 0.39), PriceAsk.prices(listOf(here, away), null, null, 0.59))
        assertEquals(listOf(0.39, 0.59), PriceAsk.prices(listOf(here), 10.0, 20.0, 0.59))
    }

    @Test fun `the same price stands there once`() {
        val both = listOf(charge(1000, price = 0.59, own = true), charge(2000, price = 0.59, own = true))
        assertEquals(listOf(0.59), PriceAsk.prices(both, 10.0, 20.0, 0.59))
        assertEquals("AC prices are not for here", listOf(0.59), PriceAsk.prices(listOf(charge(dc = false, price = 0.3, own = true)), 10.0, 20.0, 0.59))
    }

    @Test fun `the page asks until the next drive`() {
        val a = PriceAsk(1000, listOf(0.5))
        assertTrue(a.onPage)
        assertFalse(a.copy(left = true).onPage)
        assertFalse(a.copy(open = false).onPage)
    }

    @Test fun `only real prices`() {
        assertTrue(PriceAsk.valid(0.0))
        assertFalse(PriceAsk.valid(-0.1))
        assertFalse(PriceAsk.valid(Double.NaN))
    }
}
