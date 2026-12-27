package app.plumen.car

import app.plumen.domain.StopsDone
import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RoutePoint
import app.plumen.route.Stop
import app.plumen.route.TripPlan
import app.plumen.ui.Found
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.Stations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A made-up road of 300 km along the equator, stops at 100 and 200 km. */
class AutoRouteTest {
    private val perKm = 1 / 111.195
    private val road = Road((0..300).map { RoutePoint(0.0, it * perKm, it.toDouble()) }, 300.0, 180.0)
    private fun stop(km: Double, name: String) = Stop(Candidate(Charger(name, 0.0, km * perKm, 0.0, 4, 150.0, true, false), km, 0.0), 20.0 + km / 100, 70.0, 25, 25.0, 12.0, emptyList())
    private fun planned(next: Int = 0, reachable: Boolean = true) = Planned(
        TripPlan(road, listOf(stop(100.0, "A"), stop(200.0, "B")), 300.0, 180.0, 230.0, 34.0, reachable), emptyList(),
        PlanInput(startSoc = 80.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5),
        Found("Destination", "", 0.0, 300 * perKm), Stations.LOADED, next = next,
    )
    private fun at(km: Double, p: Planned = planned()) = AutoRoute.of(p, 0.0, km * perKm)

    @Test fun parkedAtAStopMeansOnTheWayToTheNextOne() {
        assertEquals(0, at(0.0)!!.target)
        assertEquals(21.0, at(0.0)!!.nextSoc!!, 0.01)
        assertEquals(1, at(99.2)!!.target)
        assertEquals(22.0, at(99.2)!!.nextSoc!!, 0.01)
        assertEquals(99.0, at(99.2)!!.drivenKm!!, 0.6)
        // After the last stop it is the level at the destination.
        assertEquals(2, at(200.5)!!.target)
        assertEquals(34.0, at(200.5)!!.nextSoc!!, 0.01)
    }

    @Test fun arrivedShowsNoRoute() = assertNull(at(299.5))

    @Test fun aPositionAwayFromTheRoadSaysNothing() {
        val r = AutoRoute.of(planned(), 1.0, 1.0)!!
        assertNull(r.drivenKm)
        assertEquals(0, r.target)
        assertEquals(0, AutoRoute.of(planned(), null, null)!!.target)
    }

    @Test fun theStopOpenedLastIsOnTheWay() {
        assertEquals(0, at(0.0, planned(next = 1))!!.target)
        assertEquals(1, at(0.0, planned(next = 2))!!.target)
    }

    @Test fun aStopThatIsDoneIsBehindTheCar() {
        val p = planned()
        val early = StopsDone(p.at).with(0, short = 10.0)
        val r = AutoRoute.of(p, null, null, early)!!
        assertEquals(1, r.target)
        assertEquals("left with less than planned", 12.0, r.nextSoc!!, 0.01)
        assertNull("it would not get there", AutoRoute.of(p, null, null, early.copy(short = 30.0))!!.nextSoc)
        assertEquals("the plan charges there again", 34.0, r.arriveSoc!!, 0.01)
        assertEquals(24.0, AutoRoute.of(p, null, null, early.with(1, short = 10.0))!!.nextSoc!!, 0.01)
        val past = AutoRoute.of(p, null, null, StopsDone(p.at).with(0, short = null))!!
        assertNull("driven past without charging", past.nextSoc); assertEquals(true, past.unknown); assertEquals(34.0, past.arriveSoc!!, 0.01)
        assertNull(AutoRoute.of(p, null, null, StopsDone(p.at).with(1, short = null))!!.arriveSoc)
        assertEquals("another route", 0, AutoRoute.of(p, null, null, early.copy(at = p.at - 1))!!.target)
    }

    @Test fun outOfReachHasNoLevelAtTheDestination() {
        val r = at(250.0, planned(reachable = false))!!
        assertNull(r.arriveSoc)
        assertNull(r.nextSoc)
    }

    @Test fun aLongRouteIsShortenedFromTheStart() {
        assertEquals(listOf(0, 1, 2), shownStops(3, 0, 6))
        assertEquals(listOf(0, 1, 2, 3, 4, 8), shownStops(9, 0, 6))
        assertEquals(listOf(2, 3, 4, 5, 6, 8), shownStops(9, 2, 6))
        assertEquals(listOf(3, 4, 5, 6, 7, 8), shownStops(9, 8, 6))
    }
}
