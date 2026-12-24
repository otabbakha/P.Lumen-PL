package app.plumen.ui

import app.plumen.car.Charger
import app.plumen.car.NavApps
import app.plumen.route.Candidate
import app.plumen.route.Influence
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RouteEnergy
import app.plumen.route.RoutePoint
import app.plumen.ui.screens.Conditions
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.RouteCost
import app.plumen.ui.screens.RouteStore
import app.plumen.ui.screens.SavedRoute
import app.plumen.ui.screens.Stations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Locale

/** What a planned trip costs, how it goes to the navigation app and how it is kept. Invented places only. */
class RouteCostTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun road(km: Double) = Road(listOf(RoutePoint(0.0, 0.0, 0.0), RoutePoint(0.0, 1.0, km)), km, km / 100 * 60)
    private val dest = Found("Destination", "", 0.0, 1.0)
    private fun station(at: Double, kw: Double? = 150.0) = Candidate(Charger("Station $at", 1.0, 2.0, 0.0, null, kw, true, false, "Net"), at, 0.0)
    // 50 kWh, 20 kWh/100 km: 1 % = 2.5 km = 0.5 kWh
    private val input = PlanInput(startSoc = 80.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5, homePrice = 0.3)
    private fun start(km: Double, i: PlanInput = input, electric: Boolean = true) = Planned.start(road(km), i, dest, electric)

    @Test fun withoutAStopAllFromTheBattery() {
        // 100 km = 20 kWh at 0.30
        val c = start(100.0).cost!!
        assertEquals(RouteCost(6.0, 0.0, 6.0), c)
        assertEquals(2, c.digits)
    }

    @Test fun stopsAndBatteryAddUp() {
        val p = start(400.0).withStations(listOf(station(140.0), station(270.0)))
        assertTrue(p.plan.reachable)
        val stops = p.plan.stops.sumOf { it.cost }
        val battery = (80 - p.plan.arriveSoc) / 100 * 50 * 0.3
        assertTrue(p.plan.stops.isNotEmpty() && battery > 0)
        // All energy is paid once: what was charged plus what the battery gave is what the way needs.
        assertEquals(80.0, p.plan.stops.sumOf { it.kwh } + (80 - p.plan.arriveSoc) / 2, 0.01)
        val c = p.cost!!
        assertEquals(stops + battery, c.total, 0.5)
        assertEquals(c.total, c.stops + c.battery, 1e-9)
        assertEquals(0, c.digits)
    }

    @Test fun arrivingWithMoreTakesNothingOff() {
        assertEquals(RouteCost(12.0, 12.0, 0.0), RouteCost.of(12.3, -4.0))
        // Starts with 16 %, charges at once and arrives with 20 %.
        val p = start(150.0, input.copy(startSoc = 16.0)).withStations(listOf(station(2.0)))
        assertEquals(20.0, p.plan.arriveSoc, 0.01)
        assertEquals(0.0, p.cost!!.battery, 0.0)
        assertEquals(p.plan.stops.sumOf { it.cost }, p.cost!!.total, 0.5)
    }

    @Test fun theShownPartsAlwaysMakeTheShownSum() {
        assertEquals(RouteCost(69.0, 63.0, 6.0), RouteCost.of(62.6, 6.4))
        assertEquals(RouteCost(6.0, 5.55, 0.45), RouteCost.of(5.554, 0.446))
        assertEquals(RouteCost(10.0, 7.0, 3.0), RouteCost.of(6.998, 2.998)) // 9.996 is 10, not 10.00
        assertEquals(RouteCost(9.99, 9.99, 0.0), RouteCost.of(9.99, 0.0))
        for (s in 0..400) for (b in 0..20) RouteCost.of(s * 0.173, b * 0.377).let {
            assertEquals(it.total, it.stops + it.battery, 1e-9); assertTrue(it.battery >= 0)
        }
    }

    @Test fun neverHalfAPrice() {
        val open = start(400.0)
        assertEquals(Stations.LOADING, open.stations)
        assertNull(open.cost)
        assertNull(open.copy(stations = Stations.FAILED).cost)
        assertNull(open.withStations(emptyList()).cost)
        assertNull(start(100.0, input.copy(homePrice = null)).cost)
    }

    @Test fun eachAppGetsWhatItCanRead() {
        val dest = 52.5 to 13.25
        fun stops(n: Int) = List(n) { 50.0 + it to 10.5 }
        assertNull(NavApps.routeLink("com.waze", stops(1), dest))
        assertNull(NavApps.routeLink("", stops(1), dest))
        assertEquals(NavApps.Takes.ONE, NavApps.takes("app.organicmaps"))
        val before = Locale.getDefault()
        try {
            for (l in listOf(Locale.ENGLISH, Locale.GERMANY, Locale.FRANCE)) {
                Locale.setDefault(l)
                assertEquals("https://osmand.net/map/?end=52.500000,13.250000&via=50.000000,10.500000", NavApps.routeLink("net.osmand", stops(1), dest))
                assertEquals("https://osmand.net/map/?end=52.500000,13.250000&via=50.000000,10.500000;51.000000,10.500000", NavApps.routeLink("net.osmand.plus", stops(2), dest))
                assertEquals(
                    "https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=52.500000%2C13.250000&waypoints=50.000000%2C10.500000%7C51.000000%2C10.500000",
                    NavApps.routeLink("com.google.android.apps.maps", stops(2), dest),
                )
            }
        } finally { Locale.setDefault(before) }
        for (n in listOf(5, 9)) assertEquals(n - 1, NavApps.routeLink("com.google.android.apps.maps", stops(n), dest)!!.split("%7C").size - 1)
        // More than Google Maps takes: one by one.
        assertNull(NavApps.routeLink("com.google.android.apps.maps", stops(10), dest))
        assertNotNull(NavApps.routeLink("net.osmand", stops(10), dest))
    }

    @Test fun shortTimes() {
        assertEquals("59 min", Fmt.durationShort(59 * 60))
        assertEquals("1 h 00", Fmt.durationShort(3600))
        assertEquals("9 h 00", Fmt.durationShort(9 * 3600))
        assertEquals("9 h 09", Fmt.durationShort(9 * 3600 + 9 * 60))
        assertEquals("1 h 48", Fmt.durationShort(3600 + 48 * 60))
        assertEquals("9 h 9 min", Fmt.duration(9 * 3600 + 9 * 60))
    }

    @Test fun theRouteIsKeptForADay() {
        val file = tmp.root.resolve("route.json"); val store = RouteStore(file)
        val now = 1_800_000_000L
        assertNull(store.load("car", now))
        val energy = RouteEnergy(doubleArrayOf(0.0, 200.0, 400.0), doubleArrayOf(0.0, 45.0, 80.0))
        val p = start(400.0, input.copy(energy = energy)).copy(conditions = Conditions.Counted(Influence(80.0, 2.0, 1.0, -3.0, 4.0)))
            .withStations(listOf(station(140.0), station(270.0, null))).copy(next = 1)
        store.save(SavedRoute(now, "car", p))
        val back = store.load("car", now + 86_400)!!
        assertEquals(p.plan, back.planned.plan)
        assertEquals(p.candidates, back.planned.candidates)
        assertEquals(p.conditions, back.planned.conditions)
        assertEquals(p.cost, back.planned.cost)
        assertEquals(1, back.planned.next)
        assertEquals(now, back.planned.at)
        // Planned again from the saved one: the same energy along the way.
        assertEquals(p.plan, back.planned.withStations(p.candidates).plan)
        assertNull(store.load("other car", now))
        assertTrue(file.exists())
        assertNull(store.load("car", now + 86_401))
        assertFalse(file.exists())
    }

    @Test fun closedOrBrokenIsGone() {
        val file = tmp.root.resolve("route.json"); val store = RouteStore(file)
        store.save(SavedRoute(5, "car", start(100.0).copy(conditions = Conditions.Missing)))
        assertEquals(Conditions.Missing, store.load("car", 6)!!.planned.conditions)
        store.clear()
        assertNull(store.load("car", 6))
        file.writeText("{")
        assertNull(store.load("car", 6))
        assertFalse(file.exists())
        store.save(SavedRoute(5, "car", start(100.0)))
        store.expire(file.lastModified() + 86_400_000L); assertTrue(file.exists())
        store.expire(file.lastModified() + 86_400_001L); assertFalse(file.exists())
        assertTrue(tmp.root.list()!!.isEmpty())
    }
}
