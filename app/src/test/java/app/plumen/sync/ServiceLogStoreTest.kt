package app.plumen.sync

import android.app.Application
import android.content.Context
import androidx.room.Room
import app.plumen.api.HttpResult
import app.plumen.api.LoginState
import app.plumen.api.StellantisApi
import app.plumen.api.StellantisAuth
import app.plumen.core.AppLog
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import app.plumen.db.AppDatabase
import app.plumen.data.Backup
import app.plumen.domain.ServiceEntry
import app.plumen.domain.ServiceLog
import app.plumen.domain.ServiceReset
import app.plumen.domain.ServiceWork
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The service log in the database: saved per car, restored from a backup, reminded of once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ServiceLogStoreTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var settings: Settings
    private var maintenance = """{"mileageBeforeMaintenance":600,"daysBeforeMaintenance":12}"""

    @Before fun start() {
        settings = Settings(ctx)
        val store = SecureStore(ctx.getSharedPreferences("test", Context.MODE_PRIVATE))
        store.put(SecureStore.LOGIN_STATE, LoginState.OK.name)
        store.put(SecureStore.ACCESS_TOKEN, "token"); store.putLong(SecureStore.TOKEN_EXPIRY, Long.MAX_VALUE)
        AppLog.init(ctx)
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val auth = StellantisAuth(settings, store)
        val api = StellantisApi(auth) { url, _ ->
            when (url.substringBefore('?').substringAfter("/user", "other")) {
                "/vehicles" -> HttpResult(200, """{"_embedded":{"vehicles":[{"id":"one","vin":"","brand":"Brand","label":"Model"}]}}""")
                "/vehicles/one/status" -> HttpResult(200, """{"energy":[{"type":"Electric","level":64}],"odometer":{"mileage":20000}}""")
                "/vehicles/one/maintenance" -> HttpResult(200, maintenance)
                else -> HttpResult(404, "")
            }
        }
        repo = Repository(ctx, settings, store, db, auth, api, RemoteControl(auth, api, store, OkHttpClient()))
        settings.update { it.copy(selectedVehicleId = "one") }
        Notifier.createChannels(ctx)
        org.robolectric.Shadows.shadowOf(ctx as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun stop() = db.close()

    private fun log(vid: String = "one") = runBlocking { repo.serviceLog(vid).first() }
    private fun notes() = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.text") }

    @Test fun eachCarHasItsOwn() = runBlocking {
        repo.saveService("one", ServiceEntry("a", "2026-01-05", 1000.0, listOf(ServiceWork.TYRES.name)))
        repo.saveService("two", ServiceEntry("b", "2026-01-06", 2000.0, listOf(ServiceWork.BRAKES.name)))
        assertEquals(listOf("a"), log().map { it.id })
        repo.deleteService("one", "a")
        assertEquals(0, log().size); assertEquals(1, log("two").size)
        // The demo car starts with its own; deleting them lasts.
        assertEquals(2, log("demo").size)
        repo.deleteService("demo", "demo-1")
        assertEquals(listOf("demo-2"), log("demo").map { it.id })
    }

    @Test fun anUnreadableLogIsNotWrittenOver() = runBlocking {
        repo.putKv(ServiceLog.KEY + "one", "broken")
        repo.saveService("one", ServiceEntry("a", "2026-01-05"))
        assertEquals("broken", repo.kv(ServiceLog.KEY + "one"))
    }

    @Test fun restoringAnOlderBackupKeepsNewerEntries() = runBlocking {
        val backup = Backup(ctx, db, settings)
        val file = android.net.Uri.fromFile(java.io.File(ctx.cacheDir, "test.plumen"))
        repo.saveService("one", ServiceEntry("a", "2026-01-05", 1000.0, listOf(ServiceWork.TYRES.name)))
        repo.putKv(ServiceReset.KEY + "one", ServiceReset.encode(ServiceReset.Found("2026-01-01", 900.0)))
        backup.write(file)
        db.kv().delete(ServiceReset.KEY + "one")
        repo.saveService("one", ServiceEntry("b", "2026-02-05", 1500.0, listOf(ServiceWork.BRAKES.name)))
        for (replace in listOf(false, true)) {
            backup.restore(file, replace)
            assertEquals(listOf("b", "a"), log().map { it.id })
        }
        assertNull(repo.kv(ServiceReset.KEY + "one"))
        repo.deleteService("one", "a"); repo.deleteService("one", "b")
        backup.restore(file, false)
        assertEquals(listOf("a"), log().map { it.id })
    }

    @Test fun remindsOnce() = runBlocking {
        val day = java.time.LocalDate.now().minusYears(2).plusDays(10)
        repo.saveService("one", ServiceEntry("a", day.toString(), 1000.0, listOf(ServiceWork.BRAKE_FLUID.name), workshop = "Garage", remindYears = 2))
        settings.update { it.copy(notifyService = false) }
        repo.remindService(); assertEquals(0, notes().size)
        settings.update { it.copy(notifyService = true) }
        repo.remindService()
        assertEquals("Brake fluid: due " + app.plumen.ui.Fmt.monthYear(day.plusYears(2)), notes().single())
        ctx.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        repo.remindService(); assertEquals(0, notes().size)
    }

    @Test fun noticesTheCounterOfTheCar() = runBlocking {
        repo.refresh(force = true)
        assertNull(repo.serviceReset("one").first())
        maintenance = """{"mileageBeforeMaintenance":25000,"daysBeforeMaintenance":365}"""
        repo.refresh(force = true)
        assertNull(ServiceReset.open(repo.serviceReset("one").first(), log()))
        repo.refresh(force = true)
        assertNotNull(ServiceReset.open(repo.serviceReset("one").first(), log()))
        repo.answerServiceReset("one"); repo.refresh(force = true)
        assertNull(ServiceReset.open(repo.serviceReset("one").first(), log()))
    }
}
