package app.plumen.ui

import app.plumen.car.Charger
import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RoutePoint
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.Stations
import app.plumen.ui.screens.replacedBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannedTest {
    private fun road(km: Double) = Road(listOf(RoutePoint(0.0, 0.0, 0.0), RoutePoint(0.0, 1.0, km)), km, km / 100 * 60)
    private val dest = Found("Destination", "", 0.0, 1.0)
    private val station = Candidate(Charger("Station", 0.0, 0.0, 0.0, null, 150.0, true, false, "Station"), 150.0, 1.0)
    // 50 kWh, 20 kWh/100 km: 1 % = 2.5 km
    private val input = PlanInput(startSoc = 80.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5)
    private fun start(km: Double, electric: Boolean = true) = Planned.start(road(km), input, dest, electric)

    @Test fun reachableNeedsNoStations() {
        val r = start(100.0)
        assertEquals(Stations.NOT_NEEDED, r.stations)
        assertTrue(r.plan.reachable)
        assertEquals(40.0, r.plan.arriveSoc, 0.01)
    }

    @Test fun unreachableShowsTheRouteAndTheLevelAtTheDestination() {
        // 175 km = 70 %: arrives with 10 %, below the reserve of 15 %
        val near = start(175.0)
        assertEquals(Stations.LOADING, near.stations)
        assertFalse(near.plan.reachable)
        assertEquals(175.0, near.plan.distanceKm, 0.01)
        assertEquals(10.0, near.plan.arriveSoc, 0.01)
        // 300 km = 120 %: runs out on the way, never shown as the level at the start
        assertEquals(-40.0, start(300.0).plan.arriveSoc, 0.01)
    }

    @Test fun stationsArriveLater() {
        val r = start(300.0)
        val late = r.withStations(listOf(station))
        assertEquals(Stations.LOADED, late.stations)
        assertTrue(late.plan.reachable)
        assertEquals("Station", late.plan.stops.single().at.charger.name)
        assertSame(r.plan.road, late.plan.road)
        assertSame(late, r.replacedBy(late))
    }

    @Test fun noneFoundIsNotTheSameAsFailed() {
        val none = start(300.0).withStations(emptyList())
        assertEquals(Stations.LOADED, none.stations)
        assertFalse(none.plan.reachable)
    }

    @Test fun lateStationsNeverReplaceAnotherRoute() {
        val old = start(300.0)
        val same = start(300.0)
        val late = old.withStations(listOf(station))
        assertNull(null.replacedBy(late))
        assertSame(same, same.replacedBy(late))
    }

    @Test fun saysHowFarOneStaysWithTheChosenNetworks() {
        fun at(name: String, km: Double, op: String) = Candidate(Charger(name, 0.0, 0.0, 0.0, null, 150.0, true, false, op, preferred = op == "Ionity"), km, 1.0)
        fun plan(km: Double, vararg c: Candidate) = Planned.start(road(km), input.copy(preferred = setOf("Ionity")), dest, true).withStations(c.toList())
        assertEquals(130.0, plan(480.0, at("A", 130.0, "Ionity"), at("B", 260.0, "Other"), at("C", 390.0, "Other")).ownNetworksKm!!, 0.01)
        // After a gap the chosen one comes back: then it would be wrong.
        val gap = plan(480.0, at("A", 130.0, "Ionity"), at("Gap", 230.0, "Other"), at("B", 330.0, "Ionity"))
        assertEquals(listOf("A", "Gap", "B"), gap.plan.stops.map { it.at.charger.name })
        assertNull(gap.ownNetworksKm)
        // Only one kind.
        assertNull(plan(260.0, at("A", 130.0, "Ionity")).ownNetworksKm); assertNull(plan(260.0, at("A", 130.0, "Other")).ownNetworksKm)
    }

    @Test fun anotherStopLeavesTheOnesBeforeItAlone() {
        val stations = (1..34).map { i ->
            val op = if (i % 5 == 3) "Ionity" else "Other"
            Candidate(Charger("S$i", 0.0, 0.0, 0.0, null, 150.0, true, false, op), i * 22.0, 1.0)
        }
        val r = Planned.start(road(760.0), input.copy(preferred = setOf("Ionity")), dest, true).withStations(stations)
        assertTrue(r.plan.reachable)
        assertTrue(r.plan.stops.size >= 4)
        r.plan.stops[3].alternatives.forEach { pick ->
            val changed = r.copy(next = 4).withStop(3, pick)
            assertEquals(r.plan.stops.take(3), changed.plan.stops.take(3))
            assertEquals(pick, changed.plan.stops[3].at)
            assertEquals(3, changed.next)
        }
    }

    private fun strong(name: String, km: Double) = Candidate(Charger(name, 0.0, 0.0, 0.0, 8, 300.0, true, false, name), km, 1.0)
    /** The routing service: on the other side of the motorway for [far], next to the road for all others. */
    private fun service(asked: MutableList<List<String>>, vararg far: String): suspend (Road, List<Candidate>) -> List<Candidate>? = { _, c ->
        asked += c.map { it.charger.name }
        c.map { if (it.charger.name in far) it.copy(detourKm = 30.0, roadMin = 18.0) else it.copy(detourKm = 0.5, roadMin = 1.0) }
    }

    @Test fun aStopWithALongWayThereIsReplaced() = kotlinx.coroutines.runBlocking {
        val r = start(230.0).withStations(listOf(strong("Right side", 120.0), strong("Other side", 130.0)))
        assertEquals("Other side", r.plan.stops.single().at.charger.name)
        val asked = mutableListOf<List<String>>()
        val real = r.checked(service(asked, "Other side"))
        assertEquals("Right side", real.plan.stops.single().at.charger.name)
        assertEquals(1.0, real.plan.stops.single().at.detourMin, 0.0)
        // Both in one question.
        assertEquals(listOf(setOf("Right side", "Other side")), asked.map { it.toSet() })
        assertSame(real, real.checked { _, _ -> error("everything is known") })
    }

    @Test fun aStopChosenByHandStaysWithItsRealWay() = kotlinx.coroutines.runBlocking {
        val other = strong("Other side", 130.0)
        val r = start(230.0).withStations(listOf(strong("Right side", 120.0), other)).withStop(0, other).checked(service(mutableListOf(), "Other side"))
        assertEquals("Other side", r.plan.stops.single().at.charger.name)
        assertEquals(18.0, r.plan.stops.single().at.detourMin, 0.0)
        assertEquals(r.plan.driveMin + 18.0 + r.plan.stops.single().chargeMin, r.plan.totalMin, 0.001)
    }

    @Test fun withoutAnAnswerThePlanStays() = kotlinx.coroutines.runBlocking {
        val r = start(230.0).withStations(listOf(strong("A", 120.0), strong("B", 130.0)))
        assertSame(r, r.checked { _, _ -> null })
        // Never more than three questions, also when every new stop is a long way off.
        var n = 0
        start(230.0).withStations((1..100).map { strong("S$it", 50.0 + it) }).checked { _, c -> n++; c.map { it.copy(roadMin = 60.0) } }
        assertTrue("$n", n in 1..3)
    }

    @Test fun combustionIsUnchanged() {
        val r = start(900.0, electric = false)
        assertEquals(Stations.NOT_NEEDED, r.stations)
        assertTrue(r.plan.reachable); assertTrue(r.plan.stops.isEmpty())
        assertEquals(900.0, r.plan.distanceKm, 0.01)
        assertEquals(80.0, r.plan.arriveSoc, 0.01)
    }
}
