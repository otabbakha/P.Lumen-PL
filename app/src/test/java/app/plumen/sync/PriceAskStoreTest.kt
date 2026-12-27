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
import app.plumen.db.Charge
import app.plumen.domain.VehicleStatus
import app.plumen.db.AppDatabase
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The question about the price at a fast charger: asked once, answered in the notification or in the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PriceAskStoreTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var settings: Settings
    private var status = ""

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
                "/vehicles/one/status" -> HttpResult(200, status)
                else -> HttpResult(404, "")
            }
        }
        repo = Repository(ctx, settings, store, db, auth, api, RemoteControl(auth, api, store, OkHttpClient()))
        settings.update { it.copy(selectedVehicleId = "one") }
        Notifier.createChannels(ctx)
        org.robolectric.Shadows.shadowOf(ctx as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun stop() = db.close()

    private val s = VehicleStatus(fetchedAt = 1500, charging = true)
    private fun notes() = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java)).allNotifications
    private fun plugIn(start: Long = 1000, dc: Boolean? = true) = runBlocking { db.charges().insert(Charge(vehicleId = "one", startTs = start, dc = dc, pricePerKwh = 0.5)) }
    private fun one(start: Long) = runBlocking { repo.chargeOf(start) }

    @Test fun askedOnceAndAnsweredWithATap() = runBlocking {
        plugIn()
        val a = repo.priceAskAfter(s)!!
        assertEquals(listOf(settings.value.dcPrice), a.prices)
        assertNull(repo.priceAskAfter(s))
        assertEquals(true, repo.answerPrice(a.startTs, 0.39))
        assertEquals(0.39, one(1000)!!.pricePerKwh!!, 0.0)
        assertEquals(true, one(1000)!!.priceManual)
        assertEquals(false, repo.priceAsk.value!!.open)
        assertNull(repo.priceAskAfter(s))
        // A second tap changes nothing.
        assertEquals(false, repo.answerPrice(a.startTs, 0.99))
        assertEquals(0.39, one(1000)!!.pricePerKwh!!, 0.0)
    }

    @Test fun anAnswerFindsAJoinedCharge() = runBlocking {
        plugIn(400)
        assertEquals(true, repo.answerPrice(1000, 0.39))
        assertEquals(0.39, one(400)!!.pricePerKwh!!, 0.0)
        assertEquals(false, repo.answerPrice(100, 0.39))
    }

    @Test fun theSheetAnswersItToo() = runBlocking {
        plugIn()
        repo.priceAskAfter(s)
        repo.setChargePrice(one(1000)!!, 0.45)
        assertEquals(false, repo.priceAsk.value!!.open)
    }

    @Test fun notWhenTurnedOffAndNotAtASlowCharger() = runBlocking {
        plugIn(dc = false)
        assertNull(repo.priceAskAfter(s))
        repo.setChargeDc(one(1000)!!, true)
        settings.update { it.copy(askPrice = false) }
        assertNull(repo.priceAskAfter(s))
        settings.update { it.copy(askPrice = true) }
        assertEquals(1000L, repo.priceAskAfter(s)!!.startTs)
    }

    @Test fun thePageStopsAskingWithTheNextDrive() = runBlocking {
        plugIn()
        repo.priceAskAfter(s)
        db.charges().update(one(1000)!!.copy(endTs = 2000))
        repo.priceAskAfter(VehicleStatus(fetchedAt = 2100))
        assertEquals(true, repo.priceAsk.value!!.onPage)
        repo.priceAskAfter(VehicleStatus(fetchedAt = 2200, moving = true))
        assertEquals(false, repo.priceAsk.value!!.onPage)
        assertEquals("the notification can still be answered", true, repo.answerPrice(1000, 0.39))
    }

    /** Told that the level is enough and then stopped by the user: that is no interruption. */
    @Test fun aChargeThatWasEnoughIsNotInterrupted() = runBlocking {
        plugIn(dc = false)
        val stopped = VehicleStatus(fetchedAt = 1600, soc = 72.0, plugged = true)
        fun interrupted() = notes().count { it.extras.getString("android.title") == ctx.getString(app.plumen.R.string.rem_interrupted_title) }
        repo.putKv("rem_limit:one", "1000 72")
        Live.after(ctx, repo, s, stopped, 1600)
        assertEquals(0, interrupted())
        repo.putKv("rem_limit:one", "500 72")
        Live.after(ctx, repo, s, stopped, 1600)
        assertEquals("told during another charge", 1, interrupted())
    }

    @Test fun theNotificationHasThePricesAndAnotherOne() = runBlocking {
        plugIn()
        Live.after(ctx, repo, null, s, 1500)
        val n = notes().single { it.extras.getString("android.title") == ctx.getString(app.plumen.R.string.price_ask_title) }
        assertEquals(listOf(app.plumen.ui.Fmt.shortPrice(settings.value.dcPrice), ctx.getString(app.plumen.R.string.price_other)), n.actions.map { it.title.toString() })
        repo.putAwayPriceAsk(1000)
        assertEquals(0, notes().count { it.extras.getString("android.title") == ctx.getString(app.plumen.R.string.price_ask_title) })
    }
}
