package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.db.TripCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Invented places along one meridian, 0.01° are about 1.1 km. */
class CommuteTest {
    private val home = MyPlace("home", PlaceKind.HOME, lat = 50.0, lon = 10.0)
    private val work = MyPlace("work", PlaceKind.WORK, lat = 50.2, lon = 10.0)
    private val places = listOf(home, work)
    private val shop = 50.1
    private val day = Stats.date(1_700_000_000L).atStartOfDay(Stats.zone).toEpochSecond()
    private val now = day + 10 * 86400L
    /** [h]: the hour it starts; it takes 20 minutes. */
    private fun trip(id: Long, h: Double, from: Double?, to: Double?, c: TripCategory = TripCategory.PRIVATE) = Trip(
        id = id, vehicleId = "v", startTs = day + (h * 3600).toLong(), endTs = day + (h * 3600).toLong() + 1200, distanceKm = 20.0,
        startLat = from, startLon = from?.let { 10.0 }, endLat = to, endLon = to?.let { 10.0 }, category = c,
    )
    private fun of(vararg t: Trip, hand: Set<Long> = emptySet(), auto: Set<Long> = emptySet(), unsure: Long? = null, at: Long = now, pl: List<MyPlace> = places) =
        Commute.Trips(t.toList(), pl, 15, emptyList(), hand, auto, unsure, at)
    private fun Commute.Trips.ids(first: Boolean = false, since: Long = 0) = new(first, since).map { it.id }

    private val out = trip(1, 7.0, 50.0, 50.2); private val back = trip(2, 17.0, 50.2, 50.0)

    @Test fun `both ways, or the first of the day`() {
        assertEquals(listOf(1L, 2L), of(out, back).ids()); assertEquals(listOf(1L), of(out, back).ids(first = true))
        assertEquals(listOf(listOf(1L), listOf(2L)), of(out, back).past(false).map { w -> w.map { it.id } })
        // An earlier one that comes late: the day has its trip already.
        assertEquals(emptyList<Long>(), of(out, back.copy(category = TripCategory.TAX)).ids(first = true))
        // The first one was left out by hand: no other takes its place.
        assertEquals(emptyList<Long>(), of(out, back, hand = setOf(out.startTs)).ids(first = true))
    }

    @Test fun `a short stop on the way belongs to it, a long one does not`() {
        assertEquals(listOf(1L, 3L), of(trip(1, 7.0, 50.0, shop), trip(3, 7.5, shop, 50.2)).ids())
        assertEquals(emptyList<Long>(), of(trip(1, 7.0, 50.0, shop), trip(3, 8.5, shop, 50.2)).ids())
        assertEquals("a round trip", emptyList<Long>(), of(trip(1, 7.0, 50.0, 50.2), trip(3, 7.5, 50.2, 50.0)).ids())
    }

    @Test fun `nothing is guessed`() {
        assertEquals(emptyList<Long>(), of(trip(1, 7.0, null, 50.2)).ids()); assertEquals(emptyList<Long>(), of(trip(1, 7.0, 50.0, null)).ids())
        assertEquals("unsure end", emptyList<Long>(), of(out, unsure = 1).ids())
        assertEquals("may go on", emptyList<Long>(), of(out, at = out.endTs + 600).ids()); assertEquals(listOf(1L), of(out, at = out.endTs + 1300).ids())
    }

    @Test fun `what was chosen stays`() {
        assertEquals(emptyList<Long>(), of(out, hand = setOf(out.startTs)).ids()); assertEquals(emptyList<Long>(), of(out.copy(category = TripCategory.BUSINESS)).ids())
        // One part of it by hand: the trip stays in one piece.
        assertEquals(emptyList<Long>(), of(trip(1, 7.0, 50.0, shop), trip(3, 7.5, shop, 50.2), hand = setOf(trip(3, 7.5, shop, 50.2).startTs)).ids())
    }

    @Test fun `only trips since the switch`() {
        assertEquals(listOf(2L), of(out, back).ids(since = day + 12 * 3600))
        assertEquals("the first was before", emptyList<Long>(), of(out, back).ids(first = true, since = day + 12 * 3600))
    }

    @Test fun `taken back when the trip went on elsewhere`() {
        val a = out.copy(category = TripCategory.TAX); val on = trip(3, 7.5, 50.2, shop)
        assertEquals(listOf(1L), of(a, on, auto = setOf(a.startTs)).wrong(0).map { it.id })
        assertEquals(0, of(a, on).wrong(0).size); assertEquals(0, of(a, auto = setOf(a.startTs)).wrong(0).size)
        assertEquals("the place is missing now", 0, of(a.copy(endLat = null, endLon = null), auto = setOf(a.startTs)).wrong(0).size)
    }

    @Test fun `needs two places apart`() {
        assertEquals(Commute.Ready.YES, Commute.ready(places)); assertEquals(Commute.Ready.MISSING, Commute.ready(listOf(home)))
        assertEquals(Commute.Ready.TOO_CLOSE, Commute.ready(listOf(home, work.copy(lat = 50.003))))
        assertNotEquals(Commute.rule(places, false), Commute.rule(places, true)); assertNotEquals(Commute.rule(places, false), Commute.rule(listOf(home, work.copy(lat = 50.3)), false))
        assertEquals(setOf(3L, 5L), Commute.decode(Commute.encode(setOf(5L, 3L))))
    }
}
