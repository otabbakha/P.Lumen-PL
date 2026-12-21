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

    suspend fun name(ctx: Context, lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        val key = String.format(Locale.US, "%.4f,%.4f", lat, lon)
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
data class Found(val name: String, val detail: String, val lat: Double, val lon: Double)

/** Places by name (destination search), from OpenStreetMap (Nominatim), one request per second at most. */
object PlaceSearch {
    private val lock = Mutex()
    private var last = 0L

    suspend fun find(query: String, nearLat: Double?, nearLon: Double?): List<Found> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 3) return@withContext emptyList()
        lock.withLock {
            val wait = 1100 - (System.currentTimeMillis() - last)
            if (wait > 0) delay(wait)
            last = System.currentTimeMillis()
            val near = if (nearLat != null && nearLon != null)
                String.format(Locale.US, "&viewbox=%.3f,%.3f,%.3f,%.3f", nearLon - 2, nearLat + 2, nearLon + 2, nearLat - 2) else ""
            val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=6&addressdetails=1&q=" +
                java.net.URLEncoder.encode(q, "UTF-8") + near + "&accept-language=" + Locale.getDefault().language
            val req = okhttp3.Request.Builder().url(url).header("User-Agent", "P.Lumen/" + app.plumen.BuildConfig.VERSION_NAME + " (Android app)").build()
            val body = runCatching { app.plumen.api.Http.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null } }.getOrNull()
                ?: return@withContext emptyList()
            runCatching {
                val arr = org.json.JSONArray(body)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.getJSONObject(i)
                    val full = o.optString("display_name")
                    val name = o.optString("name").ifBlank { full.substringBefore(",") }
                    val detail = full.split(",").map { it.trim() }.filter { it.isNotEmpty() && it != name }.take(3).joinToString(", ")
                    Found(name, detail, o.optString("lat").toDoubleOrNull() ?: return@mapNotNull null, o.optString("lon").toDoubleOrNull() ?: return@mapNotNull null)
                }
            }.getOrDefault(emptyList())
        }
    }
}

/** Place name for a point, filled in once it is known (null while loading or without a position). */
@Composable
fun rememberPlace(lat: Double?, lon: Double?): State<String?> {
    val ctx = LocalContext.current
    return produceState<String?>(null, lat, lon) {
        value = if (lat != null && lon != null) Places.name(ctx, lat, lon) else null
    }
}
