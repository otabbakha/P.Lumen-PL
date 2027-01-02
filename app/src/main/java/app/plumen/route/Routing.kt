package app.plumen.route

import app.plumen.api.Http
import app.plumen.core.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale

/** A point on the road with the distance from the start along the route (km). */
@kotlinx.serialization.Serializable
data class RoutePoint(val lat: Double, val lon: Double, val km: Double)

/** The direction in which the road leaves the start, in degrees from north; null when it has no length. */
fun Road.startsToward(): Double? {
    val from = points.firstOrNull() ?: return null
    val to = points.firstOrNull { it.km >= 0.1 } ?: points.last()
    val north = to.lat - from.lat
    val east = (to.lon - from.lon) * kotlin.math.cos(from.lat * Math.PI / 180)
    return if (north == 0.0 && east == 0.0) null else (kotlin.math.atan2(east, north) * 180 / Math.PI + 360) % 360
}

/** A driving route: the road geometry, its length (km) and the driving time (minutes). */
@kotlinx.serialization.Serializable
data class Road(val points: List<RoutePoint>, val km: Double, val minutes: Double) {
    /** The place [km] along the road, at most its end. */
    fun at(km: Double): RoutePoint? {
        val b = points.firstOrNull { it.km >= km } ?: return points.lastOrNull()
        val a = points.lastOrNull { it.km < km } ?: return b
        val f = (km - a.km) / (b.km - a.km)
        return RoutePoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f, km)
    }

    /** Whether the part of the road nearest to a place was driven already at [here]. */
    fun isBehind(lat: Double, lon: Double, here: RoutePoint): Boolean {
        val beside = points.minByOrNull { app.plumen.car.Chargers.distanceKm(lat, lon, it.lat, it.lon) } ?: return false
        return beside.km < here.km - BEHIND_KM
    }
}

/** So near (km) a place may lie on either side of the car: its own place is only worked out. */
private const val BEHIND_KM = 1.0

/**
 * Driving routes from OpenStreetMap data: the OSRM car router run by FOSSGIS for openstreetmap.org
 * (no key, no Google). Start and destination are sent, and for the charging stops [Detours] asks for.
 */
object Routing {
    private const val BASE = "https://routing.openstreetmap.de/routed-car/route/v1/driving/"

    /** Fewer stations to ask for when all of them were too many. */
    private const val FEW = 6

    private val turn = Mutex()
    private var last = 0L

    /** At most one request per second in the whole app, as the service asks for. */
    private suspend fun waitTurn() = turn.withLock {
        val wait = 1100 - (System.currentTimeMillis() - last)
        if (wait in 1..1100) delay(wait)
        last = System.currentTimeMillis()
    }

    private fun request(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, alternatives: Boolean): okhttp3.Request {
        val url = BASE + String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", fromLon, fromLat, toLon, toLat) +
            "?overview=full&geometries=polyline6&alternatives=$alternatives&steps=false"
        return okhttp3.Request.Builder().url(url).header("User-Agent", app.plumen.api.Http.USER_AGENT).build()
    }

    suspend fun road(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Road? = withContext(Dispatchers.IO) {
        val req = request(fromLat, fromLon, toLat, toLon, alternatives = false)
        waitTurn()
        val body = runCatching { Http.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null } }.getOrNull()
            ?: return@withContext null
        parse(body)
    }

    /**
     * The way through all [places] (latitude, longitude) with every turn, as the service answers; null without an answer.
     * [toward] is the direction the car drives in at the start: it should not have to turn back on the spot.
     */
    suspend fun turns(places: List<Pair<Double, Double>>, toward: Double? = null): String? = withContext(Dispatchers.IO) {
        suspend fun ask(more: String): String? {
            val url = BASE + places.joinToString(";") { (lat, lon) -> String.format(Locale.US, "%.6f,%.6f", lon, lat) } + "?overview=full&geometries=polyline6&steps=true&annotations=nodes,distance$more"
            waitTurn()
            return runCatching { Http.client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()).execute().use { if (it.isSuccessful) it.body?.string() else null } }.getOrNull()
        }
        // Not every road lies in that direction: then without it.
        (if (toward == null) null else ask("&bearings=${(Math.round(toward) + 360) % 360},60" + ";".repeat(places.size - 1))) ?: ask("")
    }

    /**
     * The real extra way to stations along [road], each with [Candidate.roadMin]: from the road before a station
     * to it and back to the road behind it, against staying on the road. It finds what the distance to the road
     * does not tell: the rest area is on the other side, or the next exit is far. Those without a way there are
     * missing; null when the service gave no answer.
     */
    suspend fun detours(road: Road, stations: List<Candidate>): List<Candidate>? = withContext(Dispatchers.IO) {
        if (stations.isEmpty()) return@withContext emptyList()
        // The plan waits for it, so not for long.
        val client = Http.client.newBuilder().callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
        var refused = false
        suspend fun ask(some: List<Candidate>): List<Candidate>? {
            waitTurn()
            return runCatching {
                val req = okhttp3.Request.Builder().url(BASE + Detours.places(road, some) + "?overview=false&steps=false&continue_straight=false").header("User-Agent", Http.USER_AGENT).build()
                client.newCall(req).execute().use { refused = it.code in 400..499; Detours.parse(it.body?.string().orEmpty(), some) }
            }.getOrNull()
        }
        // Too many places in one question, for the service: then only the first ones, the stops themselves.
        ask(stations) ?: if (refused && stations.size > FEW) ask(stations.take(FEW)) else null
    }

    /** The way from one point to another with its alternatives, best first; null when the service gave no answer. */
    suspend fun ways(from: app.plumen.domain.DayPlan.Point, to: app.plumen.domain.DayPlan.Point): List<DayRoads.Way>? = withContext(Dispatchers.IO) {
        waitTurn()
        runCatching { Http.client.newCall(request(from.lat, from.lon, to.lat, to.lon, alternatives = true)).execute().use { parseWays(it.body?.string().orEmpty()) } }.getOrNull()
    }

    /** Also "there is no road" is an answer (an empty list); anything else without routes is none. */
    fun parseWays(json: String): List<DayRoads.Way>? {
        val o = runCatching { AppJson.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return null
        return when ((o["code"] as? JsonPrimitive)?.content) {
            "Ok" -> (o["routes"] as? JsonArray)?.mapNotNull { r ->
                val km = ((r as? JsonObject)?.get("distance") as? JsonPrimitive)?.doubleOrNull?.div(1000)
                val line = ((r as? JsonObject)?.get("geometry") as? JsonPrimitive)?.content
                if (km != null && line != null) DayRoads.Way(km, line) else null
            }
            "NoRoute", "NoSegment" -> emptyList()
            else -> null
        }
    }

    fun parse(json: String): Road? {
        val route = ((AppJson.parseToJsonElement(json) as? JsonObject)?.get("routes") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val km = (route["distance"] as? JsonPrimitive)?.doubleOrNull?.div(1000) ?: return null
        val min = (route["duration"] as? JsonPrimitive)?.doubleOrNull?.div(60) ?: return null
        val geo = (route["geometry"] as? JsonPrimitive)?.content ?: return null
        return Road(withDistance(decode(geo, 6)), km, min)
    }

    /** Google's encoded polyline format (here with 6 decimals, as OSRM sends it). */
    fun decode(s: String, precision: Int): List<Pair<Double, Double>> {
        val f = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<Pair<Double, Double>>()
        var i = 0; var lat = 0L; var lon = 0L
        fun next(): Long {
            var shift = 0; var result = 0L
            while (true) {
                val b = s[i++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) break
            }
            return if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        }
        while (i < s.length) {
            lat += next(); lon += next()
            out.add(lat / f to lon / f)
        }
        return out
    }

    fun withDistance(pts: List<Pair<Double, Double>>): List<RoutePoint> {
        var km = 0.0
        return pts.mapIndexed { i, (la, lo) ->
            if (i > 0) km += app.plumen.car.Chargers.distanceKm(pts[i - 1].first, pts[i - 1].second, la, lo)
            RoutePoint(la, lo, km)
        }
    }

    /** Every [stepKm] one point of the route (start and end included), for a corridor search. */
    fun sample(points: List<RoutePoint>, stepKm: Double): List<RoutePoint> {
        if (points.isEmpty()) return points
        val out = mutableListOf(points.first())
        points.forEach { p -> if (p.km - out.last().km >= stepKm) out.add(p) }
        if (out.last() != points.last()) out.add(points.last())
        return out
    }

    /** On which side of the road a place [along] it lies: 1 left, -1 right in the direction of travel. */
    fun side(points: List<RoutePoint>, along: Double, lat: Double, lon: Double): Int {
        // [along] comes from points half a kilometre apart; the nearest piece of the road is around it.
        val from = points.binarySearchBy(along - 1) { it.km }.let { if (it < 0) -it - 1 else it }
        val here = points.drop(from).takeWhile { it.km <= along + 1 }
        val at = here.indices.minByOrNull { app.plumen.car.Chargers.distanceKm(here[it].lat, here[it].lon, lat, lon) } ?: return 0
        val a = here[(at - 1).coerceAtLeast(0)]; val b = here[(at + 1).coerceAtMost(here.lastIndex)]
        val east = kotlin.math.cos(lat * Math.PI / 180)
        val cross = (b.lon - a.lon) * east * (lat - a.lat) - (b.lat - a.lat) * (lon - a.lon) * east
        return if (cross > 0) 1 else -1
    }

    /** Distance along the route of the point nearest to (lat, lon), and how far off the route it lies (km). */
    fun project(samples: List<RoutePoint>, lat: Double, lon: Double): Pair<Double, Double> {
        var best = Double.MAX_VALUE; var along = 0.0
        samples.forEach { p ->
            val d = app.plumen.car.Chargers.distanceKm(p.lat, p.lon, lat, lon)
            if (d < best) { best = d; along = p.km }
        }
        return along to best
    }
}
