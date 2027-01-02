package app.plumen.domain

import app.plumen.db.Trip
import kotlin.math.abs

/**
 * How high the trips start and end. The trip history often leaves it out, but the parked car sends it with its
 * position: kept per mileage, as the car stands still while that stays the same. Only for showing, no saved
 * trip is changed, and no place is kept.
 */
object TripAltitude {
    /** kv keys, each with the car: the readings, and whether it ever reported another altitude than 0. */
    const val KEY = "stop_alt"
    const val SEEN = "alt_seen"
    /** So many stops are kept. */
    private const val KEEP = 2000
    /** Mileage is rounded in the history. */
    private const val SAME_KM = 0.5
    /** The clocks of the position and of the trip may differ a little; from so long after the end on, a position is not the one sent with it. */
    private const val CLOCK_SEC = 120L
    /** From the Dead Sea to the highest roads there are. */
    private val EARTH = -450.0..6000.0

    /** [own]: the position came clearly after the trip's end, so it is where the car stands. Otherwise it is the one the trip names as its end. */
    data class Stop(val odo: Double, val alt: Double, val own: Boolean)

    fun decode(s: String?): List<Stop> = s.orEmpty().split('|').mapNotNull { e ->
        val p = e.split(';').takeIf { it.size == 3 } ?: return@mapNotNull null
        Stop(p[0].toDoubleOrNull() ?: return@mapNotNull null, p[1].toDoubleOrNull() ?: return@mapNotNull null, p[2] == "1")
    }

    fun encode(l: List<Stop>): String = l.joinToString("|") { "${it.odo};${it.alt};${if (it.own) 1 else 0}" }

    fun real(alt: Double?): Boolean = alt != null && alt in EARTH

    /**
     * The altitude of the parked car [s] as the one of the place where the newest of [trips] ended; null when mileage,
     * time or place do not fit it. [trips] as they are saved.
     */
    fun stop(s: VehicleStatus, trips: List<Trip>): Stop? {
        val alt = s.altitude?.takeIf(::real) ?: return null
        val odo = s.odometerKm ?: return null
        val at = s.positionAt ?: return null
        if (s.inUse || s.latitude == null || s.longitude == null) return null
        val last = trips.filter { it.source != TripFile.SOURCE }.sortedByDescending { it.startTs }.take(4)
        val t = last.firstOrNull() ?: return null
        if (t.endOdo == null || abs(t.endOdo - odo) > SAME_KM || at < t.endTs - CLOCK_SEC) return null
        // The end as it is shown while the car stands there.
        val end = TripEnds.resolve(last, TripEnds.Parked(s.latitude, s.longitude, alt, at, odo)).first()
        if (!near(end.endLat, end.endLon, s.latitude, s.longitude)) return null
        return Stop(t.endOdo, alt, own = at >= t.endTs + CLOCK_SEC)
    }

    /** [list] with [s]; the same list when it says nothing new. A position of its own replaces the one sent with the end. */
    fun add(list: List<Stop>, s: Stop): List<Stop> {
        val old = list.firstOrNull { abs(it.odo - s.odo) < 0.05 }
        if (old != null && (old.own || !s.own)) return list
        return (list - setOfNotNull(old) + s).takeLast(KEEP)
    }

    /** A car without a height sends 0. At the sea it is right: only from a car that has reported another one. */
    fun zeroCounts(trips: List<Trip>, seen: Boolean): Boolean = seen || trips.any { real(it.startAlt) && it.startAlt != 0.0 || real(it.endAlt) && it.endAlt != 0.0 }

    /**
     * [shown] (see [TripEnds.resolve]; the same order as [saved]) with the altitudes that are known otherwise: from the
     * [stops], from the neighbour at the same stop, and from other trips to the same place. None without a place.
     */
    fun fill(shown: List<Trip>, saved: List<Trip>, stops: List<Stop>, zeroCounts: Boolean): List<Trip> {
        fun ok(a: Double?) = a?.takeIf { real(it) && (it != 0.0 || zeroCounts) }
        val odos = stops.filter { ok(it.alt) != null }.sortedBy { it.odo }
        fun stop(odo: Double?): Stop? {
            if (odo == null || odos.isEmpty()) return null
            val i = odos.binarySearchBy(odo) { it.odo }.let { if (it < 0) -it - 1 else it }
            return listOfNotNull(odos.getOrNull(i - 1), odos.getOrNull(i)).minByOrNull { abs(it.odo - odo) }?.takeIf { abs(it.odo - odo) <= SAME_KM }
        }
        val out = shown.zip(saved).map { (t, s) ->
            val at = if (t.endLat == null || t.endLon == null || ok(t.endAlt) != null) null else stop(t.endOdo)?.takeIf { it.own || t.endLat == s.endLat && t.endLon == s.endLon }
            val start = ok(t.startAlt); val end = ok(t.endAlt) ?: at?.alt
            if (start == t.startAlt && end == t.endAlt) t else t.copy(startAlt = start, endAlt = end)
        }.toMutableList()
        // The car stood still between two trips.
        val order = out.indices.sortedBy { out[it].startTs }
        for ((a, b) in order.zipWithNext()) {
            val x = out[a]; val y = out[b]
            if (x.endOdo == null || y.startOdo == null || abs(x.endOdo - y.startOdo) > SAME_KM || !near(x.endLat, x.endLon, y.startLat, y.startLon)) continue
            if (y.startAlt == null && x.endAlt != null) out[b] = y.copy(startAlt = x.endAlt)
            else if (x.endAlt == null && y.startAlt != null) out[a] = x.copy(endAlt = y.startAlt)
        }
        // The same place at another time; the newest one counts.
        val known = HashMap<Pair<Long, Long>, MutableList<Triple<Double, Double, Double>>>()
        fun put(lat: Double?, lon: Double?, alt: Double?) { if (lat != null && lon != null && alt != null) known.getOrPut(cell(lat, lon)) { mutableListOf() } += Triple(lat, lon, alt) }
        for (i in order.asReversed()) out[i].let { put(it.endLat, it.endLon, it.endAlt); put(it.startLat, it.startLon, it.startAlt) }
        if (known.isEmpty()) return out
        fun same(lat: Double?, lon: Double?): Double? {
            if (lat == null || lon == null) return null
            val (y, x) = cell(lat, lon)
            for (i in -1..1) for (j in -1..1) known[y + i to x + j]?.firstOrNull { MyPlaces.distanceM(lat, lon, it.first, it.second) <= SPOT_M }?.let { return it.third }
            return null
        }
        return out.map { t ->
            if (t.startAlt != null && t.endAlt != null) t
            else t.copy(startAlt = t.startAlt ?: same(t.startLat, t.startLon), endAlt = t.endAlt ?: same(t.endLat, t.endLon))
        }
    }

    /** So close that it is the same place to park, also on a slope. */
    private const val SPOT_M = 50.0
    /** Cells at least [SPOT_M] wide, up to 75 degrees north. */
    private fun cell(lat: Double, lon: Double) = Math.floor(lat / 0.0005).toLong() to Math.floor(lon / 0.002).toLong()

    private fun near(aLat: Double?, aLon: Double?, bLat: Double?, bLon: Double?) =
        aLat != null && aLon != null && bLat != null && bLon != null && MyPlaces.distanceM(aLat, aLon, bLat, bLon) <= DayPlan.SAME_PLACE_M

    /** What a shown trip passes: start, each stop, destination. Empty when neither of its ends is known. [unsure]: the destination is not. */
    fun way(g: TripGroup, unsure: Boolean): List<Double?> {
        val all = listOf(g.first.startAlt) + g.trips.map { it.endAlt }
        val way = if (unsure) all.dropLast(1) + null else all
        return if (way.first() == null && way.last() == null) emptyList() else way
    }
}
