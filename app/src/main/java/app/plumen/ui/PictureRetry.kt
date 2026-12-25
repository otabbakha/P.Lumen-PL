package app.plumen.ui

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * The car makers' picture server refuses many requests at random ("404", four out of five when this was
 * written), and that answer is then kept for eight days under the same address: asking again brings the
 * same refusal. With a number added, as the server's own page does it ("Inc"), it is asked anew. The app
 * keeps the picture under the address without that number, so a stored picture is found as before.
 * Refused sharp pictures ([Sharp]) do not count towards "the server is down": the small ones must not wait for them.
 */
class PictureRetry(private val now: () -> Long = System::currentTimeMillis) : Interceptor {
    /** Between two tries. */
    @Volatile internal var pauseMs = 250L

    /** Addresses that brought a picture; a second request for the same one starts there. */
    private val good = ConcurrentHashMap<HttpUrl, HttpUrl>()
    /** Refusals in a row, over all pictures: after many, the server is down rather than moody. */
    private val refusedInRow = AtomicInteger()
    /** Since when it counts as down; not moved on by further refusals, or it would never end. */
    @Volatile private var downSince = 0L
    @Volatile private var lastRefused = 0L
    /** Addresses refused as they are: that answer stays for days, so they are only asked with a number. */
    private val spoiled: MutableSet<HttpUrl> = ConcurrentHashMap.newKeySet()
    private val asked = AtomicInteger()
    private val refused = AtomicInteger()

    /** For the problem report. */
    fun summary(): String? = asked.get().takeIf { it > 0 }?.let { "$it asked · ${refused.get()} refused" }

    /** Whether the server refused something in the last minute (no network or a slow answer is something else). */
    fun refusing(): Boolean = lastRefused > 0 && now() - lastRefused < 60_000

    internal fun reset() { good.clear(); spoiled.clear(); refusedInRow.set(0); downSince = 0; lastRefused = 0; asked.set(0); refused.set(0) }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (request.method != "GET" || !url.encodedPath.contains("V3DImage", ignoreCase = true)) return chain.proceed(request)
        val sharp = request.tag(Sharp::class.java) != null
        var tries = 0
        var timeouts = 0
        while (true) {
            tries++
            val from = good[url] ?: if (tries == 1 && url !in spoiled) url else url.newBuilder().setQueryParameter("Inc", Random.nextInt(1, 1_000_000_000).toString()).build()
            val answer = try { chain.proceed(request.newBuilder().url(from).build()) } catch (e: SocketTimeoutException) {
                if (++timeouts >= TIMEOUTS || tries >= allowed()) throw e
                null
            }
            asked.incrementAndGet()
            if (answer != null && answer.isSuccessful) {
                good[url] = from
                refusedInRow.set(0)
                return answer
            }
            good.remove(url, from)
            if (answer != null) {
                if (from == url) spoiled += url
                refused.incrementAndGet()
                if (!sharp) lastRefused = now()
                if (!sharp && refusedInRow.incrementAndGet() == DOWN_AFTER) downSince = now()
            }
            // Other answers than "not found" and trouble on the server's side would stay the same.
            if (answer != null && (tries >= allowed() || (answer.code != 404 && answer.code < 500))) return answer
            answer?.close()
            if (pauseMs > 0) Thread.sleep(pauseMs)
            if (chain.call().isCanceled()) throw IOException("Canceled")
        }
    }

    private fun allowed(): Int {
        if (refusedInRow.get() < DOWN_AFTER) return TRIES
        if (now() - downSince < DOWN_MS) return 1
        refusedInRow.set(0)
        return TRIES
    }

    internal companion object {
        /** With one good answer in five, one picture in a hundred is still missing after that. */
        const val TRIES = 20
        const val TIMEOUTS = 3
        const val DOWN_AFTER = 80
        const val DOWN_MS = 5 * 60_000L
    }
}
