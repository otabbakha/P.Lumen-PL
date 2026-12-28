package app.plumen.export

import app.plumen.domain.DayPlan.Point
import app.plumen.domain.MyPlace
import app.plumen.domain.MyPlaces
import app.plumen.domain.TripGroup

/** What the place name service answered. */
sealed interface PlaceAnswer {
    data class Name(val name: String) : PlaceAnswer
    /** It answered, but has no name for this point. */
    data object Nothing : PlaceAnswer
    /** It asks to stop ("too many requests", "forbidden"). */
    data object Refused : PlaceAnswer
    data object Unreachable : PlaceAnswer
}

/**
 * Street and town of start and end for the exported trips. Saved places have their own address, names
 * already known are used again, and only for the rest the service is asked: at most [MAX] in one export,
 * those of the newest trips first. Trips from a file bring their own addresses. Points within [SAME_M] count as one place. Never a position as text.
 * Of a destination that is not sure ([unsure]) only the town, with "≈".
 */
class TripAddresses(groups: List<TripGroup>, private val places: List<MyPlace>, private val unsure: (TripGroup) -> Boolean = { false }, known: (Point) -> String?) {
    private class Spot(val at: Point) { var name: String? = null; var done = false }
    private val spots = mutableListOf<Spot>()
    private val of = HashMap<Point, Spot>()

    init {
        groups.sortedByDescending { it.startTs }.forEach { g ->
            listOfNotNull(end(g), start(g)).forEach { p ->
                if (p in of || MyPlaces.near(places, p.lat, p.lon)?.let(::ownAddress) != null) return@forEach
                val spot = spots.firstOrNull { MyPlaces.distanceM(it.at.lat, it.at.lon, p.lat, p.lon) <= SAME_M } ?: Spot(p).also { spots += it }
                of[p] = spot
                if (!spot.done) known(p)?.let { spot.name = turned(it); spot.done = true }
            }
        }
    }

    private val open get() = spots.filter { !it.done }
    /** How many will be asked for in this export. */
    val toAsk: Int = open.size.coerceAtMost(MAX)
    var added = 0; private set
    /** Still without an answer after [lookUp]. */
    val missing: Int get() = open.size
    /** The service did not answer or asked to stop. */
    var broken = false; private set

    /** Asks one after another until [stopped]; [progress] gets the number of the one being looked up. */
    suspend fun lookUp(stopped: () -> Boolean, progress: (Int) -> Unit, ask: suspend (Point) -> PlaceAnswer) {
        open.take(MAX).forEachIndexed { i, spot ->
            if (stopped()) return
            progress(i + 1)
            when (val a = ask(spot.at)) {
                is PlaceAnswer.Name -> { spot.name = turned(a.name); spot.done = true; added++ }
                PlaceAnswer.Nothing -> spot.done = true
                PlaceAnswer.Refused, PlaceAnswer.Unreachable -> { broken = true; return }
            }
        }
    }

    fun of(g: TripGroup): Pair<String?, String?> = (name(start(g)) ?: g.trips.first().startAddress) to (name(end(g))?.let { if (unsure(g)) about(it) else it } ?: g.trips.last().endAddress)

    private fun name(p: Point?): String? {
        if (p == null) return null
        return MyPlaces.near(places, p.lat, p.lon)?.let(::ownAddress) ?: of[p]?.name
    }

    private fun start(g: TripGroup) = point(g.trips.first().startLat, g.trips.first().startLon)
    private fun end(g: TripGroup) = point(g.trips.last().endLat, g.trips.last().endLon)
    private fun point(lat: Double?, lon: Double?) = if (lat != null && lon != null) Point(lat, lon) else null

    companion object {
        const val MAX = 60
        const val SAME_M = 50.0
        /** A place saved without network has its position as the address. */
        private val POSITION = Regex("""\s*-?\d+[.,]\d+\s*[,;]?\s*-?\d+[.,]\d+\s*""")

        /** "Street 1, 12345 Town"; null when it was saved without an address. */
        internal fun ownAddress(p: MyPlace): String? {
            val street = p.address.trim().takeIf { it.isNotEmpty() && !POSITION.matches(it) } ?: return null
            // The second line is empty for the car's position: the first one then is "town, street".
            val town = p.detail.substringBefore(",").trim()
            return if (town.isEmpty()) turned(street) else "$street, $town"
        }

        /** "≈ Town" of "Street, Town". */
        internal fun about(address: String): String = "≈ " + address.substringAfterLast(", ")

        /** The app keeps "town, street"; an address reads the other way round. */
        internal fun turned(name: String): String = name.split(", ").let { if (it.size == 2) it[1] + ", " + it[0] else name }
    }
}
