package app.plumen.route

import app.plumen.car.Charger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutePlannerTest {
    private fun road(km: Double) = Road(listOf(RoutePoint(0.0, 0.0, 0.0), RoutePoint(0.0, 1.0, km)), km, km / 100 * 60)
    private fun cand(name: String, along: Double, kw: Double = 150.0, op: String = name) =
        Candidate(Charger(name, 0.0, 0.0, 0.0, null, kw, true, false, op), along, 1.0)
    // 50 kWh, 20 kWh/100 km: 100 % = 250 km, 1 % = 2.5 km
    private val input = PlanInput(startSoc = 80.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5)

    @Test fun decodesPolyline() {
        // Google's documented example, precision 5
        val pts = Routing.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].first, 1e-6); assertEquals(-120.2, pts[0].second, 1e-6)
        assertEquals(43.252, pts[2].first, 1e-6); assertEquals(-126.453, pts[2].second, 1e-6)
    }

    @Test fun shortTripNeedsNoStop() {
        val p = RoutePlanner.plan(road(100.0), listOf(cand("A", 50.0)), input)
        assertTrue(p.reachable); assertTrue(p.stops.isEmpty())
        assertEquals(40.0, p.arriveSoc, 0.01)
    }

    @Test fun longTripStopsLateAndPrefersNetwork() {
        // reach with 80 % → 15 %: 162.5 km
        val cands = listOf(cand("Early", 40.0), cand("Late", 150.0), cand("Ionity Mid", 120.0, op = "Ionity"))
        val p = RoutePlanner.plan(road(300.0), cands, input.copy(preferred = setOf("Ionity")))
        assertTrue(p.reachable)
        assertEquals("Ionity Mid", p.stops.first().at.charger.name)
        assertTrue(p.stops.first().alternatives.any { it.charger.name == "Late" })
        assertEquals(80.0, p.stops.first().departSoc, 0.01)
    }

    @Test fun unreachableWithoutChargers() {
        val p = RoutePlanner.plan(road(400.0), emptyList(), input)
        assertFalse(p.reachable)
    }

    @Test fun chosenStationReplacesAutomaticOne() {
        val cands = listOf(cand("Early", 100.0), cand("Late", 150.0))
        val p = RoutePlanner.plan(road(300.0), cands, input, mapOf(0 to cands[0]))
        assertEquals("Early", p.stops.first().at.charger.name)
    }

    @Test fun lastStopChargesOnlyWhatIsNeeded() {
        // stop at 150 km, 50 km left: 20.2 % + 15 % reserve + 5 % = 40.2 %, not 80 %
        val p = RoutePlanner.plan(road(200.0), listOf(cand("Late", 150.0)), input)
        assertTrue(p.reachable)
        assertEquals(40.2, p.stops.single().departSoc, 0.01)
        assertEquals(20.0, p.arriveSoc, 0.01)
    }
}
