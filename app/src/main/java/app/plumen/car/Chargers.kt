package app.plumen.car

import app.plumen.core.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A public charging station from OpenStreetMap. */
data class Charger(
    val name: String,
    val lat: Double,
    val lon: Double,
    val distanceKm: Double,
    val points: Int?,
    val maxKw: Double?,
    val ccs: Boolean,
    val type2: Boolean,
)

/** Charging stations near a place, from OpenStreetMap (Overpass API; free, no key). */
class Chargers(private val http: OkHttpClient) {

    suspend fun near(lat: Double, lon: Double, radiusKm: Int = 25, limit: Int = 6): List<Charger> = withContext(Dispatchers.IO) {
        val q = "[out:json][timeout:20];node(around:${radiusKm * 1000},$lat,$lon)[\"amenity\"=\"charging_station\"];out 200;"
        val req = Request.Builder().url("https://overpass-api.de/api/interpreter")
            .post(okhttp3.FormBody.Builder().add("data", q).build())
            .header("User-Agent", "P.Lumen (Android)")
            .build()
        val body = http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        if (body.isEmpty()) return@withContext emptyList()
        parse(body, lat, lon).sortedBy { it.distanceKm }.take(limit)
    }

    companion object {
        fun parse(json: String, lat: Double, lon: Double): List<Charger> {
            val els = (AppJson.parseToJsonElement(json) as? JsonObject)?.get("elements") as? JsonArray ?: return emptyList()
            return els.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val la = (o["lat"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val lo = (o["lon"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val t = (o["tags"] as? JsonObject)?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() } ?: emptyMap()
                val name = listOfNotNull(t["operator"] ?: t["network"] ?: t["brand"], t["name"]?.takeIf { n -> n != t["operator"] })
                    .joinToString(" · ").ifEmpty { "Charging station" }
                val kw = t.filterKeys { it.endsWith(":output") || it == "charging_station:output" }.values
                    .mapNotNull { Regex("""([\d.]+)\s*kW""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
                    .maxOrNull()
                val ccs = (t["socket:type2_combo"]?.toIntOrNull() ?: 0) > 0 || t["socket:type2_combo"] == "yes"
                val type2 = (t["socket:type2"]?.toIntOrNull() ?: 0) > 0 || t["socket:type2"] == "yes"
                Charger(name, la, lo, distanceKm(lat, lon, la, lo), t["capacity"]?.toIntOrNull(), kw, ccs, type2)
            }
        }

        fun distanceKm(a1: Double, o1: Double, a2: Double, o2: Double): Double {
            val r = 6371.0
            val dLat = Math.toRadians(a2 - a1); val dLon = Math.toRadians(o2 - o1)
            val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a1)) * cos(Math.toRadians(a2)) * sin(dLon / 2).pow(2)
            return 2 * r * asin(sqrt(h))
        }
    }
}
