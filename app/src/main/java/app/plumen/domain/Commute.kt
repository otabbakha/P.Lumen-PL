package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import java.time.LocalDate

/**
 * Direct trips between Home and Work that get the category Tax by themselves, when the user wants that.
 * What was chosen by hand always stays, and nothing is guessed: a trip without a sure start and destination
 * stays as it is.
 */
object Commute {
    /** kv keys, each with the car: trips (by their start) the user chose a category for, trips that got it from here, and since when which rule counts. */
    const val HAND = "cat_hand"
    const val AUTO = "cat_auto"
    const val FROM = "commute_from"
    /** Closer together than both circles are wide, they cannot be told apart. */
    private const val APART_M = 2 * MyPlaces.HOME_RADIUS_M

    enum class Ready { YES, MISSING, TOO_CLOSE }

    fun ready(places: List<MyPlace>): Ready {
        val home = places.firstOrNull { it.kind == PlaceKind.HOME } ?: return Ready.MISSING
        val work = places.firstOrNull { it.kind == PlaceKind.WORK } ?: return Ready.MISSING
        return if (MyPlaces.distanceM(home.lat, home.lon, work.lat, work.lon) < APART_M) Ready.TOO_CLOSE else Ready.YES
    }

    /** Names the rule; with another one, or other addresses, it counts from then on. */
    fun rule(places: List<MyPlace>, firstOnly: Boolean): String =
        "$firstOnly:" + places.filter { it.kind != PlaceKind.CUSTOM }.sortedBy { it.kind }.map { it.lat to it.lon }.hashCode()

    /** What is known about the trips: [shown] with the places where they really ended ([TripEnds]), [unsure]: the newest one while its end is not sure. */
    class Trips(shown: List<Trip>, places: List<MyPlace>, pauseMin: Int, charges: List<Charge>, private val hand: Set<Long>, private val auto: Set<Long>, unsure: Long?, now: Long) {
        private class Way(val trips: List<Trip>, val direct: Boolean, val known: Boolean, val over: Boolean) {
            val start get() = trips.first().startTs
            val end get() = trips.last().endTs
        }

        private val ways: List<Way> = run {
            val real = shown.associateBy { it.id }
            // As the list shows them together, whatever category each part has.
            Stats.merge(shown.map { it.copy(category = TripCategory.PRIVATE) }, pauseMin, charges).map { g ->
                val t = g.trips.map { real.getValue(it.id) }
                fun kind(lat: Double?, lon: Double?) = if (lat == null || lon == null) null else MyPlaces.near(places, lat, lon)?.kind ?: PlaceKind.CUSTOM
                val from = kind(t.first().startLat, t.first().startLon)
                val to = kind(t.last().endLat, t.last().endLon).takeIf { t.last().id != unsure }
                Way(t, setOf(from, to) == setOf(PlaceKind.HOME, PlaceKind.WORK), from != null && to != null, now - t.last().endTs > pauseMin * 60L + SETTLED_SEC)
            }.sortedBy { it.start }
        }

        private fun open(w: Way) = w.direct && w.over && w.trips.all { it.category == TripCategory.PRIVATE && it.startTs !in hand }

        private fun pick(firstOnly: Boolean): List<Way> {
            if (!firstOnly) return ways.filter(::open)
            return ways.filter { it.direct }.groupBy { day(it) }.values.mapNotNull { d ->
                // One of them has it already, maybe by hand: no second one.
                d.first().takeIf { w -> open(w) && d.none { x -> x.trips.any { it.category == TripCategory.TAX } } }
            }
        }

        private fun day(w: Way): LocalDate = Stats.date(w.start)

        /** The trips to mark that ended after [since]. */
        fun new(firstOnly: Boolean, since: Long): List<Trip> = pick(firstOnly).filter { it.end >= since }.flatMap { it.trips }

        /** The older ones, as the list shows them: one entry for what was driven in one go. */
        fun past(firstOnly: Boolean): List<List<Trip>> = pick(firstOnly).map { it.trips }

        /** Marked from here, but a later part of the history shows that it was no direct way. */
        fun wrong(since: Long): List<Trip> = ways.filter { it.end >= since && it.over && it.known && !it.direct }.flatMap { it.trips }
            .filter { it.category == TripCategory.TAX && it.startTs in auto && it.startTs !in hand }
    }

    /** The history may still bring a further part of a trip. */
    private const val SETTLED_SEC = 5 * 60L

    fun decode(s: String?): Set<Long> = s.orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()
    fun encode(s: Set<Long>): String = s.sorted().joinToString(",")
}
