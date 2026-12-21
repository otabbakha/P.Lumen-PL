package app.plumen.api

import app.plumen.domain.SharedLocation
import app.plumen.domain.SharedPoint
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLDecoder
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Opens a Google Maps short link (maps.app.goo.gl, goo.gl/maps) to learn where it points.
 * Only called after the user confirmed it, each time. No cookies, no redirects followed by
 * OkHttp itself, no page bodies read: only the redirect addresses, and only while they stay
 * on Google hosts.
 */
object ShortLinks {
    sealed interface Result {
        data class Point(val point: SharedPoint) : Result
        /** No position, but a place name in the link (e.g. /maps/place/Café+Rot). */
        data class Text(val text: String) : Result
        object Nothing : Result
    }

    private const val MAX_HOPS = 4

    private val client by lazy {
        Http.client.newBuilder()
            .followRedirects(false).followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .build()
    }

    suspend fun resolve(link: String): Result {
        if (!SharedLocation.isShortLink(link)) return Result.Nothing
        var url = link.toHttpUrlOrNull()?.let(::secure) ?: return Result.Nothing
        var text: String? = null
        repeat(MAX_HOPS) {
            // Cancel stops here, and also aborts a request that is still running.
            coroutineContext.ensureActive()
            val location = redirectOf(url) ?: return text?.let { Result.Text(it) } ?: Result.Nothing
            val next = url.resolve(location)?.let(::secure) ?: return Result.Nothing
            SharedLocation.parse(next.toString())?.let { return Result.Point(it) }
            text = placeName(next.toString()) ?: text
            if (!isGoogle(next.host)) return text?.let { Result.Text(it) } ?: Result.Nothing
            url = next
        }
        return text?.let { Result.Text(it) } ?: Result.Nothing
    }

    /** Always HTTPS, also for every redirect: nothing about the link goes over the network unencrypted. */
    internal fun secure(url: HttpUrl): HttpUrl = if (url.isHttps) url else url.newBuilder().scheme("https").port(443).build()

    /** One request; only the Location header of a redirect is read. Cancelling the coroutine cancels the call. */
    private suspend fun redirectOf(url: HttpUrl): String? = suspendCancellableCoroutine { cont ->
        val call = client.newCall(Request.Builder().url(url).get().header("Accept", "text/html").build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                val loc = response.use { if (it.isRedirect) it.header("Location") else null }
                if (cont.isActive) cont.resume(loc)
            }
        })
    }

    /** Name from …/maps/place/Name/… or ?q=Name (also inside an encoded continue= address). */
    internal fun placeName(url: String): String? {
        val s = runCatching { URLDecoder.decode(url, "UTF-8") }.getOrDefault(url)
        val raw = Regex("""/maps/place/([^/@?&]+)""").find(s)?.groupValues?.get(1)
            ?: Regex("""[?&]q=([^&#]+)""").find(s)?.groupValues?.get(1)
        return raw?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?.replace('+', ' ')?.trim()?.takeIf { it.length in 3..120 }
    }

    internal fun isGoogle(host: String): Boolean {
        val h = host.lowercase()
        return h == "goo.gl" || h.endsWith(".goo.gl") ||
            Regex("""(^|\.)google\.[a-z]{2,3}(\.[a-z]{2})?$""").containsMatchIn(h)
    }
}
