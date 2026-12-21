package app.plumen.domain

import app.plumen.data.AppSettings
import app.plumen.data.PriceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PricingTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun ts(h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 20, h, m).atZone(zone).toEpochSecond()
    private val tariff = AppSettings(priceMode = PriceMode.TARIFF, electricityPrice = 0.40, lowPrice = 0.20, lowFrom = 22 * 60, lowTo = 6 * 60)

    @Test fun lowWindowWrapsMidnight() {
        assertTrue(Pricing.isLow(tariff, ts(23), zone))
        assertTrue(Pricing.isLow(tariff, ts(5, 59), zone))
        assertFalse(Pricing.isLow(tariff, ts(6), zone))
        assertFalse(Pricing.isLow(tariff, ts(12), zone))
    }

    @Test fun fixedIsConstant() {
        val s = AppSettings(electricityPrice = 0.31)
        assertEquals(0.31, Pricing.average(s, ts(1), ts(9)), 1e-9)
    }

    @Test fun typicalTariffIsWeighted() {
        // 8 h at 0.20, 16 h at 0.40
        assertEquals((8 * 0.20 + 16 * 0.40) / 24, Pricing.typical(tariff), 1e-9)
    }

    @Test fun dynamicUsesSpotAndMarkup() {
        val s = AppSettings(priceMode = PriceMode.DYNAMIC, dynamicMarkup = 0.20, country = "de")
        val spot = listOf(SpotSlot(ts(1), ts(2), 0.10), SpotSlot(ts(2), ts(3), 0.0))
        val avg = (0.10 * 1.19 + 0.20 + 0.20) / 2
        assertEquals(avg, Pricing.average(s, ts(1), ts(3), spot), 1e-6)
    }
}
