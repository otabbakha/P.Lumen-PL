package app.plumen.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import app.plumen.domain.MyPlaces
import app.plumen.export.PlaceAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Place names (town, street) for trip start and end points, from OpenStreetMap (Nominatim).
 * Results are kept on the phone so every point is looked up only once; lookups run one per
 * second as the service asks.
 */
object Places {
    private val mem = ConcurrentHashMap<String, String>()
    private val lock = Mutex()
    private var last = 0L

    private fun key(lat: Double, lon: Double) = String.format(Locale.US, "%.4f,%.4f", lat, lon)

    /** The name when it was already used since the app was opened. */
    fun known(lat: Double, lon: Double): String? = mem[key(lat, lon)]

    /** The name when it was ever looked up, without asking for it. */
    fun saved(ctx: Context, lat: Double, lon: Double): String? {
        val key = key(lat, lon)
        return mem[key] ?: ctx.getSharedPreferences("places", Context.MODE_PRIVATE).getString(key, null)?.also { mem[key] = it }
    }

    suspend fun name(ctx: Context, lat: Double, lon: Double): String? = (ask(ctx, lat, lon) as? PlaceAnswer.Name)?.name

    /** After "too many requests" the service is left alone until then. */
    @Volatile private var pauseUntil = 0L

    suspend fun ask(ctx: Context, lat: Double, lon: Double): PlaceAnswer = withContext(Dispatchers.IO) {
        saved(ctx, lat, lon)?.let { return@withContext PlaceAnswer.Name(it) }
        val key = key(lat, lon)
        lookUp(lat, lon, zoom = 17, known = { mem[key] }) { body ->
            parse(body)?.also {
                mem[key] = it
                ctx.getSharedPreferences("places", Context.MODE_PRIVATE).edit().putString(key, it).apply()
            }
        }
    }

    /** The town alone, for the rounded place of the phone. Unlike the places of the trips it is not kept. */
    suspend fun askTown(lat: Double, lon: Double): PlaceAnswer = withContext(Dispatchers.IO) { lookUp(lat, lon, zoom = 13, parse = ::parseTown) }

    /** The town of the nearest place on the phone, at most 1 km away. Nothing is asked. */
    suspend fun savedTown(ctx: Context, lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        townNear(ctx.getSharedPreferences("places", Context.MODE_PRIVATE).all, lat, lon)
    }

    /** [names] by "latitude,longitude". Only "Town, street": a name without a comma may be a street alone. */
    internal fun townNear(names: Map<String, *>, lat: Double, lon: Double): String? = names.mapNotNull { (key, name) ->
        val (la, lo) = key.split(",").mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 } ?: return@mapNotNull null
        val town = (name as? String)?.takeIf { ", " in it }?.substringBefore(",")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        town to MyPlaces.distanceM(la, lo, lat, lon)
    }.filter { it.second <= TOWN_NEAR_M }.minByOrNull { it.second }?.first

    /** One question per second, for everything that asks. [known]: somebody before in the line may have asked the same. */
    private suspend fun lookUp(lat: Double, lon: Double, zoom: Int, known: () -> String? = { null }, parse: (String) -> String?): PlaceAnswer =
        lock.withLock {
            known()?.let { return PlaceAnswer.Name(it) }
            val (body, no) = get(reverse(lat, lon, zoom))
            if (body == null) no else parse(body)?.let { PlaceAnswer.Name(it) } ?: PlaceAnswer.Nothing
        }

    private fun reverse(lat: Double, lon: Double, zoom: Int) = String.format(Locale.US, "reverse?format=jsonv2&zoom=%d&lat=%.5f&lon=%.5f", zoom, lat, lon)

    /** The answer, or why there is none. Only with the [lock]. */
    private suspend fun get(what: String): Pair<String?, PlaceAnswer> {
        if (System.currentTimeMillis() < pauseUntil) return null to PlaceAnswer.Refused
        val wait = 1100 - (System.currentTimeMillis() - last)
        if (wait > 0) delay(wait)
        last = System.currentTimeMillis()
        val req = okhttp3.Request.Builder().url("https://nominatim.openstreetmap.org/$what&accept-language=${Locale.getDefault().language}").header("User-Agent", app.plumen.api.Http.USER_AGENT).build()
        val (code, body) = runCatching { app.plumen.api.Http.client.newCall(req).execute().use { it.code to it.body?.string().orEmpty() } }.getOrNull()
            ?: return null to PlaceAnswer.Unreachable
        if (code == 429 || code == 403) { pauseUntil = System.currentTimeMillis() + PAUSE_MS; return null to PlaceAnswer.Refused }
        return if (code in 200..299) body to PlaceAnswer.Nothing else null to PlaceAnswer.Unreachable
    }

    @kotlinx.serialization.Serializable
    private data class Kept(val at: Long, val what: PlaceDetails)

    /** Address, hours and so on of a place the user tapped on the map; null when nobody answered. Hours change: the answer is kept for a week at most. */
    suspend fun details(ctx: Context, place: MapPlace): PlaceDetails? = withContext(Dispatchers.IO) {
        val store = ctx.getSharedPreferences("map_places", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val kept = store.all.mapValues { (_, v) -> runCatching { app.plumen.core.AppJson.decodeFromString(Kept.serializer(), v as String) }.getOrNull() }
        val old = kept.filterValues { it == null || now - it.at !in 0..WEEK_MS }.keys
        if (old.isNotEmpty()) store.edit().apply { old.forEach(::remove) }.apply()
        val key = place.id?.toString() ?: key(place.lat, place.lon)
        kept[key]?.takeIf { key !in old }?.let { return@withContext it.what }
        val found = lock.withLock {
            val ids = osmIds(place.id)
            val first = if (ids.isEmpty()) null else get("lookup?format=jsonv2&extratags=1&osm_ids=" + ids.joinToString(",")).let { (body, _) -> body ?: return@withContext null }
            // The number did not lead to it: what is there, if it has the same name.
            first?.let { parseDetails(it, place) } ?: get(reverse(place.lat, place.lon, 18) + "&layer=poi&extratags=1").let { (body, _) -> parseDetails(body ?: return@withContext null, place) ?: PlaceDetails() }
        }
        store.edit().putString(key, app.plumen.core.AppJson.encodeToString(Kept.serializer(), Kept(now, found))).apply()
        found
    }

    /** The map numbers a place with ten times its number in OpenStreetMap plus a digit for what it is there; what a 1 means depends on who made the map. */
    internal fun osmIds(id: Long?): List<String> = if (id == null || id < 10) emptyList() else when (id % 10) {
        0L -> listOf("N"); 1L -> listOf("N", "W"); 2L -> listOf("W"); 3L, 4L -> listOf("R"); else -> emptyList()
    }.map { it + id / 10 }

    /** The one of the answers that is [place]: near it and with its name. */
    internal fun parseDetails(body: String, place: MapPlace): PlaceDetails? = runCatching {
        val all = if (body.trimStart().startsWith("[")) org.json.JSONArray(body).let { a -> (0 until a.length()).map(a::getJSONObject) } else listOf(org.json.JSONObject(body))
        val one = all.firstOrNull { o ->
            MyPlaces.distanceM(o.optDouble("lat"), o.optDouble("lon"), place.lat, place.lon) < SAME_M && (place.name == null || o.optString("name").trim().equals(place.name.trim(), ignoreCase = true))
        } ?: return null
        val street = one.optJSONObject("address")?.let { a -> a.first("road", "pedestrian", "square")?.let { r -> listOfNotNull(r, a.first("house_number")).joinToString(" ") } }
        val tags = one.optJSONObject("extratags") ?: org.json.JSONObject()
        PlaceDetails(
            street, tags.first("opening_hours"), tags.first("phone", "contact:phone")?.substringBefore(';')?.trim(),
            tags.first("website", "contact:website", "url")?.substringBefore(';')?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
        )
    }.getOrNull()

    private const val WEEK_MS = 7 * 86_400_000L
    private const val SAME_M = 300.0

    private const val PAUSE_MS = 10 * 60_000L
    private const val TOWN_NEAR_M = 1000.0

    /** The first of these parts of the address that is there. */
    private fun org.json.JSONObject.first(vararg k: String) = k.firstNotNullOfOrNull { optString(it).takeIf { v -> v.isNotBlank() } }
    private fun address(body: String) = runCatching { org.json.JSONObject(body).optJSONObject("address") }.getOrNull()

    internal fun parseTown(body: String): String? = address(body)?.first("city", "town", "village", "municipality")

    /** "Town, street" from the answer. */
    private fun parse(body: String): String? {
        val a = address(body) ?: return null
        val town = a.first("city", "town", "village", "municipality", "suburb", "county")
        val street = a.first("road", "pedestrian", "hamlet")
        return listOfNotNull(town, street).joinToString(", ").ifEmpty { null }
    }
}

/** A place found by name: what to show, and where it is. */
@kotlinx.serialization.Serializable
data class Found(
    val name: String, val detail: String, val lat: Double, val lon: Double,
    /** A whole street (no house); with a house number typed, the search fell back to the street. */
    val streetOnly: Boolean = false,
)

/**
 * Destination suggestions while typing, from Photon by komoot (OpenStreetMap data, made for
 * search-as-you-type; Nominatim does not allow that). Places near [nearLat]/[nearLon] come first.
 */
object PlaceSearch {
    suspend fun find(query: String, nearLat: Double?, nearLon: Double?): List<Found> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 3) return@withContext emptyList()
        val lang = Locale.getDefault().language.takeIf { it in setOf("de", "en", "fr") } ?: "default"
        val near = if (nearLat != null && nearLon != null) String.format(Locale.US, "&lat=%.3f&lon=%.3f", nearLat, nearLon) else ""
        val url = "https://photon.komoot.io/api/?limit=6&lang=$lang&q=" + java.net.URLEncoder.encode(q, "UTF-8") + near
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", app.plumen.api.Http.USER_AGENT).build()
        val body = app.plumen.api.Http.client.newCall(req).execute().use {
            if (!it.isSuccessful) throw java.io.IOException("Photon HTTP ${it.code}")
            it.body?.string().orEmpty()
        }
        parsePhoton(body)
    }

    /** "Example Street 1" with "12345 Exampletown, Country" below; coordinates from the point. */
    fun parsePhoton(json: String): List<Found> {
        val arr = org.json.JSONObject(json).optJSONArray("features") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val f = arr.getJSONObject(i)
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val pr = f.optJSONObject("properties") ?: return@mapNotNull null
            fun v(k: String) = pr.optString(k).takeIf { it.isNotBlank() }
            val street = v("street")?.let { st -> v("housenumber")?.let { "$st $it" } ?: st }
            val name = v("name") ?: street ?: return@mapNotNull null
            val place = listOfNotNull(v("postcode")?.let { pc -> v("city")?.let { "$pc $it" } ?: pc } ?: v("city"), v("country"))
            val detail = (listOfNotNull(street.takeIf { v("name") != null && it != name }) + place).joinToString(", ")
            Found(name, detail, c.getDouble(1), c.getDouble(0), streetOnly = v("type") == "street")
        }.distinctBy { "${it.name}|${it.detail}" }
    }

    private val HOUSE_NUMBER = Regex("""(^|\s)\d{1,4}\s?[a-zA-Z]?(\s|,|$)""")

    /** The typed text has a house number ("Example Street 1", "7 rue …"). */
    fun hasHouseNumber(query: String): Boolean = HOUSE_NUMBER.containsMatchIn(query.trim())
}

/** Place name for a point, filled in once it is known (null while loading or without a position). */
@Composable
fun rememberPlace(lat: Double?, lon: Double?): State<String?> {
    val ctx = LocalContext.current
    return produceState<String?>(null, lat, lon) {
        value = if (lat != null && lon != null) Places.name(ctx, lat, lon) else null
    }
}
