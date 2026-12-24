package app.plumen.sync

import android.app.Application
import android.content.Context
import androidx.room.Room
import app.plumen.api.HttpResult
import app.plumen.api.LoginState
import app.plumen.api.StellantisApi
import app.plumen.api.StellantisAuth
import app.plumen.core.AppLog
import app.plumen.core.LogEvent
import app.plumen.core.LogText
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import app.plumen.db.AppDatabase
import app.plumen.domain.CarLookup
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.runBlocking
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

/** Signed in, but the app has no car: it must ask for it again and say why there is none. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NoCarTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var store: SecureStore
    private val asked = mutableListOf<String>()
    private var cars: () -> HttpResult = { HttpResult(200, NONE) }

    @Before fun start() {
        val settings = Settings(ctx)
        store = SecureStore(ctx.getSharedPreferences("test", Context.MODE_PRIVATE))
        store.put(SecureStore.LOGIN_STATE, LoginState.OK.name)
        store.put(SecureStore.ACCESS_TOKEN, "token"); store.putLong(SecureStore.TOKEN_EXPIRY, Long.MAX_VALUE)
        java.io.File(ctx.filesDir, "applog").deleteRecursively(); AppLog.init(ctx)
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val auth = StellantisAuth(settings, store)
        val api = StellantisApi(auth) { url, _ ->
            val path = url.substringBefore('?').substringAfter("/user", "other")
            asked += path
            when (path) {
                "/vehicles" -> cars()
                "/vehicles/one/status" -> HttpResult(200, """{"energy":[{"type":"Electric","level":64}]}""")
                else -> HttpResult(404, "")
            }
        }
        repo = Repository(ctx, settings, store, db, auth, api, RemoteControl(auth, api, store, OkHttpClient()))
    }

    @After fun stop() = db.close()

    private fun lookup() = runBlocking { CarLookup.decode(repo.kv(CarLookup.KEY)) }
    private fun questions() = asked.count { it == "/vehicles" }
    private fun agoSec(sec: Long) = runBlocking { repo.putKv(CarLookup.KEY, lookup()!!.let { it.copy(at = it.at - sec) }.encode()) }

    @Test fun anAccountWithoutACarIsAskedNowAndThen() = runBlocking {
        assertNull(repo.refresh())
        assertEquals(0, lookup()!!.found)
        assertNull(repo.lastError.value)
        // In the background not again for six hours, pulled down at once.
        assertNull(repo.refresh()); assertNull(repo.chargeWatchTick())
        assertEquals(1, questions())
        assertNull(repo.refresh(force = true, why = LogText.PULLED))
        assertEquals(2, questions())
        agoSec(CarLookup.NONE_SEC); repo.chargeWatchTick()
        assertEquals(3, questions())
        assertEquals(listOf("/vehicles"), asked.distinct())
    }

    @Test fun afterAFailureTheCarComesInTheSameRun() = runBlocking {
        cars = { HttpResult(503, """{"code":"50300"}""") }
        assertNull(repo.refresh(force = true))
        assertEquals(lookup(), repo.carLookup.value)
        assertEquals("HTTP 503 · 50300", lookup()!!.error); assertNull(lookup()!!.found)
        assertNotNull(repo.lastError.value)
        cars = { throw java.net.UnknownHostException("secret host") }
        assertNull(repo.refresh(force = true))
        assertEquals("UnknownHostException", lookup()!!.error)
        cars = { HttpResult(200, ONE) }
        assertNull(repo.refresh()); assertEquals(2, questions())
        agoSec(CarLookup.FAILED_SEC)
        repo.chargeWatchTick()
        assertEquals("one", repo.vehicleId)
        assertEquals(64.0, repo.status.value!!.soc!!, 0.0)
        assertEquals(1, lookup()!!.found)
        assertNull(repo.lastError.value)
    }

    /** The setup asks without a fetch around it; the log and with it the problem report still say how it went. */
    @Test fun theLogSaysHowTheQuestionWent() = runBlocking {
        fun last() = AppLog.read().first { it.event != LogEvent.FETCH_START }
        repo.loadCar()
        assertEquals(LogEvent.NO_CAR, last().event)
        cars = { HttpResult(503, """{"code":"50300"}""") }
        assertTrue(runCatching { repo.loadCar() }.isFailure)
        assertEquals(LogEvent.CARS_FAILED, last().event)
        assertTrue(last().args.single().startsWith("HTTP 503 · 50300"))
        // The text of an unknown error could name the car.
        cars = { throw IllegalStateException("VIN of the car") }
        assertTrue(runCatching { repo.loadCar() }.isFailure)
        assertEquals(listOf("IllegalStateException"), last().args)
        cars = { HttpResult(200, ONE) }
        repo.loadCar(trips = false)
        assertEquals(listOf("1"), AppLog.read().first { it.event == LogEvent.CARS_READ }.args)
    }

    @Test fun aKnownCarStays() = runBlocking {
        cars = { HttpResult(200, ONE) }
        assertNotNull(repo.refresh(force = true))
        cars = { HttpResult(200, NONE) }
        repo.refreshVehicles()
        assertEquals("one", repo.vehicleId); assertEquals(1, repo.vehicles.value.size)
        assertNotNull(repo.refresh())
        cars = { HttpResult(500, "") }
        assertTrue(runCatching { repo.refreshVehicles() }.isFailure)
        assertEquals("one", repo.vehicleId); assertEquals(1, repo.vehicles.value.size)
    }

    @Test fun anExpiredSignInIsNotAFailedQuestion() = runBlocking {
        cars = { HttpResult(401, "") }
        store.put(SecureStore.REFRESH_TOKEN, null)
        assertNull(repo.refresh(force = true))
        assertEquals(LoginState.EXPIRED, repo.loginState.value)
        assertNull(lookup())
    }

    @Test fun theStartPageSaysWhy() {
        assertEquals(CarLookup.Problem.NONE, CarLookup.problem(CarLookup(5, 0), loading = true))
        assertEquals(CarLookup.Problem.FAILED, CarLookup.problem(CarLookup(5, null, "HTTP 503"), loading = false))
        // The very first question is not a failure yet; without internet it is never asked.
        assertNull(CarLookup.problem(null, loading = true))
        assertEquals(CarLookup.Problem.FAILED, CarLookup.problem(null, loading = false))
    }

    @Test fun keptAsPlainValues() {
        for (l in listOf(CarLookup(5, 0), CarLookup(5, 2), CarLookup(5, null, "HTTP 503 · 50300"))) assertEquals(l, CarLookup.decode(l.encode()))
        assertNull(CarLookup.decode(null)); assertNull(CarLookup.decode("")); assertNull(CarLookup.decode("x;1;"))
        val failed = CarLookup(1000, null, "HTTP 503")
        assertFalse(CarLookup.due(failed, 1000 + CarLookup.FAILED_SEC - 1, asked = false))
        assertTrue(CarLookup.due(failed, 1000 + CarLookup.FAILED_SEC, asked = false))
        assertTrue(CarLookup.due(failed, 1001, asked = true))
        assertFalse(CarLookup.due(CarLookup(1000, 0), 1000 + CarLookup.NONE_SEC - 1, asked = false))
        assertTrue(CarLookup.due(null, 1, asked = false))
        // The phone's clock was set back.
        assertTrue(CarLookup.due(failed, 500, asked = false))
    }

    private companion object {
        const val NONE = """{"_embedded":{"vehicles":[]}}"""
        const val ONE = """{"_embedded":{"vehicles":[{"id":"one","vin":"","brand":"Brand","label":"Model"}]}}"""
    }
}
