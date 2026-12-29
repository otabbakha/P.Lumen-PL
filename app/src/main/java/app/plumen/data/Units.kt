package app.plumen.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What distances are shown in; [per] of them make one kilometre. Everything is saved in kilometres. */
enum class DistanceUnit(val short: String, val per: Double) {
    KM("km", 1.0), MILES("mi", 0.621371192);

    val speed get() = if (this == MILES) "mph" else "km/h"
    /** Consumption in small places. With miles it is the way per kWh: there, more is better. */
    val use get() = if (this == MILES) "mi/kWh" else "kWh/100"
    val useLong get() = if (this == MILES) "mi/kWh" else "kWh/100 km"
}

/** Only the symbol of prices; nothing is converted. [cent] is the hundredth part, for prices per kWh. */
enum class Currency(val symbol: String, val cent: String, val inFront: Boolean) {
    EUR("€", "ct", false), GBP("£", "p", true)
}

/** The units everything is shown in, taken over from the settings. Reading them in a composable follows a change. */
object Units {
    var distance by mutableStateOf(DistanceUnit.KM)
        private set
    var currency by mutableStateOf(Currency.EUR)
        private set

    fun follow(s: AppSettings) = set(s.distanceUnit, s.currency)

    internal fun set(d0: DistanceUnit, c: Currency) {
        val d = if (app.plumen.tmpPage.endsWith("mi")) DistanceUnit.MILES else d0
        if (distance != d) distance = d
        if (currency != c) currency = c
    }

    val miles get() = distance == DistanceUnit.MILES

    /** Kilometres (or km/h) as shown. */
    fun dist(km: Double): Double = km * distance.per

    /** kWh/100 km as shown; null when mi/kWh cannot be told. */
    fun use(per100: Double): Double? = if (!miles) per100 else if (per100 > 0) 100 * distance.per / per100 else null

    /** A difference in consumption in percent, as the difference of the shown value: 25 % more kWh/100 km are 20 % less mi/kWh. */
    fun usePct(pct: Double): Double = if (!miles || pct <= -100) pct else 100 / (1 + pct / 100) - 100
}

/** What people in the country of the account are used to. */
fun unitsFor(country: String): Pair<DistanceUnit, Currency> =
    if (country.lowercase() == "gb") DistanceUnit.MILES to Currency.GBP else DistanceUnit.KM to Currency.EUR

/** The exchange price comes in euros, for Germany and Austria only: with another currency it ends. */
fun AppSettings.withCurrency(c: Currency): AppSettings =
    copy(currency = c, priceMode = if (c != Currency.EUR && priceMode == PriceMode.DYNAMIC) PriceMode.FIXED else priceMode)
