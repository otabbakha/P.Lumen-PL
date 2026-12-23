package app.plumen.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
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

    suspend fun name(ctx: Context, lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        val key = key(lat, lon)
        mem[key]?.let { return@withContext it }
        val prefs = ctx.getSharedPreferences("places", Context.MODE_PRIVATE)
        prefs.getString(key, null)?.let { mem[key] = it; return@withContext it }
        lock.withLock {
            mem[key]?.let { return@withContext it }
            val wait = 1100 - (System.currentTimeMillis() - last)
            if (wait > 0) delay(wait)
            last = System.currentTimeMillis()
            val url = String.format(Locale.US, "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=17&lat=%.5f&lon=%.5f&accept-language=%s", lat, lon, Locale.getDefault().language)
            val req = okhttp3.Request.Builder().url(url).header("User-Agent", "P.Lumen/" + app.plumen.BuildConfig.VERSION_NAME + " (Android app)").build()
            val body = runCatching { app.plumen.api.Http.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null } }.getOrNull()
                ?: return@withContext null
            val a = runCatching { org.json.JSONObject(body).optJSONObject("address") }.getOrNull() ?: return@withContext null
            fun f(vararg k: String) = k.firstNotNullOfOrNull { a.optString(it).takeIf { v -> v.isNotBlank() } }
            val town = f("city", "town", "village", "municipality", "suburb", "county")
            val street = f("road", "pedestrian", "hamlet")
            val name = listOfNotNull(town, street).joinToString(", ").ifEmpty { null } ?: return@withContext null
            mem[key] = name
            prefs.edit().putString(key, name).apply()
            name
        }
    }
}

/** A place found by name: what to show, and where it is. */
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
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", "P.Lumen/" + app.plumen.BuildConfig.VERSION_NAME + " (Android app)").build()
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

    /** The typed text has a house number ("Example Street 1", "7 rue …"). */
    fun hasHouseNumber(query: String): Boolean = Regex("""(^|\s)\d{1,4}\s?[a-zA-Z]?(\s|,|$)""").containsMatchIn(query.trim())
}

/** Place name for a point, filled in once it is known (null while loading or without a position). */
@Composable
fun rememberPlace(lat: Double?, lon: Double?): State<String?> {
    val ctx = LocalContext.current
    return produceState<String?>(null, lat, lon) {
        value = if (lat != null && lon != null) Places.name(ctx, lat, lon) else null
    }
}
