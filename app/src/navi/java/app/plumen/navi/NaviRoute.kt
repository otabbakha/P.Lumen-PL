package app.plumen.navi

import app.plumen.car.Chargers
import app.plumen.core.AppJson
import app.plumen.route.RoutePoint
import app.plumen.route.Routing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** What the driver does at a turn. [exit] of a roundabout is not always known. */
internal enum class Turn { LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, SHARP_LEFT, SHARP_RIGHT, STRAIGHT, U_TURN, ROUNDABOUT, RAMP_LEFT, RAMP_RIGHT, KEEP_LEFT, KEEP_RIGHT, MERGE, STOP, ARRIVE }

/** One lane from the left; [good]: it leads on along the route. The [ways] are as painted on the road, none when nobody has entered them. */
internal data class Lane(val ways: List<Turn>, val good: Boolean)

/** A turn [km] along the road: into [street] with its number [road], on signs [toward]. */
internal data class Step(val km: Double, val turn: Turn, val street: String?, val road: String?, val toward: String?, val exit: Int? = null, val lanes: List<Lane> = emptyList())

/** A charging stop on the way, [km] along the road; the level (%) to go on with, and how long that takes. */
internal data class NaviStop(val name: String, val lat: Double, val lon: Double, val departSoc: Double, val chargeMin: Int, val km: Double = 0.0)

/** The road to drive, through its charging [stops], with every turn. [minutesAt] is the driving time up to each point. */
internal class NaviRoute(
    val points: List<RoutePoint>, private val minutesAt: DoubleArray, val steps: List<Step>, val stops: List<NaviStop>, val name: String, val lat: Double, val lon: Double,
    /** The points of the map the road runs through, each [nodeKm] along it. */
    val nodes: LongArray = LongArray(0), val nodeKm: DoubleArray = DoubleArray(0),
) {
    /** The last of the [nodes] before [x] km. */
    fun nodeAt(x: Double) = nodeKm.binarySearch(x).let { if (it < 0) -it - 2 else it }.coerceIn(0, maxOf(0, nodes.lastIndex))

    val km get() = points.last().km

    /** Minutes of driving from [from] to [to] (km). */
    fun minutes(from: Double, to: Double = km) = (at(to) - at(from)).coerceAtLeast(0.0)

    private fun at(x: Double): Double {
        val i = points.binarySearchBy(x) { it.km }.let { if (it < 0) -it - 1 else it }
        if (i <= 0) return 0.0
        if (i > points.lastIndex) return minutesAt.last()
        val a = points[i - 1].km; val b = points[i].km
        return if (b <= a) minutesAt[i] else minutesAt[i - 1] + (minutesAt[i] - minutesAt[i - 1]) * (x - a) / (b - a)
    }

    companion object {
        /** The answer of the routing service for a way through [stops] to the destination; null when it has none. */
        fun parse(json: String, stops: List<NaviStop>, name: String, lat: Double, lon: Double): NaviRoute? {
            val route = ((runCatching { AppJson.parseToJsonElement(json) }.getOrNull() as? JsonObject)?.list("routes"))?.firstOrNull() as? JsonObject ?: return null
            val points = Routing.withDistance(Routing.decode(route.text("geometry") ?: return null, 6))
            if (points.size < 2) return null
            val legs = route.list("legs").orEmpty().filterIsInstance<JsonObject>()
            if (legs.size != stops.size + 1) return null
            val total = legs.sumOf { it.number("distance") ?: 0.0 } / 1000
            // The service measures a little differently than the points.
            val scale = if (total > 0) points.last().km / total else 1.0
            val steps = ArrayList<Step>()
            val ends = ArrayList<Double>()
            val times = ArrayList<Pair<Double, Double>>().apply { add(0.0 to 0.0) }
            val nodes = ArrayList<Long>(); val nodeKm = ArrayList<Double>()
            var km = 0.0; var min = 0.0
            legs.forEachIndexed { l, leg ->
                val along = leg["annotation"] as? JsonObject
                val ids = along?.list("nodes").orEmpty().mapNotNull { (it as? JsonPrimitive)?.longOrNull }
                val long = along?.list("distance").orEmpty().mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                if (ids.size == long.size + 1) { var at = km; ids.forEachIndexed { n, id -> nodes += id; nodeKm += at * scale; at += (long.getOrNull(n) ?: 0.0) / 1000 } }
                leg.list("steps").orEmpty().filterIsInstance<JsonObject>().forEach { s ->
                    step(s, points.near(km * scale, s), l < stops.size)?.let { steps += it }
                    km += (s.number("distance") ?: 0.0) / 1000; min += (s.number("duration") ?: 0.0) / 60
                    times += km * scale to min
                }
                ends += km * scale
            }
            var i = 0
            val minutes = DoubleArray(points.size) { p ->
                while (i < times.size - 2 && times[i + 1].first < points[p].km) i++
                val (a, from) = times[i]; val (b, to) = times[i + 1]
                if (b <= a) to else from + (to - from) * ((points[p].km - a) / (b - a)).coerceIn(0.0, 1.0)
            }
            return NaviRoute(points, minutes, steps, stops.mapIndexed { n, s -> s.copy(km = ends[n]) }, name, lat, lon, nodes.toLongArray(), nodeKm.toDoubleArray())
        }

        /** Where the turn of [s] lies on the road: close to [km], as far as it is known there. */
        private fun List<RoutePoint>.near(km: Double, s: JsonObject): Double {
            val at = (s["maneuver"] as? JsonObject)?.list("location") ?: return km
            val lon = (at.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return km
            val lat = (at.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return km
            val off = 0.06 + km * 0.002
            val from = binarySearchBy(km - off) { it.km }.let { if (it < 0) -it - 1 else it }
            return drop(from).takeWhile { it.km <= km + off }.minByOrNull { Chargers.distanceKm(lat, lon, it.lat, it.lon) }?.km ?: km
        }

        /** Null for what the driver does not notice: the start, a new name of the same road, and the way out of a roundabout, which its exit tells already. */
        private fun step(s: JsonObject, km: Double, stop: Boolean): Step? {
            val m = s["maneuver"] as? JsonObject ?: return null
            val side = m.text("modifier").orEmpty()
            val plain = way(side)
            val lanes = (s.list("intersections")?.firstOrNull() as? JsonObject)?.list("lanes").orEmpty().filterIsInstance<JsonObject>().map { l ->
                Lane(l.list("indications").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.filter { it != "none" }.map(::way), (l["valid"] as? JsonPrimitive)?.booleanOrNull == true)
            }
            // Every lane leads on, or none is known to: nothing to say.
            val sure = lanes.takeIf { l -> l.any { it.good } && l.any { !it.good } }.orEmpty()
            val right = "right" in side
            val turn = when (m.text("type")) {
                "depart", "notification", "exit roundabout", "exit rotary" -> return null
                "new name", "continue" -> if (plain == Turn.STRAIGHT || m.text("type") == "new name" && side.startsWith("slight")) { if (sure.isEmpty()) return null else Turn.STRAIGHT } else plain
                "arrive" -> if (stop) Turn.STOP else Turn.ARRIVE
                "roundabout", "rotary" -> Turn.ROUNDABOUT
                // On it the way goes on without a word to say.
                "roundabout turn" -> if (plain == Turn.STRAIGHT) Turn.ROUNDABOUT else plain
                "on ramp", "off ramp" -> if (plain == Turn.STRAIGHT) return null else if (right) Turn.RAMP_RIGHT else Turn.RAMP_LEFT
                "fork" -> if (plain == Turn.STRAIGHT) Turn.STRAIGHT else if (right) Turn.KEEP_RIGHT else Turn.KEEP_LEFT
                "merge" -> Turn.MERGE
                else -> plain
            }
            return Step(km, turn, s.text("name"), s.text("ref"), (s.text("destinations"))?.let(::signs), (m["exit"] as? JsonPrimitive)?.intOrNull, sure)
        }

        /** "A 7, A 23, , B 4: Flensburg/Kiel, Husum/Heide, , " without what is missing, the places first on the sign at most. */
        internal fun signs(all: String): String? {
            val (roads, places) = all.split(": ", limit = 2).let { if (it.size == 2) it[0] to it[1] else "" to it[0] }
            fun clean(s: String) = s.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            return (clean(roads).take(1) + clean(places).take(2)).joinToString(", ").ifEmpty { null }
        }

        private fun way(s: String) = when (s) {
            "left" -> Turn.LEFT; "right" -> Turn.RIGHT; "slight left" -> Turn.SLIGHT_LEFT; "slight right" -> Turn.SLIGHT_RIGHT
            "sharp left" -> Turn.SHARP_LEFT; "sharp right" -> Turn.SHARP_RIGHT; "uturn" -> Turn.U_TURN; else -> Turn.STRAIGHT
        }

        private fun JsonObject.list(key: String) = this[key] as? JsonArray
        private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }
        private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
    }
}
