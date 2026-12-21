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

/** Place name for a point, filled in once it is known (null while loading or without a position). */
@Composable
fun rememberPlace(lat: Double?, lon: Double?): State<String?> {
    val ctx = LocalContext.current
    return produceState<String?>(null, lat, lon) {
        value = if (lat != null && lon != null) Places.name(ctx, lat, lon) else null
    }
}
