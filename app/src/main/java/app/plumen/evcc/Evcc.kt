package app.plumen.evcc

import app.plumen.core.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

/** A finished charge as evcc recorded it. */
data class EvccSession(val start: Long, val end: Long, val kwh: Double, val price: Double?, val pricePerKwh: Double?, val vehicle: String = "")

/**
 * Reads evcc (https://evcc.io) in the home network: the current grid price (`/api/state`,
 * `tariffGrid` in €/kWh) and the finished charges (`/api/sessions`). Only reachable at home; the app
 * keeps the last values for the road. Short timeouts so nothing waits when away from home.
 */
class EvccClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS)
        .build()

    /** "192.168.1.20" → "http://192.168.1.20:7070" (evcc's default port). */
    fun normalise(input: String): String {
        var u = input.trim().trimEnd('/')
        if (u.isEmpty()) return u
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        val host = u.substringAfter("://")
        if (!host.substringBefore('/').contains(':')) u = u.substringBefore("://") + "://" + host.substringBefore('/') + ":7070" + host.substringAfter('/', "").let { if (it.isEmpty()) "" else "/$it" }
        return u
    }

    private fun get(base: String, path: String): JsonElement {
        val req = Request.Builder().url(normalise(base) + path).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            val e = AppJson.parseToJsonElement(r.body?.string().orEmpty())
            // older evcc versions wrap everything in {"result": …}
            return (e as? JsonObject)?.get("result") ?: e
        }
    }

    /** Current grid price in €/kWh (null when evcc has no tariff configured). */
    fun price(base: String): Double? = (get(base, "/api/state") as? JsonObject)?.get("tariffGrid")?.jsonPrimitive?.doubleOrNull

    /** The prices evcc knows for the coming hours (`/api/tariff/grid`); empty when it has none. */
    fun prices(base: String): List<app.plumen.domain.SpotSlot> {
        val rates = (get(base, "/api/tariff/grid") as? JsonObject)?.get("rates") as? JsonArray ?: return emptyList()
        return rates.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun t(k: String) = runCatching { OffsetDateTime.parse(o[k]!!.jsonPrimitive.content).toEpochSecond() }.getOrNull()
            // "value" since evcc 0.200, "price" before
            val price = (o["value"] ?: o["price"])?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            app.plumen.domain.SpotSlot(t("start") ?: return@mapNotNull null, t("end") ?: return@mapNotNull null, price)
        }
    }

    fun sessions(base: String): List<EvccSession> {
        val arr = get(base, "/api/sessions") as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun d(k: String) = o[k]?.jsonPrimitive?.doubleOrNull
            fun t(k: String) = runCatching { OffsetDateTime.parse(o[k]!!.jsonPrimitive.content).toEpochSecond() }.getOrNull()
            val start = t("created") ?: return@mapNotNull null
            val end = t("finished")?.takeIf { it > start } ?: return@mapNotNull null
            EvccSession(start, end, d("chargedEnergy") ?: return@mapNotNull null, d("price"), d("pricePerKWh"), runCatching { o["vehicle"]?.jsonPrimitive?.content }.getOrNull().orEmpty())
        }
    }
}
