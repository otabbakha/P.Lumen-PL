package app.plumen.navi

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.validation.HostValidator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.core.LogText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Entry point of the navigation for Android Auto. Only the real Android Auto host may connect. */
class NaviCarService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()

    override fun onCreateSession(): Session = NaviSession(this)

    /** While somebody is guided, the phone has to keep the position coming, also when its screen is off. */
    internal fun guiding(on: Boolean) {
        if (!on) { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); return }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.navi_service), NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_n_straight).setContentTitle(getString(R.string.navi_service))
            .setOngoing(true).setCategory(NotificationCompat.CATEGORY_NAVIGATION).build()
        // Android may refuse it; the position then lasts as long as the car shows the app.
        runCatching { ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }
    }

    private companion object { const val CHANNEL = "navi" }
}

internal class NaviSession(private val service: NaviCarService) : Session() {
    private val navi by lazy { Navigator.of(carContext) }
    private val surface by lazy { CarSurface(carContext, carContext.isDarkMode) }
    private var guided = false
    /** The test without driving that the car display can ask for. */
    private var auto = false

    override fun onCreateScreen(intent: Intent): Screen {
        val c = carContext
        val repo = (c.applicationContext as PLumenApp).repository
        val manager = c.getCarService(NavigationManager::class.java)
        c.getCarService(AppManager::class.java).setSurfaceCallback(surface)
        manager.setNavigationManagerCallback(object : NavigationManagerCallback {
            // Another app guides now.
            override fun onStopNavigation() = navi.end()
            override fun onAutoDriveEnabled() { auto = true }
        })
        navi.show()
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = surface.visible(true)
            override fun onStop(owner: LifecycleOwner) = surface.visible(false)
            override fun onDestroy(owner: LifecycleOwner) {
                if (guided) { manager.navigationEnded(); service.guiding(false) }
                manager.clearNavigationManagerCallback()
                surface.destroy()
                navi.end()
                navi.hide()
            }
        })
        lifecycleScope.launch {
            while (true) {
                // Only what the car has reported, seldom, and never while nobody looks: the usual P.Lumen asks the same service.
                val seen = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || navi.state.value.driving
                val age = repo.status.value?.let { System.currentTimeMillis() / 1000 - it.fetchedAt }
                if (seen && (age == null || age !in 0 until EVERY_SEC - 5)) withContext(Dispatchers.IO) { runCatching { repo.refresh(why = LogText.CAR, withTrips = false, statusOnly = true) } }
                delay(if (seen) EVERY_SEC * 1000 else 10_000)
            }
        }
        lifecycleScope.launch { navi.state.collect { surface.show(it) } }
        lifecycleScope.launch {
            navi.state.map { it.driving }.distinctUntilChanged().collect { on ->
                if (on == guided) return@collect
                guided = on
                if (on) manager.navigationStarted() else manager.navigationEnded()
                service.guiding(on && !navi.state.value.played)
            }
        }
        lifecycleScope.launch {
            var last: Any? = null
            navi.state.collect { s ->
                if (!guided || !s.driving) { last = null; return@collect }
                // The display behind the steering wheel gets a new text only when there is one.
                val what = Signs.what(s)
                if (what != last) { last = what; Signs.trip(c, s)?.let { t -> runCatching { manager.updateTrip(t) } } }
            }
        }
        return NaviScreen(c, surface) { auto }
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        surface.dark(carContext.isDarkMode)
        runCatching { carContext.getCarService(ScreenManager::class.java).top.invalidate() }
    }

    private companion object { const val EVERY_SEC = 120L }
}

/** The map on the surface the car display lends: a display of its own with the same view as on the phone. */
internal class CarSurface(private val c: Context, private var dark: Boolean) : SurfaceCallback {
    private var display: VirtualDisplay? = null
    private var page: Presentation? = null
    private var view: CarMapView? = null
    private var seen = false
    private var room: Rect? = null
    private var state = NaviState()

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        container.surface?.let { on(it, container.width, container.height, container.dpi) }
    }

    fun on(s: Surface, width: Int, height: Int, dpi: Int) {
        close()
        if (width <= 0 || height <= 0) return
        display = c.getSystemService(DisplayManager::class.java).createVirtualDisplay("navi", width, height, dpi, s, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        open()
    }

    private fun open() {
        val d = display?.display ?: return
        val p = Presentation(c, d, R.style.Theme_PLumen)
        val v = CarMapView(p.context, dark)
        p.setContentView(v)
        p.show()
        page = p; view = v
        v.room(room); v.show(state)
        if (seen) v.start()
    }

    private fun closePage() { view?.destroy(); view = null; page?.dismiss(); page = null }
    private fun close() { closePage(); display?.release(); display = null }

    override fun onSurfaceDestroyed(container: SurfaceContainer) = close()
    override fun onVisibleAreaChanged(area: Rect) { room = Rect(area); view?.room(room) }
    override fun onScroll(distanceX: Float, distanceY: Float) { view?.push(distanceX, distanceY) }
    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) { view?.pinch(scaleFactor) }

    fun visible(on: Boolean) { seen = on; if (on) view?.start() else view?.stop() }
    fun show(s: NaviState) { state = s; view?.show(s) }
    fun dark(on: Boolean) { if (on != dark) { dark = on; closePage(); open() } }
    fun destroy() = close()

    fun nearer(by: Double) { view?.nearer(by) }
    fun center() { view?.center() }
    fun overview() { view?.let { if (it.follows) it.overview() else it.center() } }
}
