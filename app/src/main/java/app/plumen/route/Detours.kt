package app.plumen.route

import app.plumen.core.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale

/** The question about the extra way to stations, and its answer: one route through all of them, see [Routing.detours]. */
internal object Detours {
    /** So far before and behind a station the road is compared (km): the exit that leads to it can be a while before. */
    private const val AROUND_KM = 20.0
    /** At most so many stations in one question: a longer one the service may refuse. */
    const val MOST = 20
    private const val PLACES = 5

    private fun before(road: Road, c: Candidate) = road.points.last { it.km <= maxOf(0.0, c.alongKm - AROUND_KM) }
    private fun behind(road: Road, c: Candidate) = road.points.firstOrNull { it.km >= c.alongKm + AROUND_KM } ?: road.points.last()

    /** For each station: the road before it, the station, the road behind it, and the same two without it. */
    fun places(road: Road, stations: List<Candidate>): String = stations.flatMap { c ->
        val a = before(road, c); val b = behind(road, c)
        listOf(a.lat to a.lon, c.charger.lat to c.charger.lon, b.lat to b.lon, a.lat to a.lon, b.lat to b.lon)
    }.joinToString(";") { (la, lo) -> String.format(Locale.US, "%.5f,%.5f", lo, la) }

    /** Null when that is no answer to [places]. */
    fun parse(json: String, stations: List<Candidate>): List<Candidate>? {
        val route = ((AppJson.parseToJsonElement(json) as? JsonObject)?.get("routes") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        fun of(leg: Any?, key: String) = ((leg as? JsonObject)?.get(key) as? JsonPrimitive)?.doubleOrNull
        val legs = (route["legs"] as? JsonArray)?.map { (of(it, "distance") ?: return null) / 1000 to (of(it, "duration") ?: return null) / 60 } ?: return null
        if (legs.size != stations.size * PLACES - 1) return null
        return stations.mapIndexed { i, c ->
            val (there, back) = legs.subList(i * PLACES, i * PLACES + 2)
            val without = legs[i * PLACES + 3]
            c.copy(detourKm = (there.first + back.first - without.first).coerceAtLeast(0.0), roadMin = (there.second + back.second - without.second).coerceAtLeast(0.0))
        }
    }
}
