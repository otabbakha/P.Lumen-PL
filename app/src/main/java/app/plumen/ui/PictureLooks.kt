package app.plumen.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import app.plumen.domain.PictureLook
import app.plumen.domain.PictureViews
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The looks of the car pictures, worked out once and again when the pictures were downloaded again. */
internal object PictureLooks {
    private var version = -1
    /** By address; filled on the main thread only. */
    private val known = mutableStateMapOf<String, PictureLook>()

    /** On their way: several places on a page ask for the same pictures. */
    private val busy = mutableSetOf<String>()

    fun of(url: String): PictureLook? = known[url]

    suspend fun load(ctx: Context, url: String, now: Int): Boolean {
        if (now != version) { known.clear(); version = now }
        if (url in known) return true
        if (!busy.add(url)) return false
        return try { read(ctx, url, now) } finally { busy -= url }
    }

    private suspend fun read(ctx: Context, url: String, now: Int): Boolean {
        val b = (coil.Coil.imageLoader(ctx).execute(carRequest(ctx, url, CAR_PX_SMALL).build()) as? SuccessResult)?.drawable?.toBitmap() ?: return false
        val look = withContext(Dispatchers.Default) { look(b) }
        if (now == version) known[url] = look
        return true
    }

    private fun look(b: Bitmap): PictureLook {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return PictureLook.of(px, b.width, b.height)
    }
}

/** The groups of [pictures], better known the more of them are loaded, and how many are loaded. */
@Composable
internal fun rememberViews(pictures: List<String>, selected: Int): Pair<PictureViews, Int> {
    val ctx = LocalContext.current
    val version = CarPictures.version.intValue
    LaunchedEffect(pictures, version) {
        pictures.forEach { url ->
            launch {
                // The server refuses at random: missing ones are tried again while they are in view.
                var wait = 10_000L
                while (!PictureLooks.load(ctx, url, version)) { kotlinx.coroutines.delay(wait); wait = (wait * 2).coerceAtMost(160_000) }
            }
        }
    }
    val looks = pictures.map { PictureLooks.of(it) }
    return remember(looks, selected) { PictureViews.of(looks, selected) } to looks.count { it != null }
}
