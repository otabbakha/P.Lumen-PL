package app.plumen.weather

import app.plumen.core.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** What the weather icon shows. */
enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, THUNDER }

@Serializable
data class WeatherNow(
    val tempC: Double, val code: Int, val day: Boolean, val fetchedAt: Long,
    /** Forecast for today and tomorrow, start of the hour (epoch seconds) to °C; empty in values saved by older versions. */
    val hours: Map<Long, Double> = emptyMap(),
    /** The place this is for: the chosen town, not the car. */
    val lat: Double? = null, val lon: Double? = null,
) {
    val sky: Sky get() = WeatherClient.skyOf(code)

    /** Whether it still holds for another place, or for the same one later. */
    fun holdsAt(lat: Double, lon: Double, now: Long): Boolean = now - fetchedAt < KEEP_SEC && this.lat != null && this.lon != null &&
        app.plumen.domain.MyPlaces.distanceM(this.lat, this.lon, lat, lon) < KEEP_M

    companion object {
        const val KEEP_SEC = 900L
        const val KEEP_M = 10_000.0
        /** Without a new answer it is shown for so long. */
        const val OLD_SEC = 3600L
    }
}

@Serializable
data class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

/**
 * Current weather from Open-Meteo (free, no key, no account). Only coordinates rounded to two
 * decimals (about 1 km) leave the phone; nothing else is sent.
 */
class WeatherClient(private val http: OkHttpClient) {

    suspend fun current(lat: Double, lon: Double): WeatherNow = withContext(Dispatchers.IO) {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", round2(lat))
            .addQueryParameter("longitude", round2(lon))
            .addQueryParameter("current", "temperature_2m,weather_code,is_day")
            .addQueryParameter("hourly", "temperature_2m")
            .addQueryParameter("forecast_days", "2")
            .addQueryParameter("timeformat", "unixtime")
            .addQueryParameter("timezone", "auto")
            .build()
        parse(get(url.toString()), lat, lon, System.currentTimeMillis() / 1000)
    }

    internal fun parse(answer: JsonElement, lat: Double, lon: Double, now: Long): WeatherNow {
        val o = answer as? JsonObject ?: throw IOException("weather")
        val c = o["current"] as? JsonObject ?: throw IOException("weather")
        val hourly = o["hourly"] as? JsonObject
        val temps = (hourly?.get("temperature_2m") as? JsonArray).orEmpty()
        return WeatherNow(
            tempC = (c["temperature_2m"] as? JsonPrimitive)?.doubleOrNull ?: throw IOException("weather"),
            code = (c["weather_code"] as? JsonPrimitive)?.intOrNull ?: 0,
            day = (c["is_day"] as? JsonPrimitive)?.let { it.intOrNull?.equals(1) ?: it.booleanOrNull } ?: true,
            fetchedAt = now,
            hours = (hourly?.get("time") as? JsonArray).orEmpty().zip(temps).mapNotNull { (t, v) ->
                val at = (t as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                at to ((v as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null)
            }.toMap(),
            lat = lat, lon = lon,
        )
    }

    /** Places matching [query], for choosing a fixed weather location. */
    suspend fun search(query: String, language: String): List<Place> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", query.trim())
            .addQueryParameter("count", "6")
            .addQueryParameter("language", language.ifBlank { "en" })
            .build()
        val o = get(url.toString()) as? JsonObject ?: return@withContext emptyList()
        (o["results"] as? JsonArray).orEmpty().mapNotNull { e ->
            val r = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (r[k] as? JsonPrimitive)?.contentOrNull
            val lat = (r["latitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val lon = (r["longitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            Place(s("name") ?: return@mapNotNull null, listOfNotNull(s("admin1"), s("country")).joinToString(", "), lat, lon)
        }
    }

    private fun get(url: String) = http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
        if (!r.isSuccessful) throw IOException("http ${r.code}")
        AppJson.parseToJsonElement(r.body?.string().orEmpty())
    }

    companion object {
        fun round2(v: Double): String = String.format(Locale.ROOT, "%.2f", v)

        /** WMO weather code to icon. */
        fun skyOf(code: Int): Sky = when (code) {
            0 -> Sky.CLEAR
            1, 2 -> Sky.PARTLY
            3 -> Sky.CLOUDY
            45, 48 -> Sky.FOG
            in 51..57 -> Sky.DRIZZLE
            in 61..67, in 80..82 -> Sky.RAIN
            in 71..77, 85, 86 -> Sky.SNOW
            in 95..99 -> Sky.THUNDER
            else -> Sky.CLOUDY
        }

        fun format(tempC: Double, fahrenheit: Boolean): String =
            if (fahrenheit) "${(tempC * 9 / 5 + 32).roundToInt()} °F" else "${tempC.roundToInt()} °C"
    }
}
