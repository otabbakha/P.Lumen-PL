package app.plumen.api

import app.plumen.core.arr
import app.plumen.core.obj
import app.plumen.core.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class VehicleInfo(
    val id: String,
    val vin: String,
    val label: String,
    val pictures: List<String>,
)

/** [renewed]: the sign-in of the account was refused first and renewed for it. */
class RemoteAnswer(val result: HttpResult, val renewed: Boolean)

/** Read-only Connected Car v4 API plus the endpoints the remote-control setup needs. */
class StellantisApi(private val auth: StellantisAuth, private val get: suspend (String, Map<String, String>) -> HttpResult = { url, h -> Http.get(url, h) }) {
    private val base = "https://api.groupe-psa.com/connectedcar/v4/user"
    private val cvs = "https://api.groupe-psa.com/applications/cvs/v4"
    private val remoteToken = "https://api.groupe-psa.com/connectedcar/v4/virtualkey/remoteaccess/token"

    private fun withQuery(url: String, extra: Map<String, String> = emptyMap()): String {
        val q = linkedMapOf("client_id" to auth.login.clientId, "locale" to auth.login.locale) + extra
        return url + (if ("?" in url) "&" else "?") + q.entries.joinToString("&") { "${it.key}=${Http.enc(it.value)}" }
    }

    private suspend fun headers(force: Boolean = false) = mapOf(
        "Authorization" to "Bearer " + auth.accessToken(force),
        "x-introspect-realm" to auth.brand.realm,
        "Accept" to "application/hal+json",
        "User-Agent" to "okhttp/4.8.0",
    )

    /** GET with one retry after a forced token refresh on 401. */
    suspend fun getJson(pathOrUrl: String, query: Map<String, String> = emptyMap(), accept: String? = null): JsonElement {
        val url = if (pathOrUrl.startsWith("http")) pathOrUrl else base + pathOrUrl
        val full = if (pathOrUrl.startsWith("http") && "client_id=" in pathOrUrl) pathOrUrl else withQuery(url, query)
        fun h(m: Map<String, String>) = if (accept != null) m + ("Accept" to accept) else m
        var r = get(full, h(headers()))
        if (r.code == 401) r = get(full, h(headers(force = true)))
        if (!r.ok) throw ApiException("http ${r.code}", r.code, r.errorNumber)
        return r.json ?: JsonObject(emptyMap())
    }

    /** [onRaw] gets the answer as it came. */
    suspend fun vehicles(onRaw: suspend (JsonElement) -> Unit = {}): List<VehicleInfo> {
        val j = getJson("/vehicles")
        onRaw(j)
        val list = j.obj("_embedded").arr("vehicles") ?: JsonArray(emptyList())
        return list.mapNotNull { v ->
            val o = v as? JsonObject ?: return@mapNotNull null
            val pics = (o["pictures"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { u -> u.startsWith("https://") } }.orEmpty()
            val label = listOfNotNull(o.str("brand") ?: auth.brand.label, o.str("label") ?: o.str("model")).joinToString(" ").trim()
            VehicleInfo(o.str("id") ?: return@mapNotNull null, o.str("vin").orEmpty(), label, pics.take(12))
        }
    }

    suspend fun status(vehicleId: String) = getJson("/vehicles/$vehicleId/status")
    suspend fun maintenance(vehicleId: String) = getJson("/vehicles/$vehicleId/maintenance")
    /** The car's alerts; [paged]: with the page asked for, as in the examples of the API's documentation. */
    suspend fun alerts(vehicleId: String, paged: Boolean = false) =
        getJson("/vehicles/$vehicleId/alerts", if (paged) mapOf("indexRange" to "0-", "pageSize" to "60") else emptyMap())

    /** First page of the trip history in [span] ("from/to" or "from/"); follow `_links.next.href` for more. */
    suspend fun tripsPage(vehicleId: String, span: String, nextUrl: String?): JsonElement =
        if (nextUrl != null) getJson(nextUrl)
        else getJson("/vehicles/$vehicleId/trips", mapOf("timestamps" to span, "distance" to "0.1-"))

    /** Services the contract enables for this VIN (e.g. NAS01 preconditioning, NBM01 charge control). */
    suspend fun rights(vin: String) = getJson("$cvs/rights/vehicle/$vin", accept = "application/json")

    // ---- remote-control setup ----

    suspend fun customerId(): String? {
        val r = renewed { Http.get(withQuery("$cvs/mauv/car-associations"), it + ("x-transaction-id" to "1234")) }
        if (!r.ok) throw ApiException("customer ${r.code}", r.code, r.errorNumber)
        return ((r.json as? JsonArray)?.firstOrNull() as? JsonObject)?.str("customer")
    }

    suspend fun requestSmsCode() {
        val r = renewed { Http.postEmpty(withQuery("$cvs/mobile/smsCode"), it) }
        if (r.code !in listOf(200, 201, 202, 204)) throw ApiException("sms ${r.code}", r.code, r.errorNumber)
    }

    /** Once more with a new sign-in when the server no longer took the old one (401); nothing was done then. */
    private suspend fun renewed(request: suspend (Map<String, String>) -> HttpResult): HttpResult =
        request(headers()).let { if (it.code == 401) request(headers(force = true)) else it }

    /**
     * Remote-access (MQTT) token by one-time code or by refresh token. A 401 is about the sign-in of
     * the account, not about the code: try once more with a new one before calling it a refusal.
     */
    suspend fun remoteAccessToken(body: String): RemoteAnswer {
        val r = Http.postJson(withQuery(remoteToken), headers(), body)
        if (r.code != 401) return RemoteAnswer(r, false)
        val renewed = try { headers(force = true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return RemoteAnswer(r, false) }
        return RemoteAnswer(Http.postJson(withQuery(remoteToken), renewed, body), true)
    }
}
