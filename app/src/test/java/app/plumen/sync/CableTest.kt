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
import app.plumen.db.Charge
import app.plumen.domain.RawKind
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A car that says "plugged in" without a cable: what follows from it in the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CableTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var settings: Settings
    private var answer = status("false")

    private fun status(plugged: String, status: String = "Disconnected", soc: Int = 60) =
        """{"energy":[{"type":"Electric","level":$soc,"extension":{"electric":{"charging":{"plugged":$plugged,"status":"$status","chargingRate":0}}}}],"odometer":{"mileage":20000},"ignition":{"type":"Stop"}}"""

    @Before fun start() {
        java.io.File(ctx.filesDir, "raw").deleteRecursively()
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
                "/vehicles/one/status" -> HttpResult(200, answer)
                else -> HttpResult(404, "")
            }
        }
        repo = Repository(ctx, settings, store, db, auth, api, RemoteControl(auth, api, store, OkHttpClient()))
        settings.update { it.copy(selectedVehicleId = "one", notifyCharging = true, liveCharging = true) }
        Notifier.createChannels(ctx)
        org.robolectric.Shadows.shadowOf(ctx as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun stop() = db.close()

    private suspend fun read(plugged: String, status: String = "Disconnected", soc: Int = 60) = status(plugged, status, soc).let { answer = it; repo.refresh()!! }
    private fun notes() = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.title") }
    private fun now() = System.currentTimeMillis() / 1000
    private suspend fun lastCharge(): Long = now().let { n ->
        db.charges().insert(Charge(vehicleId = "one", startTs = n - 40000, endTs = n - 30000, socStart = 40.0, socEnd = 60.0, odometerKm = 20000.0, kwh = 10.0, batteryKwh = 10.0, chargeStartTs = n - 40000, chargeEndTs = n - 30000, source = "level"))
        n - 30000
    }

    @Test fun onceDoubtedNothingFollowsFromIt() = runBlocking {
        read("false")
        repeat(2) { read("true"); read("false") }
        db.charges().all("one").forEach { db.charges().deleteById(it.id) }
        val end = lastCharge()
        val s = read("true")
        assertTrue(s.plugged); assertFalse(s.cable)
        // The last charge is not opened again, and no new one begins.
        assertEquals(listOf<Long?>(end), db.charges().all("one").map { it.endTs })
        read("null"); read("true"); read("false")
        assertEquals(listOf<Long?>(end), db.charges().all("one").map { it.endTs })
        assertEquals(emptyList<String?>(), notes())
    }

    @Test fun realChargesAreRecordedAndThreeBringTrustBack() = runBlocking {
        read("false")
        repeat(2) { read("true"); read("false") }
        assertFalse(read("true").connected)
        assertTrue(read("true", "InProgress", 61).connected)
        assertNotNull(db.charges().running("one"))
        assertTrue(read("true", "Disconnected", 70).cable)
        read("false", soc = 70)
        assertNull(db.charges().running("one"))
        // One charge is not enough to believe the car again, three in a row are.
        assertFalse(read("true", soc = 70).cable)
        for (soc in listOf(71, 81)) {
            assertTrue(read("true", "InProgress", soc).cable)
            read("true", "Disconnected", soc + 4); read("false", soc = soc + 4)
            assertEquals(soc == 81, read("true", soc = soc + 4).cable)
        }
    }

    @Test fun theSummaryOfAChargeComesOnce() = runBlocking {
        read("false"); lastCharge()
        val out = repo.status.value!!
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        suspend fun unplugged(): Boolean {
            nm.cancelAll()
            Live.after(ctx, repo, out.copy(plugged = true), out, now())
            return ctx.getString(app.plumen.R.string.notif_charge_done_title) in notes()
        }
        assertTrue(unplugged()); assertFalse(unplugged())
        // It went on and got more.
        db.charges().latest("one")!!.let { db.charges().update(it.copy(kwh = 12.0)) }
        assertTrue(unplugged()); assertFalse(unplugged())
    }

    @Test fun theFirstTimeItLearnsFromTheLastDays() = runBlocking {
        listOf("true", "false", "true", "false").forEachIndexed { i, p ->
            repo.rawStore.add(RawKind.STATUS, "one", Json.parseToJsonElement(status(p)), now() - 4000 + i * 600)
        }
        assertFalse(read("true").cable)
        assertTrue(repo.cableTrust()!!.off)
    }

    /** At the limit, a car said "not plugged in" with the cable in, then "plugged in" again. */
    @Test fun aCarHeldAtTheLimitStaysBelieved() = runBlocking {
        settings.update { it.copy(chargeLimit = 80) }
        read("true", soc = 70); read("true", "InProgress", 75); read("true", soc = 80)
        repo.saveHold(LimitHold(1, false, null, null, odo = 20000.0, at = now()))
        repeat(3) { read("false", soc = 80); assertTrue(read("true", soc = 80).cable) }
        assertEquals(0, repo.cableTrust()!!.wrong)
    }
}
