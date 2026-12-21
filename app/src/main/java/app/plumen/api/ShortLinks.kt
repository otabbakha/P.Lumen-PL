package app.plumen.api

import app.plumen.domain.SharedLocation
import app.plumen.domain.SharedPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.net.URLDecoder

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

    suspend fun resolve(link: String): Result = withContext(Dispatchers.IO) {
        var url = link.toHttpUrlOrNull() ?: return@withContext Result.Nothing
        if (!SharedLocation.isShortLink(url.toString())) return@withContext Result.Nothing
        var text: String? = null
        repeat(MAX_HOPS) {
            val req = Request.Builder().url(url).get().header("Accept", "text/html").build()
            val location = client.newCall(req).execute().use { r -> if (r.isRedirect) r.header("Location") else null }
                ?: return@withContext text?.let { Result.Text(it) } ?: Result.Nothing
            val next = url.resolve(location) ?: return@withContext Result.Nothing
            SharedLocation.parse(next.toString())?.let { return@withContext Result.Point(it) }
            text = placeName(next.toString()) ?: text
            if (!isGoogle(next.host)) return@withContext text?.let { Result.Text(it) } ?: Result.Nothing
            url = next
        }
        text?.let { Result.Text(it) } ?: Result.Nothing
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
