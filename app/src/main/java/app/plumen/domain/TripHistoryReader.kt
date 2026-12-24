package app.plumen.domain

import app.plumen.api.ApiException
import app.plumen.core.arr
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Reads the trip history of a time span to the end. The service delivers it in pages; when the list
 * breaks off (no link to the next page although it is full or names a higher total, or that page fails),
 * the rest is asked for in two halves, each again in halves if need be. The newer half comes first.
 *
 * [fetch] gets the span as the service writes it ("from/to", without "to" up to now) or the link of
 * the next page. Trips can come more than once: at the edge of two halves, or because one was asked twice.
 */
class TripHistoryReader(private val maxRequests: Int, private val now: Long, private val fetch: suspend (span: String, next: String?) -> JsonElement) {
    /** Requests made. */
    var requests = 0; private set
    /** Spans that broke off and were divided. */
    var divided = 0; private set
    /** The first answer in a few words, for the problem report; no times or places. */
    var firstPage: String? = null; private set

    private class Part(val starts: MutableList<Long> = mutableListOf(), var whole: Boolean = true)

    /** Hands every entry since [from] to [onTrip], each once. False when something may still be missing. */
    suspend fun read(from: Long, onTrip: suspend (JsonElement) -> Unit): Boolean {
        val seen = HashSet<JsonElement>()
        return read(from, null, emptyList()) { if (seen.add(it)) onTrip(it) }
    }

    /** [expected]: starts of trips already found in a wider span. */
    private suspend fun read(from: Long, to: Long?, expected: List<Long>, onTrip: suspend (JsonElement) -> Unit): Boolean {
        val part = pages(from, to, first = expected.isEmpty() && to == null && requests == 0, onTrip)
        val end = to ?: now
        // An answer without trips that were there a moment ago is not to be believed.
        if (part.starts.isEmpty() && expected.any { it in from + EDGE_SEC until end - EDGE_SEC }) return false
        if (part.whole) return true
        if (end - from <= SHORTEST_SEC || requests >= maxRequests) return false
        divided++
        val middle = from + (end - from) / 2
        val known = expected + part.starts
        // A trip may begin before the middle and end after it: the newer half starts a little earlier.
        val newer = read(middle - EDGE_SEC, to, known, onTrip)
        val older = read(from, middle, known, onTrip)
        return newer && older
    }

    private suspend fun pages(from: Long, to: Long?, first: Boolean, onTrip: suspend (JsonElement) -> Unit): Part {
        val part = Part()
        val links = HashSet<String>()
        var next: String? = null
        var read = 0
        while (true) {
            if (requests >= maxRequests) { part.whole = false; return part }
            requests++
            val answer = try { fetch(iso(from) + "/" + (to?.let(::iso) ?: ""), next) } catch (e: ApiException) {
                // Signed out, or asked to slow down: nothing for more requests. The very first one failing is an error as ever.
                if (e.code in listOf(0, 401, 403, 429) || first && next == null) throw e
                // "Not found" for a span is how the service may say that it holds no trip.
                part.whole = e.code == 404 && next == null
                return part
            }
            val list = answer.obj("_embedded").arr("trips").orEmpty()
            list.forEach { t -> (t as? JsonObject)?.let { TripImporter.times(it) }?.let { part.starts += it.first }; onTrip(t) }
            read += list.size
            val total = answer.num("total")?.toInt()
            val link = answer.obj("_links").obj("next").str("href")?.takeIf { "/trips" in it }
            if (firstPage == null) firstPage = describe(list.size, part.starts, total, link != null)
            if (link != null && links.add(link)) { next = link; continue }
            // No further page: a full one may not be all, whatever its total says (that may only count this page), and neither
            // is a short one whose total is higher. A link that leads back to a page already read is no end either.
            part.whole = link == null && list.size < FULL_PAGE && (total == null || read >= total)
            return part
        }
    }

    private fun describe(size: Int, starts: List<Long>, total: Int?, next: Boolean): String {
        val order = when {
            starts.size < 2 -> "order unknown"
            starts.zipWithNext().all { (a, b) -> a <= b } -> "oldest first"
            starts.zipWithNext().all { (a, b) -> a >= b } -> "newest first"
            else -> "mixed order"
        }
        return "$size entries, $order, total ${total ?: "not named"}, next page ${if (next) "yes" else "no"}"
    }

    private fun iso(at: Long) = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(at))

    companion object {
        /** So many entries the service puts on one page when nothing else is asked for. */
        const val FULL_PAGE = 60
        const val SHORTEST_SEC = 86400L
        const val EDGE_SEC = 6 * 3600L
    }
}
