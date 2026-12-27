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

    private val ionity = input.copy(preferred = setOf("Ionity"))
    private fun liked(name: String, along: Double, kw: Double = 150.0) = cand(name, along, kw, "Ionity")
    private fun names(p: TripPlan) = p.stops.map { it.at.charger.name }

    @Test fun chargesEarlierForAPreferredNetwork() {
        // Reach 162 km: "Near" lies in its first half, and from there the car still gets to the destination.
        val cands = listOf(liked("Near", 75.0), cand("Late", 150.0))
        val p = RoutePlanner.plan(road(230.0), cands, ionity)
        assertTrue(p.reachable)
        assertEquals(listOf("Near"), names(p))
        assertEquals("Late", p.stops.single().alternatives.single().charger.name)
        // Without a preferred network nothing changes.
        assertEquals(listOf("Late"), names(RoutePlanner.plan(road(230.0), cands, input)))
        assertEquals(RoutePlanner.plan(road(230.0), cands, input), RoutePlanner.plan(road(230.0), cands, input.copy(preferred = setOf("Tesla"))))
    }

    private val only = ionity.copy(only = true)

    @Test fun onlyTheChosenNetworksAreUsed() {
        // "Late" would be the better place, and without a stop more.
        val cands = listOf(liked("Near", 60.0), liked("Mid", 130.0), cand("Late", 150.0), liked("End", 280.0), cand("Far", 290.0))
        val p = RoutePlanner.plan(road(400.0), cands, only)
        assertTrue(p.reachable)
        assertTrue(names(p).toString(), names(p).all { it in setOf("Near", "Mid", "End") })
        assertTrue(p.stops.flatMap { it.alternatives }.all { it.charger.operator == "Ionity" })
    }

    @Test fun withoutTheChosenNetworksTheDestinationIsOutOfReach() {
        val cands = listOf(liked("Near", 60.0), cand("Late", 150.0), cand("Far", 290.0))
        val p = RoutePlanner.plan(road(400.0), cands, only)
        assertFalse(p.reachable); assertEquals(listOf("Near"), names(p))
        assertFalse(RoutePlanner.plan(road(400.0), cands, input.copy(only = true)).reachable)
        // The same route with others where it has to be.
        assertTrue(RoutePlanner.plan(road(400.0), cands, only.copy(only = false)).reachable)
        // Close enough without any stop: the networks do not matter.
        assertTrue(RoutePlanner.plan(road(100.0), emptyList(), only).reachable)
    }

    @Test fun onlyTheChosenNetworksAreAlsoTakenFurtherFromTheRoad() {
        val off = liked("Off", 280.0).copy(detourKm = 10.0)
        val cands = listOf(liked("Near", 60.0), liked("Mid", 130.0), off)
        assertEquals(listOf("Mid", "Off"), names(RoutePlanner.plan(road(400.0), cands, only)))
        // Not when those next to the road will do, and not when others are allowed.
        assertEquals(listOf("Mid", "End"), names(RoutePlanner.plan(road(400.0), cands + liked("End", 275.0), only)))
        assertEquals(listOf("Mid", "Late"), names(RoutePlanner.plan(road(400.0), cands + cand("Late", 270.0), only.copy(only = false))))
    }

    @Test fun saysHowFarTheChosenNetworksReach() {
        // Nothing after 280 km: from there 65 % are 162 km, less the way back to the road.
        val cands = listOf(liked("Mid", 130.0), liked("Off", 280.0).copy(detourKm = 10.0), cand("Other", 400.0))
        val p = RoutePlanner.plan(road(600.0), cands, only)
        assertFalse(p.reachable); assertEquals(listOf("Mid", "Off"), names(p))
        assertEquals(437.5, p.reachKm!!, 0.01)
        assertEquals(null, RoutePlanner.plan(road(100.0), cands, only).reachKm)
    }

    @Test fun preferredNetworkNeverCostsAnotherStop() {
        val cands = listOf(liked("Near", 75.0), cand("Late", 150.0), cand("Later", 230.0))
        assertEquals(listOf("Late"), names(RoutePlanner.plan(road(300.0), cands, ionity)))
    }

    @Test fun preferredStopDoesNotPushOutALaterOne() {
        // By "Near" the second stop would have to be "Between" instead of the preferred "Far".
        val cands = listOf(liked("Near", 70.0), cand("Late", 150.0), cand("Between", 225.0), liked("Far", 300.0))
        assertEquals(listOf("Late", "Far"), names(RoutePlanner.plan(road(380.0), cands, ionity)))
    }

    @Test fun preferredStopMayTakeAQuarterOfAnHourLonger() {
        fun first(kw: Double) = names(RoutePlanner.plan(road(230.0), listOf(liked("Near", 75.0, kw), cand("Late", 150.0)), ionity))
        assertEquals(listOf("Near"), first(50.0))
        assertEquals(listOf("Late"), first(22.0))
    }

    @Test fun noStopForAFewPercent() {
        // 5 km after the start the battery is nearly as full as it may get.
        val p = RoutePlanner.plan(road(165.0), listOf(liked("Start", 5.0), cand("Late", 150.0)), ionity)
        assertEquals(listOf("Late"), names(p))
    }

    @Test fun unreachableDestinationKeepsTheFirstPlan() {
        val p = RoutePlanner.plan(road(600.0), listOf(liked("Near", 75.0), cand("Late", 150.0)), ionity)
        assertFalse(p.reachable)
        assertEquals(listOf("Late"), names(p))
    }

    @Test fun aPreferredStationIsAlwaysAmongTheOthers() {
        val late = (0..5).map { cand("Late $it", 140.0 + it) }
        val p = RoutePlanner.plan(road(300.0), late + liked("Nearer", 40.0) + liked("Near", 60.0), ionity)
        val others = p.stops.first().alternatives.map { it.charger.name }
        assertEquals(listOf("Late 4", "Late 3", "Late 2", "Near"), others)
        val plain = RoutePlanner.plan(road(300.0), late + liked("Near", 60.0), input)
        assertEquals(listOf("Late 4", "Late 3", "Late 2", "Late 1"), plain.stops.first().alternatives.map { it.charger.name })
    }

    @Test fun chosenStopIsNeverSwapped() {
        val cands = listOf(liked("Near", 75.0), cand("Late", 150.0))
        assertEquals(listOf("Late"), names(RoutePlanner.plan(road(230.0), cands, ionity, mapOf(0 to cands[1]))))
    }

    @Test fun longRouteWithManyStationsIsPlannedQuickly() {
        val km = DoubleArray(1001) { it.toDouble() }
        val energy = RouteEnergy(km, DoubleArray(1001) { it * 0.2 + kotlin.math.sin(it / 9.0) * 0.4 })
        val cands = (0 until 600).map { if (it % 12 == 0) liked("P$it", 1.0 + it * 1.66) else cand("S$it", 1.0 + it * 1.66) }
        val from = System.nanoTime()
        val p = RoutePlanner.plan(road(1000.0), cands, ionity.copy(energy = energy))
        val ms = (System.nanoTime() - from) / 1_000_000
        println("1000 km, 600 stations: $ms ms")
        assertTrue(p.reachable)
        assertTrue("took $ms ms", ms < 3000)
    }
}
