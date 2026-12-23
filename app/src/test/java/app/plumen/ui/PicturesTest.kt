package app.plumen.ui

import android.content.Context
import android.graphics.Bitmap
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress

/** The app's own loader against a small server on this machine. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class PicturesTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    @Volatile private var refuse = false
    @Volatile private var agent: String? = null
    private lateinit var server: HttpServer
    private val url get() = "http://127.0.0.1:${server.address.port}/V3DImage.ashx?view=1"

    @Before fun start() {
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(60, 36, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                agent = x.requestHeaders.getFirst("User-Agent")
                if (refuse) x.sendResponseHeaders(404, -1) else {
                    x.responseHeaders.add("Content-Type", "image/png")
                    x.responseHeaders.add("Cache-Control", "max-age=0, must-revalidate")
                    x.sendResponseHeaders(200, png.size.toLong())
                    x.responseBody.write(png)
                }
                x.close()
            }
            start()
        }
    }

    @After fun stop() = server.stop(0)

    private fun request(fresh: Boolean = false) = ImageRequest.Builder(ctx).data(carPictureUrl(url)).allowHardware(false).size(64)
        .memoryCachePolicy(CachePolicy.DISABLED)
        .diskCachePolicy(if (fresh) CachePolicy.WRITE_ONLY else CachePolicy.ENABLED).build()

    @Test fun aStoredPictureStaysWhenTheServerRefuses() = runBlocking {
        val loader = Pictures.loader(ctx)
        val first = loader.execute(request())
        assertTrue((first as? ErrorResult)?.throwable.toString(), first is SuccessResult)
        refuse = true
        // The download button fails and says why ...
        assertTrue(loader.execute(request(fresh = true)) is ErrorResult)
        assertTrue(Pictures.errorLines().toString(), "127.0.0.1: HTTP 404" in Pictures.errorLines())
        // ... and the stored picture is still shown, also when it is older than the server allows.
        assertTrue(loader.execute(request()) is SuccessResult)
    }

    @Test fun logosNameTheApp() = runBlocking {
        assertTrue(Pictures.loader(ctx).execute(Pictures.logoRequest(ctx, url)) is SuccessResult)
        assertEquals(Pictures.USER_AGENT, agent)
    }

    @Test fun theAddressOfStoredPicturesDoesNotChange() {
        assertEquals("https://visuel3d.example/V3DImage.ashx?client=x&view=1&format=png", carPictureUrl("https://visuel3d.example/V3DImage.ashx?client=x&amp;format=jpg&view=1"))
    }
}
