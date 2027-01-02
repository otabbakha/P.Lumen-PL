package app.plumen

import app.plumen.domain.VehicleStatus
import android.app.Application
import app.plumen.api.Http
import app.plumen.api.StellantisApi
import app.plumen.api.StellantisAuth
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import app.plumen.db.AppDatabase
import app.plumen.remote.RemoteControl
import app.plumen.sync.Notifier
import app.plumen.sync.Repository
import app.plumen.sync.Scheduler
import app.plumen.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PLumenApp : Application(), coil.ImageLoaderFactory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var repository: Repository
        private set
    lateinit var store: SecureStore
        private set
    val updater by lazy { Updater(Http.client) }
    val playUpdate by lazy { app.plumen.update.PlayUpdate(this, BuildConfig.VERSION_NAME) }
    val backup by lazy { app.plumen.data.Backup(this, repository.db, repository.settings) }

    override fun newImageLoader() = app.plumen.ui.Pictures.loader(this)

    override fun onCreate() {
        super.onCreate()
        app.plumen.core.AppLog.init(this)
        app.plumen.core.CrashLog.install(this)
        val settings = Settings(this)
        if (app.plumen.core.HouseGuard.brokeDown(this)) settings.update { it.copy(ownHouses = false) }
        store = SecureStore(this)
        val auth = StellantisAuth(settings, store)
        val api = StellantisApi(auth)
        val remote = RemoteControl(auth, api, store, Http.client)
        repository = Repository(this, settings, store, AppDatabase.create(this), auth, api, remote)
        Notifier.createChannels(this)
        Scheduler.schedulePolling(this)
        Scheduler.scheduleUpdates(this, settings.value.autoUpdate)
        Scheduler.scheduleBackup(this, backup.auto)
        appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            var last = ""
            while (true) {
                kotlinx.coroutines.delay(400)
                val v = tmpProp("debug.plumen.car"); if (v == last || v.isEmpty()) continue
                last = v
                val (_, st, soc) = v.split(":")
                val now = System.currentTimeMillis() / 1000
                val base = repository._status.value ?: VehicleStatus(fetchedAt = now, rangeElectricKm = 200.0, energyCapacityKwh = 46.0)
                repository._status.value = base.copy(fetchedAt = now, updatedAt = now, reportedAt = now, soc = soc.toDoubleOrNull(), charging = st == "charge", plugged = st == "charge", chargingMode = if (st == "charge") "Quick" else "No",
                    moving = st == "drive", movingAt = if (st == "drive") now else null, ignition = if (st == "drive") "StartUp" else "Stop", ignitionOn = st == "drive", remainingChargeSec = if (st == "charge") 1800 else null)
                android.util.Log.i("TMPW", "set $v")
                app.plumen.widget.Widgets.updateAll(this@PLumenApp)
            }
        }
        appScope.launch { runCatching { app.plumen.ui.screens.RouteStore(this@PLumenApp).expire(System.currentTimeMillis()) }; repository.load() }
    }
}

fun tmpProp(k: String) = Runtime.getRuntime().exec(arrayOf("getprop", k)).inputStream.bufferedReader().readText().trim()
