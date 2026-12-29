package app.plumen.ui

import android.content.Context
import app.plumen.data.AppSettings
import app.plumen.data.Currency
import app.plumen.data.DistanceUnit
import app.plumen.data.PriceMode
import app.plumen.data.Settings
import app.plumen.data.Units
import app.plumen.data.unitsFor
import app.plumen.data.withCurrency
import app.plumen.domain.Stats
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class UnitsTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private lateinit var before: Locale

    @Before fun start() { before = Locale.getDefault(); Locale.setDefault(Locale.UK); prefs.edit().clear().commit(); Units.set(DistanceUnit.KM, Currency.EUR) }
    @After fun end() { Locale.setDefault(before); Units.set(DistanceUnit.KM, Currency.EUR) }

    private fun uk() = Units.set(DistanceUnit.MILES, Currency.GBP)

    @Test fun chargingPowerHasADecimalOnlyWhenSmall() {
        fun kw(v: Double) = Fmt.aboutKw(v).replace('\u00a0', ' ')
        assertEquals("≈ 2.8 kW", kw(2.84)); assertEquals("≈ 19.9 kW", kw(19.94)); assertEquals("≈ 20 kW", kw(19.96)); assertEquals("≈ 85 kW", kw(85.2))
        Locale.setDefault(Locale.GERMANY); assertEquals("≈ 2,8 kW", kw(2.84))
        Locale.setDefault(Locale.FRANCE); assertEquals("≈ 2,8 kW", kw(2.84))
    }

    @Test fun kilometresAndEurosStayAsTheyWere() {
        assertEquals("19,870 km", Fmt.km(19870.0))
        assertEquals("60 km/h", Fmt.speed(60.0))
        assertEquals("16.8 kWh/100", Fmt.useUnit(16.8))
        assertEquals("23.90 €", Fmt.money(23.9))
        assertEquals("23.90" to "€", Fmt.moneyParts(23.9))
        assertEquals("0.25 €/kWh", Fmt.price(0.25))
        assertEquals("24.5 ct/kWh", Fmt.cents(0.245))
        assertEquals("€/L", Fmt.priceUnit("L"))
        assertEquals("L/100", Fmt.fuelUse)
    }

    @Test fun milesAndPounds() {
        uk()
        assertEquals("62 mi", Fmt.km(100.0))
        assertEquals("23.4 mi", Fmt.km(37.7, 1))
        assertEquals("37 mph", Fmt.speed(60.0))
        assertEquals("3.7 mi/kWh", Fmt.useUnit(16.8))
        assertEquals("£51.65", Fmt.money(51.65))
        assertEquals("−£1.20", Fmt.money(-1.2))
        assertEquals("£51.65" to null, Fmt.moneyParts(51.65))
        assertEquals("£0.25/kWh", Fmt.price(0.25))
        assertEquals("24.5 p/kWh", Fmt.cents(0.245))
        assertEquals("L/100 km", Fmt.fuelUse)
    }

    @Test fun nothingKnownStaysADash() {
        uk()
        listOf(Fmt.km(null), Fmt.speed(null), Fmt.use(null), Fmt.use(0.0), Fmt.money(null), Fmt.price(null), Fmt.cents(null)).forEach { assertEquals("–", it) }
        assertEquals("–" to null, Fmt.moneyParts(null))
    }

    @Test fun aDifferenceTurnsWithMiles() {
        assertEquals(25.0, Units.usePct(25.0), 1e-9)
        uk()
        // 20 instead of 16 kWh/100 km: 3.1 instead of 3.9 mi/kWh.
        assertEquals(-20.0, Units.usePct(25.0), 1e-9)
        assertEquals((Units.use(20.0)!! / Units.use(16.0)!! - 1) * 100, Units.usePct(25.0), 1e-9)
        assertTrue(Units.usePct(-10.0) > 0)
        assertEquals(0.0, Units.usePct(0.0), 1e-9)
    }

    @Test fun theLowestConsumptionIsBestInBothUnits() {
        val bands = listOf(use(22.8), use(15.4), null, use(12.0, trips = 1, km = 6.0), use(17.0))
        assertEquals(1, Stats.bestBand(bands))
        assertEquals(22.8, Stats.fullBar(bands), 1e-9)
        uk()
        assertEquals(1, Stats.bestBand(bands))
        // With mi/kWh the best band fills the bar.
        assertEquals(Units.use(15.4)!!, Stats.fullBar(bands) { Units.use(it) ?: 0.0 }, 1e-9)
        assertNull(Stats.bestBand(listOf(use(16.0), null)))
    }

    @Test fun bandsWithoutTripsShareOneLine() {
        val u = use(18.0); val few = use(18.0, trips = 1, km = 6.0)
        assertEquals("winter", mapOf(2 to "> 10"), Stats.tempGaps(listOf(u, u, null, null, null)))
        assertEquals("summer", mapOf(0 to "< 10", 4 to "> 30"), Stats.tempGaps(listOf(null, null, u, u, null)))
        assertEquals("between", mapOf(1 to "0–20"), Stats.tempGaps(listOf(u, null, null, u, u)))
        assertEquals("only frost", mapOf(0 to "< 0"), Stats.tempGaps(listOf(null, u, u, u, u)))
        assertEquals("too few trips are no gap", emptyMap<Int, String>(), Stats.tempGaps(listOf(few, u, few, u, u)))
        assertEquals("nothing at all has its own sentence", emptyMap<Int, String>(), Stats.tempGaps(List(5) { null }))
    }

    private fun use(per100: Double, trips: Int = 40, km: Double = 900.0) = Stats.TempUse(per100, trips, km)

    @Test fun theCountryDecidesOnlyForBritain() {
        assertEquals(DistanceUnit.MILES to Currency.GBP, unitsFor("gb"))
        listOf("de", "fr", "cz", "ie", "").forEach { assertEquals(DistanceUnit.KM to Currency.EUR, unitsFor(it)) }
    }

    @Test fun theExchangePriceEndsWithPounds() {
        val s = AppSettings(priceMode = PriceMode.DYNAMIC, electricityPrice = 0.31)
        assertEquals(PriceMode.FIXED, s.withCurrency(Currency.GBP).priceMode)
        assertEquals(0.31, s.withCurrency(Currency.GBP).electricityPrice, 0.0)
        assertEquals(PriceMode.DYNAMIC, s.withCurrency(Currency.EUR).priceMode)
        assertEquals(PriceMode.TARIFF, s.copy(priceMode = PriceMode.TARIFF).withCurrency(Currency.GBP).priceMode)
    }

    @Test fun anExistingInstallationKeepsKilometres() {
        prefs.edit().putBoolean("setup_done", true).putString("country", "gb").commit()
        val s = Settings(ctx).value
        assertTrue(s.unitsChosen)
        assertEquals(DistanceUnit.KM to Currency.EUR, s.distanceUnit to s.currency)
    }

    @Test fun aNewOneFollowsTheCountryAndTheChoiceIsKept() {
        val s = Settings(ctx)
        assertFalse(s.value.unitsChosen)
        s.update { it.copy(distanceUnit = DistanceUnit.MILES, currency = Currency.GBP, unitsChosen = true) }
        assertTrue(Units.miles)
        Units.set(DistanceUnit.KM, Currency.EUR)
        val again = Settings(ctx).value
        assertEquals(DistanceUnit.MILES to Currency.GBP, again.distanceUnit to again.currency)
        // The display follows what is stored, as soon as the settings are read.
        assertEquals("62 mi", Fmt.km(100.0))
    }
}
