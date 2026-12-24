package app.plumen.domain

import app.plumen.core.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Home and Work are fixed entries (one each, name from the app); the user adds any number of own places. */
enum class PlaceKind { HOME, WORK, CUSTOM }

/** A place the user saved for the map (Settings › Navigation and map › My places). Stays on the phone and is part of the backup. */
@Serializable
data class MyPlace(
    val id: String,
    val kind: PlaceKind,
    /** Own name for CUSTOM; empty for HOME and WORK (their name comes from the app texts). */
    val name: String = "",
    /** First line: "street number" or the place name. */
    val address: String = "",
    /** Second line: "postcode town, country". */
    val detail: String = "",
    val lat: Double,
    val lon: Double,
)

object MyPlaces {
    /** kv key of the list; kv rows go into the backup. */
    const val KEY = "my_places"

    fun decode(json: String?): List<MyPlace> =
        json?.let { runCatching { AppJson.decodeFromString(ListSerializer(MyPlace.serializer()), it) }.getOrNull() }.orEmpty()

    fun encode(list: List<MyPlace>): String = AppJson.encodeToString(ListSerializer(MyPlace.serializer()), list)

    /** Home and Work first (in that order), then the own places as saved. */
    fun sorted(list: List<MyPlace>): List<MyPlace> = list.sortedBy { it.kind.ordinal }

    /** Saves [p]: replaces the entry with the same id; Home and Work stay one each. */
    fun put(list: List<MyPlace>, p: MyPlace): List<MyPlace> {
        val rest = list.filterNot { it.id == p.id || (p.kind != PlaceKind.CUSTOM && it.kind == p.kind) }
        return sorted(rest + p)
    }

    fun remove(list: List<MyPlace>, id: String): List<MyPlace> = list.filterNot { it.id == id }

    fun home(list: List<MyPlace>): MyPlace? = list.firstOrNull { it.kind == PlaceKind.HOME }

    /** A charge or a parked car counts as "at Home" within this distance. */
    const val HOME_RADIUS_M = 200.0

    /**
     * Where the car is, seen from Home: true = at Home, false = away, null = Home not set or no
     * position (then everything works as before Home existed).
     */
    fun atHome(home: MyPlace?, lat: Double?, lon: Double?): Boolean? {
        if (home == null || lat == null || lon == null) return null
        return distanceM(home.lat, home.lon, lat, lon) <= HOME_RADIUS_M
    }

    /** The saved place a position belongs to: the nearest one within [HOME_RADIUS_M]. */
    fun near(list: List<MyPlace>, lat: Double, lon: Double): MyPlace? =
        list.minByOrNull { distanceM(it.lat, it.lon, lat, lon) }?.takeIf { distanceM(it.lat, it.lon, lat, lon) <= HOME_RADIUS_M }

    /** Great-circle distance in metres. */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Which price the app uses for a charge that has no own price. */
    enum class Source { HOME, AC_ROAD, DC }

    /** DC always uses the DC price; AC uses the home price at Home (or when Home is unknown), else the AC price on the road. */
    fun priceSource(dc: Boolean?, atHome: Boolean?): Source = when {
        dc == true -> Source.DC
        atHome == false -> Source.AC_ROAD
        else -> Source.HOME
    }
}
