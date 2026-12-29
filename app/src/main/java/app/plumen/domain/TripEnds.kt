package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip

/**
 * Where trips really ended. For some cars the trip history names the place of the start as the end,
 * also after a long way. Then the end is where the next trip starts when the mileage goes straight
 * on, for the newest trip where the car is parked, and otherwise not known. A round trip is known
 * as one by the next start.
 *
 * On the road the car sends its position only now and then, so the end can also be a place that it
 * passed long before ([late]), and both ends of a drive can lie further apart than it drove
 * ([possible]). No place is better than a wrong one. Only for showing: nothing of it is saved.
 */
object TripEnds {
    /** The car's latest position; [at]: its time, null when the car did not say. */
    data class Parked(val lat: Double, val lon: Double, val alt: Double?, val at: Long?, val odometerKm: Double?)

    /** The end of the newest trip [id] as it was reported, but the car may have driven on from there, see [unsure]. */
    data class Unsure(val id: Long, val lat: Double, val lon: Double, val endOdo: Double?) {
        /** The parked car is shown at just this place. */
        fun isCar(p: Parked?): Boolean = p != null && MyPlaces.distanceM(lat, lon, p.lat, p.lon) <= AT_CHARGER_M &&
            (p.odometerKm == null || endOdo == null || kotlin.math.abs(p.odometerKm - endOdo) <= SAME_KM)
    }

    enum class Source { REPORTED, NEXT_START, PARKED, UNKNOWN }

    /** So close to the start that the end may just be a copy of it. */
    private const val COPY_M = 50.0
    /** A way this short can really end there. */
    private const val SHORT_KM = 0.3
    /** Mileage is rounded in the history. */
    private const val SAME_KM = 0.5
    /** The clocks of the position and of the trip may differ a little. */
    private const val EARLY_SEC = 120L
    /** Ends further apart than driven, by more than this, cannot both be right (mileage and positions are not exact). */
    private const val SLACK_KM = 1.0
    /** No ferry or car train takes a parked car on faster than this; the Channel Tunnel comes to about 85. */
    private const val CARRIED_KMH = 100.0
    /** The car charged at a place when it was this close to it. */
    private const val AT_CHARGER_M = 1000.0
    /** From so long after the end on, a position is not the one sent with it. */
    private const val LATER_SEC = 120L
    /** On a way this long the last position can be from well before the end. */
    private const val UNSURE_KM = 10.0
    /** The car can begin to record a trip only after so many kilometres. */
    private const val LOST_KM = 2.0
    /** Whoever unplugs the car drives off within this time. */
    private const val LEFT_SEC = 20 * 60L

    /** [trips] in any order, with their ends put right; the order stays. */
    fun resolve(trips: List<Trip>, parked: Parked?, charges: List<Charge> = emptyList(), stood: Set<Long> = emptySet(), arrived: Set<String> = emptySet()): List<Trip> {
        val ends = sources(trips, parked, charges, stood, arrived)
        return trips.map { t -> ends[t]?.second ?: t }
    }

    /**
     * The newest trip, when its end is only what the car reported at its end. After a longer way that was often
     * a place passed before, and neither its time nor anything else tells. Not even a charge there: its place is
     * the same reported position. Sure is one of the user's own [places], a later position ([Source.PARKED]), the next start,
     * and a way there as long as the car drove ([arrived], see [EndCheck]).
     */
    fun unsure(trips: List<Trip>, parked: Parked?, charges: List<Charge>, places: List<MyPlace>, arrived: Set<String> = emptySet()): Unsure? {
        // The neighbours are enough for the newest one.
        val last = trips.sortedByDescending { it.startTs }.take(4)
        val t = last.firstOrNull()?.takeIf { it.distanceKm >= UNSURE_KM && EndCheck.key(it) !in arrived } ?: return null
        val (source, shown) = sources(last, parked, charges).getValue(t)
        val at = point(shown.endLat, shown.endLon)
        return if (source != Source.REPORTED || at == null || MyPlaces.near(places, at.lat, at.lon) != null) null else Unsure(t.id, at.lat, at.lon, t.endOdo)
    }

    /** What each trip's end is taken from, with the trip as it is to be shown. [stood]: see [stood]. */
    fun sources(trips: List<Trip>, parked: Parked?, charges: List<Charge> = emptyList(), stood: Set<Long> = emptySet(), arrived: Set<String> = emptySet()): Map<Trip, Pair<Source, Trip>> {
        val asc = trips.sortedBy { it.startTs }
        val placed = charges.filter { it.latitude != null && it.longitude != null }.sortedBy { it.startTs }
        return asc.zip(starts(possible(asc.mapIndexed { i, t -> end(t, asc.getOrNull(i + 1), parked, placed) }, placed), charges, stood, arrived)).toMap()
    }

    /**
     * A start the car did not name is where the trip before ended, when the mileage goes straight on. When the first
     * of it is missing, the car must have charged there until shortly before, or have [stood] there.
     * Not after a long way with only the reported end, which may be a place passed before, see [unsure], unless the car [arrived] there.
     */
    private fun starts(ends: List<Pair<Source, Trip>>, charges: List<Charge>, stood: Set<Long>, arrived: Set<String>): List<Pair<Source, Trip>> = ends.mapIndexed { i, (s, t) ->
        val (source, before) = ends.getOrNull(i - 1) ?: return@mapIndexed s to t
        val at = point(before.endLat, before.endLon) ?: return@mapIndexed s to t
        val gap = gap(before, t) ?: return@mapIndexed s to t
        val on = t.startTs >= before.endTs - 60 && (kotlin.math.abs(gap) <= SAME_KM || gap in 0.0..LOST_KM && (t.startTs in stood || charges.any { leftFrom(it, before, t) }))
        val to = point(t.endLat, t.endLon)
        if (t.source == TripFile.SOURCE || point(t.startLat, t.startLon) != null || !on || source == Source.REPORTED && before.distanceKm >= UNSURE_KM && EndCheck.key(before) !in arrived ||
            to != null && metres(at, to) / 1000 > t.distanceKm + gap.coerceAtLeast(0.0) + SLACK_KM) s to t
        else s to t.copy(startLat = at.lat, startLon = at.lon, startAlt = before.endAlt)
    }

    /** The kilometres between the end of [before] and the start of [t] that are in no trip. */
    private fun gap(before: Trip, t: Trip): Double? = before.endOdo?.let { from -> t.startOdo?.let { it - from } }

    /**
     * The trips (by their start) whose first kilometres are missing, but the car reported again after the trip before,
     * with the same mileage, and until shortly before the start never with another one. To be kept: the readings in [log] are not.
     */
    fun stood(trips: List<Trip>, log: List<SocPoint>): Set<Long> = trips.sortedBy { it.startTs }.zipWithNext().filter { (before, t) ->
        val gap = gap(before, t)
        if (t.source == TripFile.SOURCE || gap == null || gap <= SAME_KM || gap > LOST_KM || point(t.startLat, t.startLon) != null) return@filter false
        val (same, other) = log.filter { it.odo != null && it.ts > before.endTs + LATER_SEC && it.ts <= t.startTs + EARLY_SEC }.partition { kotlin.math.abs(it.odo!! - before.endOdo!!) <= SAME_KM }
        same.isNotEmpty() && other.none { it.ts < t.startTs - LEFT_SEC }
    }.map { it.second.startTs }.toSet()

    /** The car was on the cable of [c] where [before] ended, until shortly before [t]. The mileage tells that; the position can be older. */
    private fun leftFrom(c: Charge, before: Trip, t: Trip): Boolean {
        val end = c.endTs ?: return false
        val odo = c.odometerKm ?: return false
        return end in t.startTs - LEFT_SEC..t.startTs + EARLY_SEC && end >= before.endTs && kotlin.math.abs(odo - before.endOdo!!) <= SAME_KM
    }

    /**
     * The newest [n] trips without a named start, for a problem report: what is known about the way there.
     * Only kilometres and minutes, never a place.
     */
    fun startCheck(trips: List<Trip>, parked: Parked?, charges: List<Charge>, stood: Set<Long> = emptySet(), arrived: Set<String> = emptySet(), n: Int = 5): List<String> {
        val shown = sources(trips, parked, charges, stood, arrived).values.map { it.second }
        return shown.zip(trips.sortedBy { it.startTs }).withIndex().filter { (_, p) -> p.second.source != TripFile.SOURCE && point(p.second.startLat, p.second.startLon) == null }.takeLast(n).reversed().map { (i, p) ->
            val before = shown.getOrNull(i - 1)
            val charge = charges.filter { c -> c.endTs?.let { it <= p.second.startTs + EARLY_SEC } == true && (before == null || c.endTs!! >= before.endTs) }.maxByOrNull { it.endTs!! }
            fun km(v: Double?) = v?.let { "%.1f km".format(java.util.Locale.ROOT, it) } ?: "?"
            "${if (point(p.first.startLat, p.first.startLon) != null) "filled in" else "open"} · driven ${km(p.second.distanceKm)} · trip before ${km(before?.distanceKm)}, " +
                "its end ${if (before != null && point(before.endLat, before.endLon) != null) "known" else "unknown"} · in no trip ${km(before?.let { gap(it, p.second) })} · " +
                (charge?.let { "off the cable ${(p.second.startTs - it.endTs!!) / 60} min before, ${km(before?.endOdo?.let { o -> it.odometerKm?.minus(o) })} after that trip, ${km(before?.let { b -> point(b.endLat, b.endLon) }?.let { e -> point(it.latitude, it.longitude)?.let { c -> metres(e, c) / 1000 } })} from its end" } ?: "no charge between") + " · reported there again ${if (p.second.startTs in stood) "yes" else "no"}"
        }
    }

    /** Where the car charged between the end of [t] and [until], or since then. */
    private fun charged(t: Trip, until: Long?, placed: List<Charge>): DayPlan.Point? {
        // Sorted by time: a long history is not gone through for every trip.
        var from = placed.binarySearchBy(t.endTs - EARLY_SEC) { it.startTs }.let { if (it < 0) -it - 1 else it }
        while (from < placed.size && (until == null || placed[from].startTs <= until + EARLY_SEC)) {
            val c = placed[from++]
            if (c.odometerKm == null || t.endOdo == null || kotlin.math.abs(c.odometerKm - t.endOdo) <= SAME_KM) return point(c.latitude, c.longitude)
        }
        return null
    }

    /**
     * The end [to] is a place the car had passed before: the next trip starts at [start] with the
     * same mileage, and the car charged there or could not have been carried so far in that time.
     */
    private fun late(t: Trip, next: Trip, to: DayPlan.Point, start: DayPlan.Point, placed: List<Charge>): Boolean {
        val apart = metres(to, start)
        if (apart <= AT_CHARGER_M) return false
        // The next start has to suit this drive and the next one, or it may be the wrong one.
        point(t.startLat, t.startLon)?.let { if (metres(it, start) / 1000 > t.distanceKm + SLACK_KM) return false }
        point(next.endLat, next.endLon)?.let { if (metres(start, it) / 1000 > next.distanceKm + SLACK_KM) return false }
        if (charged(t, next.startTs, placed)?.let { metres(it, start) <= AT_CHARGER_M } == true) return true
        return apart / 1000 > CARRIED_KMH * (next.startTs - t.endTs).coerceAtLeast(0) / 3600.0
    }

    /** One stop with its mileage; [charged]: the car charged at the same place, which can be as old as the place itself. */
    private class Halt(val at: DayPlan.Point, val odo: Double, val charged: Boolean)

    /** Leaves out the places that cannot be right, because a drive between them was shorter than the straight line. */
    private fun possible(ends: List<Pair<Source, Trip>>, placed: List<Charge>): List<Pair<Source, Trip>> {
        val out = ends.toMutableList()
        fun from(i: Int) = out.getOrNull(i)?.second?.let { t -> t.startOdo?.let { o -> point(t.startLat, t.startLon)?.let { Halt(it, o, near(it, out.getOrNull(i - 1)?.second, t.startTs, placed)) } } }
        fun to(i: Int) = out.getOrNull(i)?.second?.let { t -> t.endOdo?.let { o -> point(t.endLat, t.endLon)?.let { Halt(it, o, near(it, t, out.getOrNull(i + 1)?.second?.startTs, placed)) } } }
        for (i in out.indices) {
            if (out[i].second.source == TripFile.SOURCE) continue
            val a = from(i) ?: continue
            val b = to(i) ?: continue
            if (fits(a, b)) continue
            // The neighbours tell which of the two is wrong. If it could be either, a place where the car charged stays.
            val before = from(i - 1); val after = to(i + 1)
            val withoutA = before == null || fits(before, b)
            val withoutB = after == null || fits(a, after)
            val open = withoutA == withoutB
            val dropA = if (open) !a.charged || b.charged else withoutA
            val dropB = if (open) !b.charged || a.charged else withoutB
            if (dropA) {
                out[i] = out[i].let { (s, t) -> s to t.copy(startLat = null, startLon = null, startAlt = null) }
                // The end of the trip before is the same stop, when it names the same place.
                if (i > 0) to(i - 1)?.let { if (metres(it.at, a.at) <= AT_CHARGER_M) out[i - 1] = Source.UNKNOWN to out[i - 1].second.copy(endLat = null, endLon = null, endAlt = null) }
            }
            if (dropB) {
                out[i] = Source.UNKNOWN to out[i].second.copy(endLat = null, endLon = null, endAlt = null)
                out.getOrNull(i + 1)?.let { (s, t) -> point(t.startLat, t.startLon)?.let { if (metres(it, b.at) <= AT_CHARGER_M) out[i + 1] = s to t.copy(startLat = null, startLon = null, startAlt = null) } }
            }
        }
        return out
    }

    private fun near(p: DayPlan.Point, t: Trip?, until: Long?, placed: List<Charge>) = t != null && charged(t, until, placed)?.let { metres(it, p) <= AT_CHARGER_M } == true

    /** Mileage, not the sum of the trips: one may be missing in the history. */
    private fun fits(a: Halt, b: Halt) = metres(a.at, b.at) / 1000 <= b.odo - a.odo + SLACK_KM

    private fun end(t: Trip, next: Trip?, parked: Parked?, placed: List<Charge>): Pair<Source, Trip> {
        // From a file: there are addresses, but no positions.
        if (t.source == TripFile.SOURCE) return Source.UNKNOWN to t
        val from = point(t.startLat, t.startLon)
        val to = point(t.endLat, t.endLon)
        val copied = from != null && to != null && metres(from, to) <= COPY_M
        val odo = t.endOdo
        val start = next?.let { point(it.startLat, it.startLon) }
        val on = odo != null && next?.startOdo != null && kotlin.math.abs(next.startOdo - odo) <= SAME_KM && next.startTs >= t.endTs - 60
        fun at(p: DayPlan.Point?, alt: Double?) = t.copy(endLat = p?.lat, endLon = p?.lon, endAlt = alt)
        if (to != null && next == null) later(t, to, parked)?.let { return Source.PARKED to at(it, parked?.alt) }
        if (to != null && (!copied || t.distanceKm <= SHORT_KM))
            return if (on && start != null && late(t, next!!, to, start, placed)) Source.NEXT_START to at(start, next.startAlt) else Source.REPORTED to t
        if (next != null) {
            return if (on && start != null) Source.NEXT_START to at(start, next.startAlt) else Source.UNKNOWN to at(null, null)
        }
        // The car keeps the place of the start while it drives: only another one, or a later one, is the end.
        val here = parked?.takeIf { odo != null && it.odometerKm != null && kotlin.math.abs(it.odometerKm - odo) <= SAME_KM && (it.at == null || it.at >= t.endTs - EARLY_SEC) }
            ?.let { DayPlan.Point(it.lat, it.lon) }?.takeIf { from == null || metres(from, it) > DayPlan.SAME_PLACE_M }
        return if (here != null) Source.PARKED to at(here, parked.alt) else Source.UNKNOWN to at(null, null)
    }

    /**
     * The car said clearly after the end, with the same mileage, that it stands somewhere else than [to].
     * The position sent with the end itself often comes some seconds later and can be an old one.
     */
    private fun later(t: Trip, to: DayPlan.Point, parked: Parked?): DayPlan.Point? = parked
        ?.takeIf { it.at != null && it.at >= t.endTs + LATER_SEC && it.odometerKm != null && t.endOdo != null && kotlin.math.abs(it.odometerKm - t.endOdo) <= SAME_KM }
        ?.let { DayPlan.Point(it.lat, it.lon) }?.takeIf { metres(to, it) > AT_CHARGER_M }

    private fun point(lat: Double?, lon: Double?) = if (lat != null && lon != null) DayPlan.Point(lat, lon) else null
    private fun metres(a: DayPlan.Point, b: DayPlan.Point) = MyPlaces.distanceM(a.lat, a.lon, b.lat, b.lon)
}
