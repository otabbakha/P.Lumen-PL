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
import app.plumen.domain.Stats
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

    /** [measured]: the history says what the trips used, except for the third. */
    private suspend fun drive(measured: Boolean = false) {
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
            db.trips().insert(Trip(vehicleId = "one", startTs = from, endTs = at, distanceKm = odo - start, startOdo = start, endOdo = odo,
                kwh = if (measured && i != 2) (odo - start) / 2.5 * kwhPerPercent else null))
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
        repo.estimateTrips(); repo.fillTemperatures()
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

    /** Trips from before the readings had a temperature get it from the raw answers, without being asked for. */
    @Test fun olderTripsGetTheirTemperatureByThemselves() = runBlocking {
        val end = System.currentTimeMillis() / 1000 - 3600
        suspend fun trip(from: Int, temp: Double? = null) =
            db.trips().insert(Trip(vehicleId = "one", startTs = end - from * 60L, endTs = end - (from - 30) * 60L, distanceKm = 20.0, temp = temp))
        val ids = listOf(trip(300), trip(200, temp = 2.0), trip(100))
        // Every 10 minutes one, but only one during the last trip.
        for (min in 300 downTo 90 step 10) {
            val t = end - min * 60L
            val json = """{"updatedAt":"${java.time.Instant.ofEpochSecond(t)}","environment":{"air":{"temp":${if (min % 20 == 0) 6 else 7}}}}"""
            if (min != 100) repo.rawStore.add(app.plumen.domain.RawKind.STATUS, "one", app.plumen.core.AppJson.parseToJsonElement(json), t)
        }
        suspend fun temps() = db.trips().byIds(ids).associateBy { it.id }.let { m -> ids.map { m.getValue(it).temp } }
        repo.fillTemperatures()
        assertEquals("nothing to compare with yet", listOf(null, 2.0, null), temps())
        repo.putKv("${app.plumen.domain.SocLog.KEY}:one", app.plumen.domain.SocLog.encode(listOf(app.plumen.domain.SocPoint(end, 60.0, temp = 9.0))))
        repo.fillTemperatures()
        assertEquals(listOf(6.5, 2.0, null), temps())
        // Each is looked up only once.
        db.trips().update(db.trips().byIds(ids.take(1)).single().copy(temp = null))
        repo.fillTemperatures()
        assertEquals(listOf(null, 2.0, null), temps())
    }

    /** An estimate of an older version is worked out again; levels the user typed in stay until they are cleared. */
    @Test fun anOldEstimateIsReplacedTypedLevelsAreNot() = runBlocking {
        settings.update { it.copy(kwhCorrection = KwhCorrection.OFF) }
        repo.putKv("charges:since", "0")
        drive(measured = true)
        repo.estimateTrips()
        suspend fun third() = db.trips().all("one").sortedBy { it.startTs }[2]
        val right = third()
        assertEquals(45.0, right.endSoc!!, 0.0)
        // Up to the first reading at the charger, which was higher already.
        db.trips().update(right.copy(endSoc = 60.0, kwh = right.kwh!! * 20 / 35))
        repo.estimateTrips()
        assertEquals(right, third())
        repo.setTripSoc(listOf(right.id), 80.0 to 60.0)
        repo.estimateTrips()
        assertEquals(60.0, third().endSoc!!, 0.0)
        assertTrue(third().kwh!! < right.kwh!!)
        repo.setTripSoc(listOf(right.id), null)
        assertEquals(right, third())
    }

    /** One value for the same drive, wherever it stands: list, day, month and the time between two charges. */
    @Test fun everyPageShowsTheSame() = runBlocking {
        settings.update { it.copy(kwhCorrection = KwhCorrection.OFF) }
        drive(measured = true)
        repo.estimateTrips()
        val all = charges(); val trips = db.trips().all("one").sortedBy { it.startTs }
        assertEquals(listOf(false, false, true, false, false), trips.map { it.kwhEstimated })
        val now = System.currentTimeMillis() / 1000
        val last = repo.status.value!!
        val cycles = Stats.cycles(trips, all, last.soc, repo.capacityKwh, now, last.odometerKm).reversed()
        assertEquals("each ends with the level the next charge begins with", all.drop(1).map { it.socStart }, cycles.dropLast(1).map { it.charge.socEnd!! - it.socUsed!! })
        // The first trip was before the first charge.
        trips.drop(1).zip(cycles).forEach { (t, c) ->
            assertEquals(t.distanceKm, c.drivenKm, 0.1)
            assertEquals(t.kwh!!, c.kwhUsed!!, 0.01)
            assertEquals("≈ in both", t.kwhEstimated, c.rough)
            assertTrue(c.fits)
        }
        val groups = Stats.merge(trips, 0, all)
        val days = trips.map { Stats.date(it.startTs) }
        val span = Stats.period(groups, all, days.first(), days.last().plusDays(1), 0.3, 1.7)
        val rest = cycles.dropLast(1)
        assertEquals(span.distanceKm, trips[0].distanceKm + rest.sumOf { it.drivenKm }, 0.1)
        assertEquals(span.kwh, trips[0].kwh!! + rest.sumOf { it.kwhUsed!! }, 0.01)
        assertEquals(span.kwh, groups.sumOf { it.kwh!! }, 0.001)
        assertTrue(span.kwhEstimated)
        // What a drive costs: its energy at the price of the charge before it.
        val cost = trips.sumOf { t -> t.kwh!! * (all.lastOrNull { it.startTs <= t.startTs }?.pricePerKwh ?: 0.3) }
        assertEquals(cost, span.cost, 0.001)
        val (real, est) = Stats.rangeAt100(rest)
        val same = rest.filter { it.estimateKm != null }
        assertTrue(same.isNotEmpty())
        assertEquals(same.sumOf { it.drivenKm } / same.sumOf { it.socUsed!! } * 100, real!!, 0.001)
        assertEquals(same.sumOf { it.estimateKm!! } / same.sumOf { it.socUsed!! } * 100, est!!, 0.001)
    }

    /** Typed in for a drive with five charges: only the open stretch changes, on the scale of the measured trips, and "Clear" brings all back. */
    @Test fun typedLevelsStayBetweenTwoCharges() = runBlocking {
        settings.update { it.copy(kwhCorrection = KwhCorrection.OFF) }
        repo.putKv("charges:since", "0")
        drive(measured = true)
        repo.estimateTrips()
        val before = db.trips().all("one").sortedBy { it.startTs }
        val part = app.plumen.domain.ManualSoc.editable(before, charges())!!
        assertEquals(listOf(before[2]), part)
        repo.setTripSoc(part.map { it.id }, 80.0 to 50.0)
        val after = db.trips().all("one").sortedBy { it.startTs }
        assertEquals(before - before[2], after - after[2])
        assertEquals("like the estimates", before[2].kwh!! / 35 * 30, after[2].kwh!!, 0.02)
        repo.setTripSoc(app.plumen.domain.ManualSoc.entryOf(part.map { after[2] }, after).map { it.id }, null)
        assertEquals(before, db.trips().all("one").sortedBy { it.startTs })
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
