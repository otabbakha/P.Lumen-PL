package app.plumen.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Marks a request for a sharp picture, see [PictureRetry]. */
internal object Sharp

/**
 * The same picture from the official server in three times the size, null for pictures from elsewhere.
 * It is an address of its own: the small picture stays stored under [carPictureUrl].
 */
fun sharpPictureUrl(url: String, lowRam: Boolean = false): String? {
    val small = carPictureUrl(url)
    if (!small.contains("V3DImage", ignoreCase = true) || '?' !in small) return null
    val rest = small.substringAfter('?').split('&').filter { it.substringBefore('=').lowercase() !in setOf("width", "height", "ratio", "format") }
    val size = if (lowRam) listOf("width=1200", "height=720") else listOf("width=1800", "height=1080")
    return small.substringBefore('?') + "?" + (rest + size + "format=png").joinToString("&")
}

/**
 * The sharp pictures of the large views. They come after the small one, which stays when they do not:
 * not every brand's server has them, and one that answers at random is asked for them once a day at most.
 */
object SharpPictures {
    private const val DAY = 24 * 3600_000L
    /** One after the other, so that they do not hold up the small pictures. */
    private val one = Mutex()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sharp_pictures", Context.MODE_PRIVATE)
    /** The address itself can hold the VIN. */
    private fun key(address: String) = java.security.MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    private fun wait(ctx: Context, address: String, ms: Long) = prefs(ctx).edit().putLong(key(address), Pictures.clock() + ms).apply()

    /** The server itself said no; without a connection it is simply tried again the next time. */
    private fun refused(r: ErrorResult) = r.throwable is coil.network.HttpException

    fun address(ctx: Context, url: String): String? =
        sharpPictureUrl(url, ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true)

    /** Usable only when it is clearly larger and shows the car in the same frame: the marked flap and wheels have to fit. */
    internal fun fits(small: Bitmap, sharp: Bitmap): Boolean =
        sharp.width >= small.width * 1.5 && abs(sharp.width.toDouble() / sharp.height / (small.width.toDouble() / small.height) - 1) <= 0.01

    /** The sharp picture for [small], from the phone or once from the server; null = stay with the small one. */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun load(ctx: Context, url: String, small: Bitmap): Bitmap? = one.withLock {
        val address = address(ctx, url) ?: return null
        val loader = coil.Coil.imageLoader(ctx)
        val stored = withContext(Dispatchers.IO) { loader.diskCache?.openSnapshot(address)?.use { true } == true }
        if (!stored && Pictures.clock() < prefs(ctx).getLong(key(address), 0)) return null
        when (val r = loader.execute(carRequest(ctx, address).tag(Sharp::class.java, Sharp).build())) {
            is ErrorResult -> { if (!stored && refused(r)) wait(ctx, address, DAY); null }
            is SuccessResult -> {
                val sharp = (r.drawable as? BitmapDrawable)?.bitmap
                if (sharp != null && withContext(Dispatchers.Default) { fits(small, sharp) }) sharp
                else {
                    withContext(Dispatchers.IO) { loader.diskCache?.remove(address) }
                    wait(ctx, address, 7 * DAY)
                    null
                }
            }
        }
    }

    /** Asks for the picture again, whatever was answered before; a stored one stays until the new one is here. */
    suspend fun renew(ctx: Context, url: String): Boolean = one.withLock {
        val address = address(ctx, url) ?: return false
        prefs(ctx).edit().remove(key(address)).apply()
        val r = coil.Coil.imageLoader(ctx).execute(
            coil.request.ImageRequest.Builder(ctx).data(address).size(64).tag(Sharp::class.java, Sharp)
                .diskCachePolicy(CachePolicy.WRITE_ONLY).memoryCachePolicy(CachePolicy.DISABLED).build(),
        )
        if (r is ErrorResult && refused(r)) wait(ctx, address, DAY)
        r is SuccessResult
    }
}
