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
import app.plumen.data.KwhCorrection
import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.db.AppDatabase
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A made-up day with five fast charges. The car says nothing for some minutes after parking, so every charge is
 * first seen with a higher level. Whatever shows the day has to agree: the trips, the charges and the meter.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TravelDayTest {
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

    private class Leg(val arrive: Int, val gapMin: Int, val to: Int)
    private val legs = listOf(Leg(24, 10, 84), Leg(30, 4, 80), Leg(45, 6, 75), Leg(20, 8, 85), Leg(40, 2, 70))
    /** 1 % is 2.5 km on the road and 0.4 kWh from the charger, which gives 2.5 % a minute. */
    private val kwhPerPercent = 0.4
    private var at = System.currentTimeMillis() / 1000 / 60 * 60 - 10 * 3600

    private suspend fun report(soc: Double, odo: Double, charging: Boolean = false) {
        val t = java.time.Instant.ofEpochSecond(at).toString()
        val mode = if (charging) """"status":"InProgress","chargingMode":"Quick"""" else """"status":"Disconnected""""
        status = """{"energies":[{"type":"Electric","level":$soc,"updatedAt":"$t","extension":{"electric":{"charging":{"plugged":$charging,$mode},""" +
            """"battery":{"load":{"residual":${soc * kwhPerPercent * 1000},"capacity":40000,"createdAt":"$t"}}}}}],""" +
            """"odometer":{"mileage":$odo,"createdAt":"$t"},"environment":{"air":{"temp":8}},"ignition":{"type":"Stop"},"updatedAt":"$t"}"""
        repo.refresh(force = true)
    }

    private suspend fun drive() {
        var soc = 90; var odo = 1000.0
        report(90.0, odo)
        legs.forEachIndexed { i, leg ->
            // The history lets the second trip begin before the charger is said to be done.
            val from = at + if (i == 1) -40 else 60
            val start = odo
            while (soc > leg.arrive) {
                val step = minOf(5, soc - leg.arrive)
                soc -= step; odo += step * 2.5; at += step * 60
                report(soc.toDouble(), odo)
            }
            db.trips().insert(Trip(vehicleId = "one", startTs = from, endTs = at, distanceKm = odo - start, startOdo = start, endOdo = odo))
            at += leg.gapMin * 60
            var level = leg.arrive + leg.gapMin * 2.5
            while (level < leg.to) { report(level, odo, charging = true); at += 120; level += 5 }
            soc = leg.to
            report(leg.to.toDouble(), odo, charging = true)
            at += 60
            report(leg.to.toDouble(), odo)
        }
    }

    private suspend fun charges() = db.charges().all("one").sortedBy { it.startTs }

    @Test fun chargesBeginWhereTheTripEnded() = runBlocking {
        settings.update { it.copy(kwhCorrection = KwhCorrection.OFF) }
        drive()
        repo.estimateTrips()
        val all = charges(); val trips = db.trips().all("one").sortedBy { it.startTs }
        assertEquals(legs.map { it.arrive.toDouble() }, all.map { it.socStart })
        assertEquals(legs.map { it.to.toDouble() }, all.map { it.socEnd })
        assertEquals("the trip ends with the level the charge begins with", all.map { it.socStart }, trips.map { it.endSoc })
        all.zip(legs).forEach { (c, l) ->
            val meter = (l.to - l.arrive) * kwhPerPercent
            assertEquals("close to the meter", meter, c.kwh!!, meter * 0.05)
            assertEquals(c.kwh!! * c.pricePerKwh!!, c.cost!!, 0.001)
            assertTrue("not from before the car arrived", c.chargeStartTs!! >= trips[all.indexOf(c)].endTs)
        }
        assertEquals("the car says how warm it was", listOf(8.0, 8.0, 8.0, 8.0, 8.0), trips.map { it.temp })
        assertTrue("when it began is only known roughly", repo.chargeCourse(all[0]).traced)
        assertEquals(24.0, repo.chargeCourse(all[0]).sections.first().levelFrom, 0.01)
        assertEquals("nothing is left to complete", emptyList<Any>(), repo.completePlan())
    }

    @Test fun olderChargesAreCompletedOnlyAfterTheirPreview() = runBlocking {
        settings.update { it.copy(kwhCorrection = KwhCorrection.OFF) }
        drive()
        // As an older version kept it: from the first reading on, with an own price.
        val whole = charges()[0]
        val first = repo.chargeSamples(whole).first()
        val short = whole.copy(startTs = first.first, chargeStartTs = first.first, socStart = first.second, kwh = 14.0, batteryKwh = 14.0, pricePerKwh = 0.51, priceManual = true)
        db.charges().update(short)
        repo.putKv("samples:one:${short.startTs}", repo.kv("samples:one:${whole.startTs}")!!)
        val plan = repo.completePlan()
        assertEquals("looking changes nothing", short, charges()[0])
        val (before, after) = plan.single()
        assertEquals(short, before)
        assertEquals(24.0, after.socStart!!, 0.0)
        assertEquals(24.0, after.kwh!!, 0.01)
        assertEquals("the own price stays", 0.51, after.pricePerKwh!!, 0.0)
        assertEquals(true, after.priceManual)
        assertEquals(true, repo.applyMatch(plan))
        assertEquals(after, charges()[0])
        assertEquals("the curve comes along", first, repo.chargeSamples(after).first())
        assertEquals(emptyList<Any>(), repo.completePlan())
    }
}
