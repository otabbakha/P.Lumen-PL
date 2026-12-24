package app.plumen.api

import app.plumen.core.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class HttpResult(val code: Int, val body: String) {
    val ok get() = code in 200..299
    val json: JsonElement? by lazy {
        val t = body.trimStart()
        if (t.startsWith("{") || t.startsWith("[")) runCatching { AppJson.parseToJsonElement(t) }.getOrNull() else null
    }
    val obj: JsonObject? get() = json as? JsonObject
    /** The number of the error in the answer. */
    val errorNumber: String? get() = (obj?.get("code") as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.matches(Regex("[0-9]{3,6}")) && it != code.toString() }
}

/** [reply]: the server's own number for the error, e.g. "40400"; its text is never kept, it could name the car. */
class ApiException(message: String, val code: Int = 0, val reply: String? = null) : Exception(message) {
    /** "HTTP 404 · 40400" */
    val short: String get() = "HTTP $code" + (reply?.let { " · $it" } ?: "")
}

/** Thin OkHttp wrapper; every call runs on the IO dispatcher. */
object Http {
    /** How the app names itself to map, address and route services. */
    val USER_AGENT = "P.Lumen/${app.plumen.BuildConfig.VERSION_NAME} (Android app)"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val FORM = "application/x-www-form-urlencoded".toMediaType()

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()) = call("GET", url, headers, null, null)

    suspend fun postJson(url: String, headers: Map<String, String>, body: String) = call("POST", url, headers, body, JSON)

    suspend fun postForm(url: String, headers: Map<String, String>, form: Map<String, String>) =
        call("POST", url, headers, form.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }, FORM)

    suspend fun postEmpty(url: String, headers: Map<String, String>) = call("POST", url, headers, "", JSON)

    private suspend fun call(method: String, url: String, headers: Map<String, String>, body: String?, type: okhttp3.MediaType?): HttpResult =
        withContext(Dispatchers.IO) {
            val b = Request.Builder().url(url)
            headers.forEach { (k, v) -> b.header(k, v) }
            if (body != null) b.method(method, body.toRequestBody(type)) else b.method(method, null)
            client.newCall(b.build()).execute().use { r -> HttpResult(r.code, r.body?.string().orEmpty()) }
        }

    fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
