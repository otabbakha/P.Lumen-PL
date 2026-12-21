package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.data.AppSettings
import app.plumen.data.PriceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/** One hour (or other slot) of the exchange price, in € per kWh, net. */
data class SpotSlot(val start: Long, val end: Long, val eurPerKwh: Double)

/**
 * Electricity price per kWh for the three modes: fixed price, time tariff (HT/NT) and dynamic
 * (hourly spot price + markup). Times are epoch seconds.
 */
object Pricing {

    /** Is [ts] inside the low-tariff window (which may wrap past midnight)? */
    fun isLow(s: AppSettings, ts: Long, zone: ZoneId = Stats.zone): Boolean {
        val t = Instant.ofEpochSecond(ts).atZone(zone)
        val m = t.hour * 60 + t.minute
        return if (s.lowFrom <= s.lowTo) m >= s.lowFrom && m < s.lowTo else m >= s.lowFrom || m < s.lowTo
    }

    /** Value-added tax on the spot price, by country. */
    fun vat(country: String): Double = when (country.lowercase()) { "at" -> 1.20; else -> 1.19 }

    /** Gross price of one spot slot including the markup. */
    fun dynamicPrice(s: AppSettings, spotNet: Double): Double = spotNet * vat(s.country) + s.dynamicMarkup

    /** Price at one moment; for the dynamic mode the spot slots are needed (else a typical value is used). */
    fun priceAt(s: AppSettings, ts: Long, spot: List<SpotSlot> = emptyList()): Double = when (s.priceMode) {
        PriceMode.FIXED -> s.electricityPrice
        PriceMode.TARIFF -> if (isLow(s, ts)) s.lowPrice else s.electricityPrice
        PriceMode.DYNAMIC -> spot.firstOrNull { ts >= it.start && ts < it.end }?.let { dynamicPrice(s, it.eurPerKwh) } ?: typical(s)
    }

    /**
     * Average price over a charging session from [start] to [end], assuming even power.
     * Sampled every 5 minutes, which is exact enough for hourly slots and tariff borders.
     */
    fun average(s: AppSettings, start: Long, end: Long, spot: List<SpotSlot> = emptyList()): Double {
        if (s.priceMode == PriceMode.FIXED || end <= start) return priceAt(s, start, spot)
        var sum = 0.0; var n = 0
        var t = start + 150
        while (t < end) { sum += priceAt(s, t, spot); n++; t += 300 }
        return if (n == 0) priceAt(s, start, spot) else sum / n
    }

    /** A sensible price when nothing better is known (e.g. trips before the first charge). */
    fun typical(s: AppSettings): Double = when (s.priceMode) {
        PriceMode.FIXED -> s.electricityPrice
        PriceMode.TARIFF -> {
            val lowMin = ((s.lowTo - s.lowFrom) % 1440 + 1440) % 1440
            (s.lowPrice * lowMin + s.electricityPrice * (1440 - lowMin)) / 1440
        }
        PriceMode.DYNAMIC -> dynamicPrice(s, 0.09)
    }
}

/**
 * Hourly exchange prices from aWATTar (Germany and Austria, free, no account). Only a time range
 * is sent; nothing about the user or the car leaves the phone.
 */
class SpotClient(private val http: OkHttpClient) {
    suspend fun prices(country: String, start: Long, end: Long): List<SpotSlot> = withContext(Dispatchers.IO) {
        val host = if (country.lowercase() == "at") "api.awattar.at" else "api.awattar.de"
        val from = start - start % 3600
        val url = "https://$host/v1/marketdata?start=${from * 1000}&end=${(end + 3600) * 1000}"
        val o = http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("http ${r.code}")
            AppJson.parseToJsonElement(r.body?.string().orEmpty())
        } as? JsonObject ?: throw IOException("spot")
        (o["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val d = e as? JsonObject ?: return@mapNotNull null
            val a = (d["start_timestamp"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val b = (d["end_timestamp"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val p = (d["marketprice"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            // marketprice is €/MWh net
            SpotSlot(a / 1000, b / 1000, p / 1000.0)
        }
    }
}
