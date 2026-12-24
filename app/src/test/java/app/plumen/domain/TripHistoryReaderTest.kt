package app.plumen.domain

import app.plumen.api.ApiException
import app.plumen.core.AppJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TripHistoryReaderTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z").epochSecond
    private val day = 86400L

    /** A made-up trip history: one trip of 20 minutes every [every] seconds before now. */
    private inner class Service(
        count: Int, every: Long = 5 * 3600, val oldestFirst: Boolean = true, val links: Boolean = false, val total: Boolean = false,
        /** The answer to a next page. */
        val onNext: (() -> JsonElement)? = null, val ranges: Boolean = true,
        val size: Int = 60,
        /** The total counts the page only. */
        val totalOfPage: Boolean = false,
    ) {
        val starts = (1..count).map { now - it * every }.sorted()
        val asked = mutableListOf<String>()

        fun answer(span: String, next: String?): JsonElement {
            asked += next ?: span
            if (next != null && onNext != null) return onNext.invoke()
            val (from, to) = span.split("/").map { if (it.isEmpty()) Long.MAX_VALUE else Instant.parse(it).epochSecond }
            if (!ranges && to != Long.MAX_VALUE) throw ApiException("http 400", 400)
            // Only trips that lie in the span as a whole, so that nothing hides at the edges.
            val hits = starts.filter { it >= from && it + 1200 <= to }.let { if (oldestFirst) it else it.reversed() }
            val page = next?.substringAfter("page=")?.toInt() ?: 0
            val part = hits.drop(page * size).take(size)
            val more = links && hits.size > (page + 1) * size
            return AppJson.parseToJsonElement(
                """{"_embedded":{"trips":[${part.joinToString { trip(it) }}]}""" + (if (total) ""","total":${if (totalOfPage) part.size else hits.size}""" else "") +
                    (if (more) ""","_links":{"next":{"href":"https://example.org/trips?page=${page + 1}"}}""" else "") + "}",
            )
        }
        private fun trip(s: Long) = """{"startedAt":"${Instant.ofEpochSecond(s)}","stoppedAt":"${Instant.ofEpochSecond(s + 1200)}","distance":5.0,"startMileage":${(s - now) / 1000.0 + 90_000}}"""
    }

    private fun read(s: Service, days: Int = 40, max: Int = 40): Triple<Boolean, List<Long>, TripHistoryReader> = runBlocking {
        val r = TripHistoryReader(max, now) { span, next -> s.answer(span, next) }
        val got = mutableListOf<Long>()
        val complete = r.read(now - days * day) { got += TripImporter.times(it as kotlinx.serialization.json.JsonObject)!!.first }
        Triple(complete, got, r)
    }

    @Test fun oneShortPageIsAll() {
        val s = Service(20)
        val (complete, got, r) = read(s)
        assertTrue(complete); assertEquals(s.starts, got); assertEquals(1, r.requests)
        assertEquals("20 entries, oldest first, total not named, next page no", r.firstPage)
    }

    @Test fun linksAreFollowed() {
        val s = Service(150, links = true)
        val (complete, got, r) = read(s)
        assertTrue(complete); assertEquals(s.starts, got); assertEquals(3, r.requests); assertEquals(0, r.divided)
    }

    /** Oldest first and no way to the second page: the newest trips used to be missing. */
    @Test fun fullPageWithoutLinkIsDivided() {
        for (total in listOf(false, true)) for (oldest in listOf(true, false)) {
            val s = Service(170, oldestFirst = oldest, total = total)
            val (complete, got, r) = read(s)
            assertTrue(complete); assertEquals(s.starts, got.sorted()); assertTrue(r.divided > 0); assertTrue("${r.requests}", r.requests <= 9)
        }
    }

    /** What the total counts is not known, so a full page is looked into even when it says so. */
    @Test fun exactlyOneFullPageCostsAFewMoreRequests() {
        val s = Service(60, total = true)
        val (complete, got, r) = read(s)
        assertTrue(complete); assertEquals(s.starts, got.sorted()); assertTrue("${r.requests}", r.requests in 2..7)
    }

    @Test fun shortPageWithAHigherTotalIsDivided() {
        val s = Service(100, total = true, size = 50)
        val (complete, got, r) = read(s)
        assertTrue(complete); assertEquals(s.starts, got.sorted()); assertTrue(r.divided > 0)
    }

    @Test fun totalOfTheFullPageOnlyIsNoEnd() {
        val s = Service(100, total = true, totalOfPage = true)
        val (complete, got, r) = read(s)
        assertTrue(complete); assertEquals(s.starts, got.sorted()); assertTrue(r.divided > 0)
    }

    @Test fun failingSecondPageIsDivided() {
        val s = Service(100, links = true, onNext = { throw ApiException("http 500", 500) })
        val (complete, got, _) = read(s)
        assertTrue(complete); assertEquals(s.starts, got.sorted())
    }

    @Test fun linkInACircleEnds() {
        val s = Service(100, links = true, onNext = { AppJson.parseToJsonElement("""{"_embedded":{"trips":[]},"_links":{"next":{"href":"https://example.org/trips?page=1"}}}""") })
        val (complete, got, _) = read(s)
        assertTrue(complete); assertEquals(s.starts, got.sorted())
    }

    /** If spans with an end are refused, at least the newest trips come, and it is not taken for complete. */
    @Test fun withoutSpansTheNewestStillCome() {
        val s = Service(100, ranges = false)
        val (complete, got, _) = read(s)
        assertFalse(complete); assertTrue(got.containsAll(s.starts.takeLast(60)))
    }

    @Test fun stopsAtTheLimitAndSaysSo() {
        val (complete, _, r) = read(Service(1500, every = 1800), max = 5)
        assertFalse(complete); assertEquals(5, r.requests)
    }

    @Test fun signedOutOrSlowedDownIsAnErrorAsBefore() {
        for (code in listOf(401, 403, 429)) {
            val s = Service(100, links = true, onNext = { throw ApiException("http $code", code) })
            assertThrows(ApiException::class.java) { read(s) }
        }
        val first = TripHistoryReader(40, now) { _, _ -> throw ApiException("http 500", 500) }
        assertThrows(ApiException::class.java) { runBlocking { first.read(now - day) {} } }
    }

    // ---------------- where to start ----------------

    private fun trip(daysAgo: Int, from: Double, to: Double) =
        app.plumen.db.Trip(vehicleId = "v", startTs = now - daysAgo * day, endTs = now - daysAgo * day + 1200, distanceKm = to - from, startOdo = from, endOdo = to)

    @Test fun catchUpGoesBackToMissingKilometres() {
        val full = now - 40 * day
        assertEquals(full, TripImporter.catchUpSince(now, 40, emptyList()))
        assertEquals(full, TripImporter.catchUpSince(now, 40, listOf(trip(90, 0.0, 10.0), trip(80, 10.4, 20.0), trip(1, 20.0, 30.0))))
        assertEquals(full, TripImporter.catchUpSince(now, 40, listOf(trip(20, 0.0, 10.0), trip(10, 50.0, 60.0))))
        val hole = listOf(trip(90, 0.0, 10.0), trip(80, 10.0, 20.0), trip(70, 50.0, 60.0), trip(5, 90.0, 95.0))
        assertEquals(now - 80 * day + 1200 - 600, TripImporter.catchUpSince(now, 40, hole))
        // Further back than the history is asked for.
        assertEquals(full, TripImporter.catchUpSince(now, 40, listOf(trip(600, 0.0, 10.0), trip(5, 90.0, 95.0))))
    }
}
