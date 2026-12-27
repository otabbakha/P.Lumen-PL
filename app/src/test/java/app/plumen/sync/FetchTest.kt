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
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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

/** What a fetch asks for, and that two things do not get in each other's way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FetchTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var settings: Settings
    private lateinit var auth: StellantisAuth
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
    private var hold: CompletableDeferred<Unit>? = null
    private val reached = CompletableDeferred<Unit>()

    @Before fun start() {
        settings = Settings(ctx)
        val store = SecureStore(ctx.getSharedPreferences("test", Context.MODE_PRIVATE))
        store.put(SecureStore.LOGIN_STATE, LoginState.OK.name)
        store.put(SecureStore.ACCESS_TOKEN, "token"); store.putLong(SecureStore.TOKEN_EXPIRY, Long.MAX_VALUE)
        AppLog.init(ctx)
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        auth = StellantisAuth(settings, store)
        val api = StellantisApi(auth) { url, _ ->
            val path = url.substringBefore('?').substringAfter("/user", "other")
            asked += path
            when (path) {
                "/vehicles" -> HttpResult(200, """{"_embedded":{"vehicles":[{"id":"one","vin":"","brand":"Brand","label":"A"},{"id":"two","vin":"","brand":"Brand","label":"B"}]}}""")
                "/vehicles/one/status" -> { hold?.let { reached.complete(Unit); runBlocking { it.await() } }; HttpResult(200, """{"energy":[{"type":"Electric","level":64}],"odometer":{"mileage":20000}}""") }
                "/vehicles/two/status" -> HttpResult(200, """{"energy":[{"type":"Electric","level":30}],"odometer":{"mileage":500}}""")
                // A refused part would not be asked for again soon.
                "/vehicles/one/maintenance" -> HttpResult(200, """{"mileageBeforeMaintenance":9000,"daysBeforeMaintenance":200}""")
                else -> HttpResult(404, "")
            }
        }
        repo = Repository(ctx, settings, store, db, auth, api, RemoteControl(auth, api, store, OkHttpClient()))
        settings.update { it.copy(selectedVehicleId = "one") }
        Notifier.createChannels(ctx)
    }

    @After fun stop() = db.close()

    @Test fun waitingForTheCarAsksOnlyForItsStatus() = runBlocking {
        repo.refresh(force = true); asked.clear()
        repeat(3) { assertNotNull(repo.refresh(force = true, statusOnly = true)) }
        assertEquals(List(3) { "/vehicles/one/status" }, asked)
        repo.refresh(force = true)
        assertTrue("/vehicles/one/maintenance" in asked)
    }

    @Test fun evccIsLeftAloneForAWhileWhenItIsOutOfReach() = runBlocking {
        // Nothing listens there.
        settings.update { it.copy(evccOn = true, evccUrl = "http://127.0.0.1:9") }
        assertNotNull(repo.refresh())
        val first = repo.evcc.value
        assertFalse(first.ok); assertTrue(first.tried > 0)
        // As if some time had passed since: only a try of its own sets the time anew.
        repo.putKv("evcc", app.plumen.core.AppJson.encodeToString(Repository.EvccState.serializer(), first.copy(tried = first.tried - 600)))
        repo.refresh(); assertEquals(first.tried - 600, repo.evcc.value.tried)
        repo.putKv("evcc", app.plumen.core.AppJson.encodeToString(Repository.EvccState.serializer(), first.copy(tried = first.tried - 900)))
        repo.refresh(); assertTrue(repo.evcc.value.tried >= first.tried)
        // Asked for by hand: at once.
        repo.putKv("evcc", app.plumen.core.AppJson.encodeToString(Repository.EvccState.serializer(), first.copy(tried = first.tried - 600)))
        repo.refresh(force = true); assertTrue(repo.evcc.value.tried >= first.tried)
    }

    @Test fun anotherCarIsChosenOnlyAfterTheRunningFetch() = runBlocking {
        repo.refresh()
        hold = CompletableDeferred()
        val fetch = async(Dispatchers.IO) { repo.refresh() }
        reached.await()
        val choose = async(Dispatchers.IO) { repo.selectVehicle("two") }
        kotlinx.coroutines.delay(300)
        assertEquals("one", settings.value.selectedVehicleId)
        hold!!.complete(Unit); hold = null
        fetch.await(); choose.await()
        assertEquals("two", settings.value.selectedVehicleId)
        assertNull(repo.status.value)
        assertEquals(30.0, repo.refresh()!!.soc!!, 0.0)
        assertTrue(repo.kv("status:one")!!.contains("64"))
    }

    @Test fun aSignInCountsOnlyWhenItWasStartedHere() {
        assertFalse(auth.answerExpected(10_000))
        assertTrue(auth.startSignIn(10_000).contains("response_type=code"))
        assertTrue(auth.answerExpected(10_900)); assertTrue(auth.answerExpected(13_600)); assertFalse(auth.answerExpected(13_601))
        auth.answerTaken()
        assertFalse(auth.answerExpected(10_900))
    }
}
