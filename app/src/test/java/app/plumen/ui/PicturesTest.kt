package app.plumen.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import coil.ImageLoader
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** The app's own loader against a small server on this machine. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class PicturesTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    @Volatile private var refuse = false
    /** The connection breaks off before any answer. */
    @Volatile private var offline = false
    @Volatile private var agent: String? = null
    /** Refuses this many addresses, and like the real server gives each address the same answer for good. */
    @Volatile private var moody = 0
    private val remembered = mutableMapOf<String, Boolean>()
    /** Width and height of a sharp picture; null = the server has none. */
    @Volatile private var sharp: Pair<Int, Int>? = 180 to 108
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
    private lateinit var server: ServerSocket
    private val url get() = "http://127.0.0.1:${server.localPort}/V3DImage.ashx?view=1"

    @Before fun start() {
        Pictures.retry.reset(); Pictures.retry.pauseMs = 0; Pictures.clock = System::currentTimeMillis
        fun png(w: Int, h: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { c ->
                    if (offline) return@use
                    val head = c.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine()?.takeIf(String::isNotEmpty) }.toList() }
                    agent = head.firstOrNull { it.startsWith("User-Agent:", ignoreCase = true) }?.substringAfter(':')?.trim()
                    val out = c.getOutputStream()
                    val path = head.first().split(' ')[1].also { asked += it }
                    val no = remembered.getOrPut(path) { moody > 0 && moody-- > 0 }
                    val large = "width=1800" in path
                    val png = if (large) sharp?.let { (w, h) -> png(w, h) } ?: ByteArray(0) else png(60, 36)
                    if (refuse || no || (large && sharp == null)) out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    else {
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nCache-Control: max-age=0, must-revalidate\r\nContent-Length: ${png.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(png)
                    }
                    out.flush()
                }
            }
        }
    }

    @After fun stop() = server.close()

    private fun request(fresh: Boolean = false) = ImageRequest.Builder(ctx).data(carPictureUrl(url)).allowHardware(false).size(64)
        .memoryCachePolicy(CachePolicy.DISABLED)
        .diskCachePolicy(if (fresh) CachePolicy.WRITE_ONLY else CachePolicy.ENABLED).build()

    /** Coil hands its result back on the main thread, which is this one: keep it running meanwhile. */
    private fun ImageLoader.load(r: ImageRequest): ImageResult = wait { execute(r) }

    @Test fun aStoredPictureStaysWhenTheServerRefuses() {
        val loader = Pictures.loader(ctx)
        val first = loader.load(request())
        assertTrue((first as? ErrorResult)?.throwable.toString(), first is SuccessResult)
        refuse = true
        // The download button fails and says why ...
        assertTrue(loader.load(request(fresh = true)) is ErrorResult)
        assertTrue(Pictures.errorLines().toString(), "127.0.0.1: HTTP 404" in Pictures.errorLines())
        // ... and the stored picture is still shown, also when it is older than the server allows.
        assertTrue(loader.load(request()) is SuccessResult)
        // That answers nothing about the server, a good download does.
        assertTrue("127.0.0.1: HTTP 404" in Pictures.errorLines())
        refuse = false
        assertTrue(loader.load(request(fresh = true)) is SuccessResult)
        assertTrue(Pictures.errorLines().none { it.startsWith("127.0.0.1") })
    }

    @Test fun asksUnderNewAddressesUntilThePictureComes() {
        moody = 6
        val loader = Pictures.loader(ctx)
        assertTrue(loader.load(request()) is SuccessResult)
        assertEquals(7, asked.size)
        assertEquals(7, asked.toSet().size)
        assertEquals("/V3DImage.ashx?view=1&format=png", asked.first())
        assertTrue(asked.drop(1).all { it.startsWith(asked.first() + "&Inc=") })
        assertEquals("7 asked · 6 refused", Pictures.asked())
        // Stored under the address without the number, so nothing is asked the next time ...
        assertTrue(loader.load(request()) is SuccessResult)
        assertEquals(7, asked.size)
        // ... and a new download starts with the address that worked.
        assertTrue(loader.load(request(fresh = true)) is SuccessResult)
        assertEquals(asked[6], asked[7])
    }

    @Test fun stopsAskingAServerThatIsDown() {
        refuse = true
        val loader = Pictures.loader(ctx)
        repeat(4) { assertTrue(loader.load(request()) is ErrorResult) }
        assertEquals(PictureRetry.DOWN_AFTER, asked.size)
        loader.load(request())
        assertEquals(PictureRetry.DOWN_AFTER + 1, asked.size)
        // After the break it is asked in full again, also when it was tried in between.
        val later = System.currentTimeMillis() + PictureRetry.DOWN_MS
        Pictures.clock = { later }
        loader.load(request())
        assertEquals(PictureRetry.DOWN_AFTER + 1 + PictureRetry.TRIES, asked.size)
    }

    @Test fun theFirstTryAfterAFailureCanBringThePicture() {
        // Delivers again after 80 refusals, but the refused addresses stay refused.
        moody = PictureRetry.DOWN_AFTER
        val loader = Pictures.loader(ctx)
        repeat(4) { assertTrue(loader.load(request()) is ErrorResult) }
        assertTrue(loader.load(request()) is SuccessResult)
        assertEquals(PictureRetry.DOWN_AFTER + 1, asked.size)
    }

    @Test fun picturesOfOlderVersionsMoveOutOfTheCache() {
        // As versions before this one did it: Coil's own folder in the cache.
        val before = ImageLoader.Builder(ctx).build()
        assertTrue(before.load(request()) is SuccessResult)
        before.diskCache!!.directory.let { assertEquals(File(ctx.cacheDir, "image_cache").path, it.toString()) }
        before.shutdown()
        refuse = true
        assertTrue(Pictures.loader(ctx).load(request()) is SuccessResult)
        assertTrue(File(ctx.filesDir, "pictures").isDirectory)
        assertFalse(File(ctx.cacheDir, "image_cache").exists())
    }

    private fun <T> wait(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.IO).async { block() }
        val end = System.currentTimeMillis() + 20_000
        while (!job.isCompleted) {
            check(System.currentTimeMillis() < end) { "no result in 20 s" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return runBlocking { job.await() }
    }
    private val small get() = Bitmap.createBitmap(60, 36, Bitmap.Config.ARGB_8888)
    private fun sharpAsked() = asked.count { "width=1800" in it }

    @Test fun theSharpPictureIsAnAddressOfItsOwn() {
        val u = "https://visuel3d.example/V3DImage.ashx?client=x&amp;Width=600&height=360&ratio=1&format=jpg&view=1"
        val sharp = "https://visuel3d.example/V3DImage.ashx?client=x&view=1&width=1800&height=1080&format=png"
        assertEquals(sharp, sharpPictureUrl(u))
        assertEquals(sharp, carPictureUrl(sharp))
        assertEquals(sharp.replace("1800", "1200").replace("1080", "720"), sharpPictureUrl(u, lowRam = true))
        assertEquals(null, sharpPictureUrl("https://example.org/car.png?view=1"))
    }

    @Test fun aSharpPictureIsLoadedOnceAndKept() {
        coil.Coil.setImageLoader(Pictures.loader(ctx))
        assertEquals(180, wait { SharpPictures.load(ctx, url, small) }?.width)
        assertEquals(1, sharpAsked())
        refuse = true
        assertEquals(180, wait { SharpPictures.load(ctx, url, small) }?.width)
        // The button could not get a new one: the stored one stays.
        assertFalse(wait { SharpPictures.renew(ctx, url) })
        assertEquals(180, wait { SharpPictures.load(ctx, url, small) }?.width)
    }

    @Test fun withoutASharpPictureTheSmallOneStaysAndTheServerIsLeftAlone() {
        coil.Coil.setImageLoader(Pictures.loader(ctx))
        sharp = null
        assertEquals(null, wait { SharpPictures.load(ctx, url, small) })
        assertEquals(PictureRetry.TRIES, sharpAsked())
        assertEquals(null, wait { SharpPictures.load(ctx, url, small) })
        assertEquals(PictureRetry.TRIES, sharpAsked())
        // The small pictures do not notice.
        assertFalse(Pictures.retry.refusing())
        assertTrue(coil.Coil.imageLoader(ctx).load(request()) is SuccessResult)
        // The next day it is asked again.
        val later = System.currentTimeMillis() + 25 * 3600_000L
        Pictures.clock = { later }
        sharp = 180 to 108
        assertEquals(180, wait { SharpPictures.load(ctx, url, small) }?.width)
    }

    @Test fun withoutAConnectionItIsTriedAgainTheNextTime() {
        coil.Coil.setImageLoader(Pictures.loader(ctx))
        offline = true
        assertEquals(null, wait { SharpPictures.load(ctx, url, small) })
        assertFalse(wait { SharpPictures.renew(ctx, url) })
        assertEquals(0, sharpAsked())
        offline = false
        assertEquals(180, wait { SharpPictures.load(ctx, url, small) }?.width)
    }

    @Test fun aPictureWithAnotherFrameIsNotUsed() {
        coil.Coil.setImageLoader(Pictures.loader(ctx))
        sharp = 180 to 100
        assertEquals(null, wait { SharpPictures.load(ctx, url, small) })
        assertEquals(1, sharpAsked())
        val later = System.currentTimeMillis() + 25 * 3600_000L
        Pictures.clock = { later }
        assertEquals(null, wait { SharpPictures.load(ctx, url, small) })
        assertEquals(1, sharpAsked())
        assertFalse(SharpPictures.fits(small, Bitmap.createBitmap(80, 48, Bitmap.Config.ARGB_8888)))
    }

    @Test fun logosNameTheApp() {
        assertTrue(Pictures.loader(ctx).load(Pictures.logoRequest(ctx, url)) is SuccessResult)
        assertEquals(Pictures.USER_AGENT, agent)
    }

    @Test fun theAddressOfStoredPicturesDoesNotChange() {
        assertEquals("https://visuel3d.example/V3DImage.ashx?client=x&view=1&format=png", carPictureUrl("https://visuel3d.example/V3DImage.ashx?client=x&amp;format=jpg&view=1"))
    }

    /** The map library asks for the phone's position; the app only for the approximate one (weather at "My location"), never for the exact one or in the background. */
    @Test fun theAppOnlyAsksForTheApproximateLocation() {
        val asked = ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertTrue(android.Manifest.permission.INTERNET in asked)
        assertEquals(listOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), asked.filter { "LOCATION" in it || "WIFI" in it })
    }
}
