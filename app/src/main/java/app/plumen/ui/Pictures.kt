package app.plumen.ui

import android.content.Context
import coil.ImageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.io.File

/** Loads the car pictures and the logo suggestions. */
object Pictures {
    /** Why pictures could not be loaded, per server, for the problem report. */
    private val errors = java.util.concurrent.ConcurrentHashMap<String, String>()
    internal val retry = PictureRetry { clock() }
    /** Replaced in tests. */
    @Volatile internal var clock: () -> Long = System::currentTimeMillis
    private val client by lazy { app.plumen.api.Http.client.newBuilder().readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).addInterceptor(retry).build() }

    /** How often the picture server was asked since the app started, for the problem report. */
    fun asked(): String? = retry.summary()
    fun errorLines(): List<String> = errors.map { (host, why) -> "$host: $why" }.sorted()

    /**
     * A picture that was stored once is shown again without asking its server, so the car does not
     * vanish when the server refuses or there is no network. Only the button in the picture sheet
     * asks for new ones, and only an answer that worked replaces the stored one.
     */
    fun loader(ctx: Context): ImageLoader = ImageLoader.Builder(ctx)
        .okHttpClient { client }
        .respectCacheHeaders(false)
        .diskCache { coil.disk.DiskCache.Builder().directory(folder(ctx)).maxSizeBytes(MAX_BYTES).build() }
        .eventListener(object : coil.EventListener {
            private fun host(r: ImageRequest) = runCatching { android.net.Uri.parse(r.data.toString()).host }.getOrNull()
            override fun onError(request: ImageRequest, result: ErrorResult) {
                errors[host(request) ?: return] = reason(result.throwable)
            }
            // Only an answer from the server settles its error, not a picture that was stored before.
            override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                if (result.dataSource == coil.decode.DataSource.NETWORK) errors.remove(host(request) ?: return)
            }
        })
        .build()

    private const val MAX_BYTES = 64L * 1024 * 1024

    /**
     * Where the pictures are kept: with the app's own files, as Android may empty the cache folder at
     * any time and the picture server may not deliver them again. Moves the ones of older versions over.
     */
    internal fun folder(ctx: Context): File {
        val kept = File(ctx.filesDir, "pictures")
        val old = File(ctx.cacheDir, "image_cache")
        // If moving fails, the old folder stays in use rather than starting empty.
        return if (kept.exists() || !old.exists() || old.renameTo(kept)) kept else old
    }

    /** Never the message as it is: it can hold the address of the picture. */
    fun reason(e: Throwable): String =
        if (e is coil.network.HttpException) "HTTP ${e.response.code}"
        else if (e is app.plumen.api.ApiException && e.code > 0) e.short
        else e.javaClass.simpleName + (e.cause?.let { " / " + it.javaClass.simpleName } ?: "")

    /** Wikimedia refuses requests that do not name the app. */
    fun logoRequest(ctx: Context, url: String): ImageRequest =
        ImageRequest.Builder(ctx).data(url).addHeader("User-Agent", USER_AGENT).crossfade(true).build()

    const val USER_AGENT = "P.Lumen Android app"

    /** Asks once for a large picture and says what came back. Nothing of it is stored or shown. */
    fun tryLarge(url: String): String = runCatching {
        client.newCall(okhttp3.Request.Builder().url("$url&width=1920&ratio=1").build()).execute().use { r ->
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            r.body?.byteStream()?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            "HTTP ${r.code}" + if (o.outWidth > 0) " · ${o.outWidth}×${o.outHeight}" else " · no picture"
        }
    }.getOrElse { reason(it) }
}
