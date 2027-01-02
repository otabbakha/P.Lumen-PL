package app.plumen.domain

/** Places and ways of the trips of one day, for its map and for the names in the lists. */
object DayPlan {
    data class Point(val lat: Double, val lon: Double)

    /** Two positions closer than this are the same place: the car rarely reports exactly the same one twice. */
    const val SAME_PLACE_M = 150.0

    /** Where a shown trip starts, and where each of its parts ends; null for what the car did not report. */
    fun stations(g: TripGroup): List<Point?> =
        listOf(point(g.first.startLat, g.first.startLon)) + g.trips.map { point(it.endLat, it.endLon) }

    /** The addresses of the same places, for trips from a file: they have no positions. */
    fun addresses(g: TripGroup): List<String?> = listOf(g.first.startAddress) + g.trips.map { it.endAddress }

    /** One part of a trip between two places; [km] driven, null where a place between them is not known. */
    data class Leg(val from: Point, val to: Point, val km: Double?)

    /**
     * The parts of a shown trip between its places, moved onto the [stops] of the day. A part that
     * ends where it started is none; past an unknown place, one part leads on to the next known one.
     */
    fun legs(g: TripGroup, stops: List<Point>): List<Leg> {
        val at = stations(g).map { p -> p?.let { stopOf(it, stops) } }
        val out = mutableListOf<Leg>()
        var from = at.first(); var gap = false
        g.trips.forEachIndexed { i, t ->
            val to = at[i + 1]
            val start = from
            if (to == null) { gap = true; return@forEachIndexed }
            if (start != null && start != to) out += Leg(start, to, t.distanceKm.takeIf { !gap })
            from = to; gap = false
        }
        return out
    }

    /** The different places among [points], in their order. */
    fun stops(points: List<Point>): List<Point> {
        val out = mutableListOf<Point>()
        points.forEach { p -> if (out.none { metres(it, p) <= SAME_PLACE_M }) out += p }
        return out
    }

    /** The one of [stops] that [p] belongs to. */
    fun stopOf(p: Point, stops: List<Point>): Point = stops.minByOrNull { metres(it, p) }?.takeIf { metres(it, p) <= SAME_PLACE_M } ?: p

    /**
     * Looked up places ("Town, Street") next to each other: when all of them are in the same town,
     * only the street says which is which. Null (not known, or a saved place with its own name) stays out of it.
     */
    fun shortNames(names: List<String?>): List<String?> {
        val towns = names.filterNotNull().map { it.substringBefore(", ") }
        if (towns.size < 2 || towns.distinct().size > 1) return names
        return names.map { it?.substringAfter(", ") }
    }

    /** "Town, Shop" for a looked up place ("Town, Street") on the car park of a shop. */
    fun withShop(name: String, shop: String): String = if (", " in name) name.substringBefore(", ") + ", " + shop else shop

    /** A looked up place ("Town, Street") that is not sure: only its town. */
    fun aboutTown(name: String): String = "≈ " + name.substringBefore(", ")

    private fun point(lat: Double?, lon: Double?) = if (lat != null && lon != null) Point(lat, lon) else null
    private fun metres(a: Point, b: Point) = MyPlaces.distanceM(a.lat, a.lon, b.lat, b.lon)
}
