package app.plumen.navi

import app.plumen.route.RoutePoint
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/** Where the phone is: [speed] in m/s and the direction [toward] (0 is north) only while it moves, [accuracy] in metres, [at] in ms of a clock that never jumps. */
internal data class Fix(val lat: Double, val lon: Double, val speed: Double?, val toward: Double?, val accuracy: Double, val at: Long)

/** The car on the map. [km]: how far along the road, null when it is not on it. [lost]: it has certainly left the road, a new one is needed. */
internal data class Spot(val lat: Double, val lon: Double, val toward: Double, val km: Double?, val lost: Boolean = false)

/**
 * Puts the phone's position on the road. It goes on from the last place, so a road that crosses itself or comes back beside itself is
 * no trouble, and it takes several positions in a row away from the road before the car counts as having left it.
 */
internal class Following(private val road: List<RoutePoint>) {
    private val north = 110_540.0
    private val east = 111_320.0 * cos(road.first().lat * PI / 180)
    private var km = 0.0
    private var found = false
    private var last: Fix? = null
    private var toward = 0.0
    private var away = ArrayDeque<Fix>()

    private class Match(val km: Double, val off: Double, val toward: Double, val rating: Double)

    fun next(f: Fix): Spot {
        val before = last
        last = f
        val sec = if (before == null) 0.0 else (f.at - before.at).coerceAtLeast(0) / 1000.0
        val moves = (f.speed ?: 0.0) >= SLOW
        if (moves && f.toward != null) toward = f.toward
        val reach = max(120.0, (f.speed ?: 0.0) * sec * 2 + f.accuracy * 2) / 1000
        // Only the next part first: the car does not jump.
        val near = if (found) match(f, km - BACK, km + reach) else null
        val limit = max(NEAR, f.accuracy * 1.5)
        val best = near?.takeIf { it.off <= limit } ?: match(f, 0.0, Double.MAX_VALUE)?.takeIf { it.off <= limit } ?: near
        val right = best != null && best.off <= limit && !(moves && f.toward != null && turned(f.toward, best.toward) > WRONG)
        if (right) {
            away.clear()
            km = best!!.km; found = true
            val p = road.at(km)
            if (moves || before == null) toward = best.toward
            return Spot(p.lat, p.lon, toward, km)
        }
        // A bad position says nothing about the road, and standing still is not driving away.
        if (f.accuracy <= GOOD && moves) away += f
        val lost = away.size >= TIMES && (away.last().at - away.first().at) >= LONG && metres(away.first(), away.last()) >= FAR
        return Spot(f.lat, f.lon, toward, null, lost)
    }

    private fun metres(a: Fix, b: Fix) = hypot((a.lat - b.lat) * north, (a.lon - b.lon) * east)

    /** The best place on the road between [from] and [to]: close by, and leading the way the car goes. */
    private fun match(f: Fix, from: Double, to: Double): Match? {
        var i = road.binarySearchBy(from) { it.km }.let { if (it < 0) -it - 1 else it }.coerceIn(1, road.lastIndex)
        // The degrees of longitude are narrower farther north.
        val wide = 111_320.0 * cos(f.lat * PI / 180)
        var best: Match? = null
        while (i <= road.lastIndex && road[i - 1].km <= to) {
            val a = road[i - 1]; val b = road[i++]
            val ax = (a.lon - f.lon) * wide; val ay = (a.lat - f.lat) * north
            val dx = (b.lon - a.lon) * wide; val dy = (b.lat - a.lat) * north
            val len = dx * dx + dy * dy
            if (len == 0.0) continue
            val t = (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
            val off = hypot(ax + dx * t, ay + dy * t)
            if (best != null && off > best.rating) continue
            val way = (atan2(dx, dy) * 180 / PI + 360) % 360
            val other = if ((f.speed ?: 0.0) >= SLOW && f.toward != null && turned(f.toward, way) > WRONG) AGAINST else 0.0
            if (best == null || off + other < best.rating) best = Match(a.km + (b.km - a.km) * t, off, way, off + other)
        }
        return best
    }

    companion object {
        /** From this speed (m/s) on the phone knows its direction. */
        private const val SLOW = 2.5
        /** So far beside the road (m) the car is still on it. */
        private const val NEAR = 35.0
        /** Positions worse than this (m) never count against the road. */
        private const val GOOD = 30.0
        private const val TIMES = 4
        private const val LONG = 3_000L
        private const val FAR = 40.0
        private const val BACK = 0.04
        /** So many degrees off, the car goes another way. */
        private const val WRONG = 75.0
        private const val AGAINST = 60.0

        fun turned(a: Double, b: Double) = abs((a - b).IEEErem(360.0))
    }
}

/** The place [km] along the road, at most its end. */
internal fun List<RoutePoint>.at(km: Double): RoutePoint {
    val i = binarySearchBy(km) { it.km }.let { if (it < 0) -it - 1 else it }
    if (i <= 0) return first()
    if (i > lastIndex) return last()
    val a = this[i - 1]; val b = this[i]
    val t = if (b.km <= a.km) 1.0 else (km - a.km) / (b.km - a.km)
    return RoutePoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t, km)
}

/** When the routing service may be asked again. It is free for everybody, so a car that keeps leaving the road waits longer each time. */
internal class Again {
    private val asked = ArrayDeque<Long>()

    fun may(now: Long): Boolean {
        while (asked.isNotEmpty() && now - asked.first() > HOUR) asked.removeFirst()
        if (asked.size >= MOST) return false
        val lately = asked.count { now - it < WHILE }
        return asked.isEmpty() || now - asked.last() >= FIRST shl lately.coerceAtMost(4)
    }

    fun asked(now: Long) { asked += now }

    private companion object {
        const val FIRST = 5_000L
        const val WHILE = 5 * 60_000L
        const val HOUR = 3_600_000L
        const val MOST = 30
    }
}
