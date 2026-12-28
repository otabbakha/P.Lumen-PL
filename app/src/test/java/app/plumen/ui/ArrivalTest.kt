package app.plumen.ui

import app.plumen.car.AutoRoute
import app.plumen.car.Charger
import app.plumen.core.AppJson
import app.plumen.db.Charge
import app.plumen.domain.StopsDone
import app.plumen.domain.VehicleStatus
import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RouteEnergy
import app.plumen.route.RoutePoint
import app.plumen.route.Stop
import app.plumen.route.TripPlan
import app.plumen.ui.screens.Arrival
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.Stations
import app.plumen.ui.screens.arrivals
import app.plumen.ui.screens.placeOnRoad
import app.plumen.ui.screens.restKm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A made-up road of 300 km along the equator, stops at 100 and 200 km, each 2.5 km off the road. 1 % = 2.5 km. */
class ArrivalTest {
    private val perKm = 1 / 111.195
    private val road = Road((0..300).map { RoutePoint(0.0, it * perKm, it.toDouble()) }, 300.0, 180.0)
    private fun stop(km: Double, arrive: Double, depart: Double) =
        Stop(Candidate(Charger("Stop", 0.0, km * perKm, 0.0, 4, 150.0, true, false), km, 5.0), arrive, depart, 25, 25.0, 12.0, emptyList())
    private val input = PlanInput(startSoc = 80.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5, startOdo = 1000.0)
    private fun planned(input: PlanInput = this.input, stops: List<Stop> = listOf(stop(100.0, 39.0, 70.0), stop(200.0, 28.0, 70.0)), end: Double = 29.0) =
        Planned(TripPlan(road, stops, 310.0, 180.0, 230.0, end, true), emptyList(), input, Found("Destination", "", 0.0, 300 * perKm), Stations.LOADED, at = 10_000)
    private fun car(soc: Double?, km: Double?) = VehicleStatus(fetchedAt = 20_000, soc = soc, odometerKm = km?.let { 1000 + it }, odometerAt = 20_000, updatedAt = 20_000)

    private val p = planned()
    private val none = StopsDone(p.at)
    private fun left(soc: Double?, odo: Double? = 1100.0) = none.with(0).copy(from = StopsDone.From(100.0, odo, soc, 0))
    private fun List<Arrival>.socs() = map { it.soc!! }

    @Test fun `as planned until the car drives`() {
        assertEquals(listOf(Arrival(39.0), Arrival(28.0), Arrival(29.0)), p.arrivals(none, car(80.0, 0.0)))
        assertEquals(listOf(Arrival(39.0), Arrival(28.0), Arrival(29.0)), p.arrivals(none, null))
    }

    @Test fun `as much used as planned changes nothing`() {
        val a = p.arrivals(none, car(60.0, 50.0))
        assertEquals(39.0, a[0].soc!!, 0.01); assertEquals(true, a[0].about)
        assertEquals("behind the next stop it stays the plan", listOf(Arrival(28.0), Arrival(29.0)), a.drop(1))
    }

    @Test fun `a gentle drive arrives with more, a fast one with less`() {
        assertEquals(65 - 21 * 27 / 32.0, p.arrivals(none, car(65.0, 50.0))[0].soc!!, 0.01)
        assertEquals(58 - 21 * 34 / 32.0, p.arrivals(none, car(58.0, 50.0))[0].soc!!, 0.01)
        assertEquals("never more than 1.3 times", 50 - 21 * 1.3, p.arrivals(none, car(50.0, 50.0))[0].soc!!, 0.01)
        assertEquals("never less than 0.7 times", 78 - 21 * 0.7, p.arrivals(none, car(78.0, 50.0))[0].soc!!, 0.01)
        assertEquals("the first km say little", 77 - 39 * 15 / 14.0, p.arrivals(none, car(77.0, 5.0))[0].soc!!, 0.01)
    }

    @Test fun `heating before the drive says nothing about the drive`() {
        val warm = none.standing(1000.0, 1000.0, 77.0)
        assertEquals("what is gone is gone, the rest as planned", 77 - 41.0, p.arrivals(warm, car(77.0, 0.0))[0].soc!!, 0.01)
        assertEquals("also before it is remembered", 77 - 41.0, p.arrivals(none, car(77.0, 0.0))[0].soc!!, 0.01)
        val on = warm.standing(1000.0, 1050.0, 57.0)
        assertEquals("50 km as planned", 57 - 21.0, p.arrivals(on, car(57.0, 50.0))[0].soc!!, 0.01)
        val charged = left(80.0).standing(1000.0, 1100.2, 78.0)
        assertEquals("after a charge as well", StopsDone.Left(1100.0, 78.0), charged.left)
        assertEquals(78 - 21 - 21.0, p.arrivals(charged, car(57.0, 152.5))[1].soc!!, 0.01)
        assertNull("another start", charged.copy(from = null).standing(1000.0, 1160.0, 50.0).left)
    }

    @Test fun `a level the car does not report on the way is not believed`() {
        assertEquals(Arrival(39.0), p.arrivals(none, car(80.0, 50.0))[0])
        assertEquals("after a charge the start still counts", Arrival(38.0, about = true), p.arrivals(left(80.0).copy(short = -10.0), car(79.5, 150.0))[1])
    }

    @Test fun `below the reserve it is marked, below nothing there is no level`() {
        assertEquals(true, p.arrivals(none, car(35.0, 50.0))[0].low)
        assertEquals("by the number that is shown", false, p.arrivals(none.with(0, short = 13.4), null)[1].low)
        assertEquals(true, p.arrivals(none.with(0, short = 13.6), null)[1].low)
        assertEquals(Arrival(null, about = true, low = true), p.arrivals(none, car(20.0, 50.0))[0])
    }

    @Test fun `charged more or less than planned`() {
        // Right after leaving, 2.5 km back to the road are still to go.
        assertEquals(80 - 42.0, p.arrivals(left(80.0), car(80.0, 100.0))[1].soc!!, 0.01)
        assertEquals(60 - 42.0, p.arrivals(left(60.0), car(60.0, 100.0))[1].soc!!, 0.01)
        assertEquals("on the road again", 79 - 41.0, p.arrivals(left(80.0), car(79.0, 102.5))[1].soc!!, 0.01)
    }

    @Test fun `more than planned at a stop goes on to the destination`() {
        val near = planned(stops = listOf(stop(100.0, 39.0, 70.0), stop(130.0, 56.0, 85.0)), end = 16.0)
        assertEquals(listOf(86.0, 17.0), near.arrivals(left(100.0), car(100.0, 100.0)).drop(1).socs())
    }

    @Test fun `charged somewhere else`() {
        val a = p.arrivals(none.copy(from = StopsDone.From(40.0, 1041.0, 90.0)), car(90.0, 41.0))
        assertEquals(90 - 25.0, a[0].soc!!, 0.01)
    }

    @Test fun `while charging it is the level the car came with`() {
        assertEquals(Arrival(44.0), p.arrivals(none.copy(hold = StopsDone.Hold(44.0, 0, true)), car(71.0, 102.0))[0])
        assertEquals("elsewhere the level before", 60 - 21.0, p.arrivals(none.copy(hold = StopsDone.Hold(60.0, null, true)), car(75.0, 50.0))[0].soc!!, 0.01)
    }

    @Test fun `the last stop is done`() {
        val done = none.with(1).copy(from = StopsDone.From(200.0, 1205.0, 70.0, 1))
        assertEquals(70 - 41.0, p.arrivals(done, car(70.0, 205.0)).last().soc!!, 0.01)
        // 50 km further on the road: 21 % planned, 17 % used.
        assertEquals(53 - 20 * 29 / 33.0, p.arrivals(done, car(53.0, 257.5)).last().soc!!, 0.01)
    }

    @Test fun `without a mileage or level only the start counts, both ways`() {
        assertEquals(38.0, p.arrivals(none.with(0, short = -10.0), car(75.0, null))[1].soc!!, 0.01)
        assertEquals(18.0, p.arrivals(none.with(0, short = 10.0), car(null, 120.0))[1].soc!!, 0.01)
        assertEquals(true, p.arrivals(none.with(0, short = null), car(75.0, null))[1].unknown)
        // Driven past the first stop, never charged: 48 % planned and used for 120 km, 33 % to go.
        assertEquals("with them it is known", 45 - 33 * 47 / 60.0, p.arrivals(none.with(0, short = null), car(45.0, 120.0))[1].soc!!, 0.01)
    }

    @Test fun `a new position goes before the mileage, an old one does not`() {
        val s = car(60.0, 80.0).copy(latitude = 0.0, longitude = 50 * perKm)
        assertEquals("on the road at 50 km", 39.0, p.arrivals(none, s.copy(positionAt = 19_950))[0].soc!!, 0.01)
        assertEquals("80 km by the mileage", 60 - 9 * 32 / 44.0, p.arrivals(none, s.copy(positionAt = 15_000))[0].soc!!, 0.01)
    }

    @Test fun `hills in the rest count`() {
        val hill = planned(input.copy(energy = RouteEnergy(doubleArrayOf(0.0, 50.0, 100.0, 300.0), doubleArrayOf(0.0, 5.0, 25.0, 65.0))))
        assertEquals(70 - 41.0, hill.arrivals(none, car(70.0, 50.0))[0].soc!!, 0.01)
    }

    @Test fun `far beyond the next stop nothing is claimed`() {
        assertEquals("at the station", 40.0, p.arrivals(none, car(40.0, 104.0))[0].soc!!, 0.01)
        assertEquals(true, p.arrivals(none, car(35.0, 115.0))[0].unknown)
    }

    @Test fun `a route of an older version stays as planned`() {
        val old = AppJson.encodeToString(Planned.serializer(), planned()).replace(Regex(""","startOdo":[0-9.]+"""), "")
        val r = AppJson.decodeFromString(Planned.serializer(), old)
        assertNull(r.input.startOdo)
        assertEquals(listOf(39.0, 28.0, 29.0), r.arrivals(StopsDone(r.at), car(65.0, 50.0)).socs())
    }

    @Test fun `phone and car show the same`() {
        val s = car(65.0, 50.0)
        val a = p.arrivals(none, s)
        val r = AutoRoute.of(p, null, null, none, s)!!
        assertEquals(a.map { it.soc }, r.stops.map { it.arriveSoc } + r.arriveSoc)
        assertEquals(a.map { it.about }, r.stops.map { it.about } + r.about)
        assertEquals(a[0].soc, r.nextSoc)
    }

    private fun charge(start: Long, end: Long?, km: Double, from: Double, to: Double?) =
        Charge(vehicleId = "v", startTs = start, endTs = end, socStart = from, socEnd = to, odometerKm = 1000 + km, latitude = 0.0, longitude = km * perKm)
    private fun StopsDone.charged(vararg c: Charge) = charged(p.places(), c.toList(), 80.0, 1000.0, 300.0) { lat, lon -> AutoRoute.driven(p, lat, lon) }

    @Test fun `a charge at the destination does not count as the arrival`() {
        val home = charge(15_000, null, 299.5, 31.0, 60.0)
        val done = none.with(1).charged(charge(12_000, 13_000, 200.0, 28.0, 70.0), home)
        assertEquals("the start before stays", 200.0, done.from!!.km!!, 0.01)
        assertEquals(Arrival(31.0), p.arrivals(done, car(60.0, 309.0)).last())
        val full = none.with(1).charged(charge(12_000, 13_000, 200.0, 28.0, 70.0), home.copy(endTs = 18_000, socEnd = 90.0))
        assertEquals(Arrival(31.0), p.arrivals(full, car(90.0, 309.0)).last())
    }

    @Test fun `the last charge is remembered`() {
        assertEquals(none, none.charged())
        assertEquals("over before planning", none, none.charged(charge(8000, 9000, 0.0, 50.0, 80.0)))
        assertEquals("began before planning", none.copy(from = StopsDone.From(0.0, 1000.0, 95.0)), none.charged(charge(9000, 11_000, 0.0, 50.0, 95.0)))
        assertEquals("still charging, the plan holds", none.copy(hold = StopsDone.Hold(80.0, null, true)), none.charged(charge(9000, null, 0.0, 50.0, null)))
        val first = charge(12_000, 13_000, 100.0, 40.0, 60.0); val again = charge(13_100, null, 100.0, 60.0, 70.0)
        assertEquals("came with the level of the first one", StopsDone.Hold(40.0, 0, true), none.charged(first, again).hold)
        assertEquals("not left yet", StopsDone.Hold(40.0, 0), none.charged(first).hold)
        assertEquals("left", StopsDone.From(100.0, 1100.0, 60.0, 0) to null, none.with(0).charged(first).let { it.from to it.hold })
        val other = none.charged(charge(12_000, 13_000, 50.0, 60.0, 90.0))
        assertEquals("elsewhere", 50.0, other.from!!.km!!, 0.01); assertNull(other.hold); assertNull(other.from!!.stop)
        val saved = none.with(0).charged(first)
        assertEquals(saved, AppJson.decodeFromString(StopsDone.serializer(), AppJson.encodeToString(StopsDone.serializer(), saved)))
    }

    /** The car has driven [km] of road and detours by its mileage; its position is from [seenKm] and [age] s old. */
    private fun silent(km: Double?, seenKm: Double = 0.0, age: Long = 1500, lat: Double = 0.0) =
        car(60.0, km).copy(latitude = lat, longitude = seenKm * perKm, positionAt = 20_060 - age)
    private fun place(s: VehicleStatus, done: StopsDone = none, p: Planned = this.p, now: Long = 20_000) = p.placeOnRoad(done, s, now)?.km

    @Test fun `by its mileage the car is further along the road than its last position`() {
        assertEquals(60.4, place(silent(60.4, 20.0))!!, 0.01)
        assertEquals(60.4 * perKm, p.placeOnRoad(none, silent(60.4, 20.0), 20_000)!!.lon, 1e-6)
        assertEquals("a newer position counts", null, place(silent(60.0, 58.0, age = 90)))
        assertEquals("it lies further than the mileage", null, place(silent(30.0, 58.0)))
    }

    @Test fun `what the car drove since its mileage counts too`() {
        // 100 km/h on this road: 6.7 km in the 4 minutes since.
        val here = p.placeOnRoad(none, silent(60.0, 20.0), 20_240)!!
        assertEquals(66.67, here.km, 0.01)
        assertEquals("5 km further is passed by now", true, road.isBehind(0.0, 65 * perKm, here))
        assertEquals("not beyond the next stop", 100.0, place(silent(95.0, 20.0), now = 20_240)!!, 0.01)
        assertEquals("nor beyond the destination", 300.0, place(silent(295.0, 210.0), none.with(0).with(1), now = 20_240)!!, 0.01)
    }

    @Test fun `after a stop the way back to the road does not count`() {
        assertEquals(140.0, place(silent(142.5, 100.0), left(80.0))!!, 0.01)
        assertEquals("the station is off the road", 140.0, place(silent(142.5, 100.0, lat = 2.5 * perKm), left(80.0), planned(stops = listOf(
            stop(100.0, 39.0, 70.0).let { it.copy(at = it.at.copy(charger = it.at.charger.copy(lat = 2.5 * perKm))) }, stop(200.0, 28.0, 70.0))))!!, 0.01)
        assertNull("while charging", place(silent(102.0, 100.0), none.copy(hold = StopsDone.Hold(44.0, 0, true))))
    }

    @Test fun `without certainty there is no place on the road`() {
        assertNull("off the route", place(silent(60.0, 20.0, lat = 0.5)))
        assertNull("much further than the next stop", place(silent(130.0, 20.0)))
        assertNull("start not known", place(silent(60.0), p = planned(input.copy(startOdo = null))))
        assertNull("no mileage", place(silent(null)))
        assertNull("an old one", place(silent(60.0), now = 20_400))
        assertNull("not driven yet", place(silent(0.2)))
        assertNull("no position at all", place(car(60.0, 60.0)))
    }

    @Test fun `stations behind the car come last`() {
        fun at(km: Double) = Charger("$km", 0.01, km * perKm, 0.0, 4, 150.0, true, false)
        val list = listOf(at(58.0), at(59.5), at(63.0), at(50.0), at(80.0))
        assertEquals(listOf("59.5", "63.0", "80.0", "58.0", "50.0"), app.plumen.car.aheadFirst(list, road, road.at(60.0)!!).map { it.name })
        assertEquals(300.0, road.at(400.0)!!.km, 0.0)
    }

    @Test fun `the rest of the way follows the mileage`() {
        fun rest(target: Int, s: VehicleStatus, done: StopsDone = none, p: Planned = this.p, now: Long = 20_060) = p.restKm(target, done, s, now)
        // Half of the detour of 5 km comes on top.
        assertEquals(42.5, rest(0, car(60.0, 60.0))!!, 0.01)
        assertEquals("after the last charge", 200 - 140 + 2.5, rest(1, car(60.0, 142.5), left(80.0))!!, 0.01)
        assertEquals("the destination", 60.0, rest(2, car(60.0, 240.0), none.with(0).with(1))!!, 0.01)
        assertEquals("just before the charger", 1.0, rest(0, car(60.0, 101.5))!!, 0.01)
        // Rather nothing than something wrong.
        assertNull("no mileage", rest(0, car(60.0, null)))
        assertNull("not known at the start", rest(0, car(60.0, 60.0), p = planned(input.copy(startOdo = null))))
        assertNull("not known at the last charge", rest(1, car(60.0, 142.5), left(80.0, odo = null)))
        assertNull("an old one", rest(0, car(60.0, 60.0), now = 21_000))
        assertNull("at a charger", rest(0, car(60.0, 100.0), none.copy(hold = StopsDone.Hold(39.0, 0, true))))
        assertNull("far past it", rest(0, car(60.0, 130.0)))
    }
}
