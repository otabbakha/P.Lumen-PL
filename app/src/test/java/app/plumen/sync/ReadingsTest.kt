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
import app.plumen.db.Trip
import app.plumen.domain.TripProof
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the readings before a report say about it: a level that cannot be true, a charge the car ends by itself, no level at all, and the energy of a trip. Made-up values. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReadingsTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var settings: Settings
    private val t0 = System.currentTimeMillis() / 1000 - 4000
    private var answer = ""
    private var trips = """{"_embedded":{"trips":[]}}"""

    private fun iso(ts: Long) = java.time.Instant.ofEpochSecond(ts).toString()
    private fun status(min: Int, soc: Int?, wh: Int, status: String = "Disconnected", left: String? = null, odo: Int = 20000) = iso(t0 + min * 60L).let { at ->
        val load = """{"createdAt":"$at","residual":$wh,"capacity":41000}"""
        """{"energy":[{"type":"Electric","updatedAt":"$at",${soc?.let { "\"level\":$it," }.orEmpty()}"extension":{"electric":{"battery":{"load":$load},"charging":{"plugged":${status != "Disconnected"},"status":"$status"${left?.let { ",\"remainingTime\":\"$it\"" }.orEmpty()}}}}}],"odometer":{"mileage":$odo,"createdAt":"$at"},"ignition":{"type":"Stop"}}"""
    }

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
                "/vehicles/one/trips" -> HttpResult(200, trips)
                else -> HttpResult(404, "")
            }
        }
        repo = Repository(ctx, settings, store, db, auth, api, RemoteControl(auth, api, store, OkHttpClient()))
        settings.update { it.copy(selectedVehicleId = "one", notifyCharging = true, liveCharging = true) }
        Notifier.createChannels(ctx)
        org.robolectric.Shadows.shadowOf(ctx as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun stop() = db.close()

    private suspend fun read(json: String) = json.let { answer = it; repo.refresh()!! }
    private fun notes() = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java)).allNotifications

    @Test fun aWrongLevelIsHeldBackOnce() = runBlocking {
        assertEquals(31.0, read(status(0, 31, 12000)).soc!!, 0.0)
        val held = read(status(5, 22, 11950))
        assertEquals(31.0, held.soc!!, 0.0); assertTrue(held.levelHeld)
        assertTrue("the same report again", read(status(5, 22, 11950)).levelHeld)
        // Not in the readings either.
        assertEquals(1, app.plumen.domain.SocLog.decode(repo.kv("soc_log:one")).size)
        assertEquals("confirmed", 22.0, read(status(10, 22, 11940)).soc!!, 0.0)
        assertEquals(40.0, read(status(20, 40, 15500)).soc!!, 0.0)
    }

    @Test fun theChargingTimeCountsTo80() = runBlocking {
        // 20 % an hour; the car says how long until 80 %.
        for (m in 0..30 step 5) read(status(m, 40 + m / 3, 16000 + m * 130, "InProgress", "PT${120 - m}M"))
        assertEquals(80, repo.status.value!!.chargeTo)
        assertEquals("80 % at", notes().first { it.extras.getString("android.title")!!.contains("50 %") }.extras.getCharSequence("android.text").toString().let { Regex("80 % at").find(it)?.value })
    }

    @Test fun aChargeTheCarEndedHasNoTarget() = runBlocking {
        settings.update { it.copy(remindInterrupted = true) }
        read(status(0, 79, 31600, "InProgress", "PT5M"))
        read(status(5, 80, 32000, "Finished"))
        val live = notes().single { it.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0 }
        assertNull(live.extras.getCharSequence("android.subText"))
        assertFalse(live.extras.getCharSequence("android.text").toString().contains("100"))
        assertEquals(0, live.actions?.size ?: 0)
        val title = ctx.getString(app.plumen.R.string.rem_interrupted_title)
        assertFalse(notes().any { it.extras.getString("android.title") == title })
        // Stopped by something else: both as before.
        read(status(10, 80, 32000, "InProgress", "PT60M")); read(status(15, 81, 32400, "Stopped"))
        assertTrue(notes().any { it.extras.getString("android.title") == title })
    }

    @Test fun answersWithoutALevelAreCounted() = runBlocking {
        repeat(5) { read(status(it * 5, null, 0)) }
        val n = repo.noLevel.value!!
        assertEquals(5, n.replies); assertFalse(n.had); assertTrue(n.tells(n.since + 86400))
        repo.showNoLevel(false); assertTrue(repo.noLevel.value!!.closed)
        read(status(30, 50, 20000))
        assertEquals(0, repo.noLevel.value!!.replies); assertFalse(repo.noLevel.value!!.closed)
    }

    @Test fun onlyTripsFromNowOnAreHeldAgainstTheBattery() = runBlocking {
        suspend fun trip(start: Int, end: Int, from: Double) = db.trips().insert(Trip(vehicleId = "one", startTs = t0 + start * 60, endTs = t0 + end * 60, distanceKm = 50.0, startOdo = from, endOdo = from + 50, kwh = 1.5, reportedWh = 1500.0))
        repo.putKv("${TripProof.SINCE}:one", (t0 + 25 * 60).toString())
        trip(2, 20, 20000.0); trip(27, 45, 20050.0)
        read(status(0, 80, 32000)); read(status(22, 60, 24000, odo = 20050)); read(status(47, 40, 16000, odo = 20100))
        val (old, new) = db.trips().all("one").sortedBy { it.startTs }
        assertEquals(1.5, old.kwh!!, 0.0); assertFalse(old.reportedOff)
        assertEquals(8.0, new.kwh!!, 0.01); assertTrue(new.reportedOff); assertEquals(1500.0, new.reportedWh!!, 0.0)
        // And not again by the next fetch.
        read(status(52, 40, 16000, odo = 20100))
        assertEquals(new, db.trips().all("one").maxByOrNull { it.startTs })
    }
}
