package app.plumen.navi

import app.plumen.route.RoutePoint
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos

/** A drive along [road] without a car, one position each second: to try the navigation at home, and for the tests. [gaps] (km) are tunnels. */
internal class Replay(private val road: List<RoutePoint>, private val speed: (Double) -> Double, private val gaps: List<ClosedFloatingPointRange<Double>> = emptyList(), private val off: (Int) -> Pair<Double, Double> = { 0.0 to 0.0 }) {
    private var km = 0.0
    private var sec = 0

    val over get() = km >= road.last().km

    /** The position a second later; null in a tunnel. */
    fun next(): Fix? {
        val v = speed(km)
        km = (km + v / 1000).coerceAtMost(road.last().km)
        sec++
        if (gaps.any { km in it }) return null
        val a = road.at(km - 0.005); val b = road.at(km + 0.005); val p = road.at(km)
        val toward = (atan2((b.lon - a.lon) * cos(p.lat * PI / 180), b.lat - a.lat) * 180 / PI + 360) % 360
        val (north, east) = off(sec)
        return Fix(p.lat + north / 110_540, p.lon + east / (111_320 * cos(p.lat * PI / 180)), v, toward, 8.0, sec * 1000L)
    }
}
