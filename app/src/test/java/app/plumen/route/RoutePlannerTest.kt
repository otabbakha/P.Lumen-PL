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
        // 180 km are left: a little more than 80 %, and no second stop.
        assertEquals(90.0, p.stops.single().departSoc, 0.01)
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

    private val ionity = input.copy(preferred = setOf("Ionity"), otherPrice = 0.79)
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

    @Test fun preferredNetworksAreAlsoTakenFurtherFromTheRoad() {
        val cands = listOf(liked("Near", 60.0), liked("Mid", 130.0), liked("Off", 280.0).copy(detourKm = 10.0), cand("Late", 270.0))
        assertEquals(listOf("Mid", "Off"), names(RoutePlanner.plan(road(400.0), cands, ionity)))
    }

    @Test fun preferredNetworkMayCostAnotherStop() {
        val cands = listOf(liked("Near", 75.0), cand("Late", 150.0), cand("Later", 230.0))
        assertEquals(listOf("Near", "Later"), names(RoutePlanner.plan(road(300.0), cands, ionity)))
        // Not when that takes too long.
        assertEquals(listOf("Late"), names(RoutePlanner.plan(road(300.0), listOf(liked("Near", 75.0, 22.0)) + cands.drop(1), ionity)))
    }

    @Test fun preferredStopDoesNotPushOutALaterOne() {
        // Both preferred ones, with one other in between.
        val cands = listOf(liked("Near", 70.0), cand("Late", 150.0), cand("Between", 225.0), liked("Far", 300.0))
        assertEquals(listOf("Near", "Between", "Far"), names(RoutePlanner.plan(road(380.0), cands, ionity)))
    }

    @Test fun preferredStopMayTakeLonger() {
        // 138 minutes on the road: a fifth of it is 27.
        fun first(min: Double) = names(RoutePlanner.plan(road(230.0), listOf(liked("Near", 75.0).copy(roadMin = min), cand("Late", 150.0).copy(roadMin = 0.0)), ionity))
        assertEquals(listOf("Near"), first(20.0))
        assertEquals(listOf("Late"), first(40.0))
    }

    private fun slow(name: String, along: Double, kw: Double?) = liked(name, along).let { it.copy(charger = it.charger.copy(maxKw = kw)) }

    @Test fun slowStationsOfThePreferredNetworkOnlyForAShortStop() {
        // 13 % at 50 kW, or at a station of unknown power, rather than another network.
        for (kw in listOf(50.0, null)) assertEquals(listOf("Own"), names(RoutePlanner.plan(road(195.0), listOf(slow("Own", 100.0, kw), cand("Other", 100.0)), ionity)))
        // Not an hour and a half at 22 kW.
        val own = slow("Own", 150.0, 22.0)
        val p = RoutePlanner.plan(road(300.0), listOf(own, cand("Other", 150.0)), ionity)
        assertEquals(listOf("Other"), names(p))
        // It can still be chosen, and is taken when there is nothing else.
        assertEquals(listOf(own), p.stops.single().alternatives)
        assertEquals(listOf("Own"), names(RoutePlanner.plan(road(300.0), listOf(own, cand("Other", 150.0)), ionity, mapOf(0 to own))))
        assertEquals(listOf("Own"), names(RoutePlanner.plan(road(300.0), listOf(own), ionity)))
    }

    @Test fun aFastStationOfThePreferredNetworkIsWorthTheWay() {
        val cands = listOf(slow("Slow", 140.0, 50.0).copy(roadMin = 0.0), liked("Fast", 140.0, 300.0).copy(roadMin = 10.0), cand("Other", 140.0).copy(roadMin = 0.0))
        assertEquals(listOf("Fast"), names(RoutePlanner.plan(road(300.0), cands, ionity)))
    }

    @Test fun ninetyPercentCloseAGapMoreThanOnce() {
        // 175 km between the preferred stations, 162 km with 80 %; others everywhere.
        val cands = listOf(150.0, 325.0, 500.0).map { liked("L${it.toInt()}", it) } + (30..640 step 20).map { cand("O$it", it.toDouble()) }
        val p = RoutePlanner.plan(road(650.0), cands, ionity)
        assertEquals(listOf("L150", "L325", "L500"), names(p))
        assertEquals(listOf(true, true, false), p.stops.map { it.more })
        assertTrue(p.stops.all { it.departSoc <= 90.0 })
    }

    @Test fun oneStopAtAnotherNetworkWhereThereIsNoWayWithout() {
        // 250 km without a preferred station: one other stop, no more than it takes to the next preferred one.
        val cands = listOf(liked("A", 140.0), liked("B", 390.0)) + (20..530 step 10).map { cand("O$it", it.toDouble()) }
        val p = RoutePlanner.plan(road(540.0), cands, ionity)
        assertEquals(1, foreign(p).size)
        assertEquals("A", names(p).first()); assertEquals("B", names(p).last())
        // Hardly more than the reserve is left there.
        assertTrue(p.stops.last().arriveSoc in 15.0..20.01)
    }

    @Test fun fiveMinutesAreNotWorthTenEuros() {
        val dear = NetworkPrice("Dear", "Dear", 0.89); val fair = NetworkPrice("Fair", "Fair", 0.55)
        // No preferred station on the way: the price decides between the others.
        val cands = listOf(cand("Dear", 150.0, op = "Dear").copy(roadMin = 0.0), cand("Fair", 150.0, op = "Fair").copy(roadMin = 5.0))
        fun plan(prices: List<NetworkPrice>) = RoutePlanner.plan(road(300.0), cands + liked("Far away", 295.0), ionity.copy(prices = prices))
        assertEquals(listOf("Dear"), names(plan(emptyList())))
        val p = plan(listOf(dear, fair))
        assertEquals(listOf("Fair"), names(p))
        assertEquals(p.stops.single().kwh * 0.55, p.stops.single().cost, 1e-9)
        // A cheap price does not take the place of a preferred network.
        assertEquals(listOf("Own"), names(RoutePlanner.plan(road(300.0), cands + liked("Own", 150.0).copy(roadMin = 0.0), ionity.copy(prices = listOf(fair)))))
    }

    @Test fun whatAKwhCosts() {
        val i = ionity.copy(prices = listOf(NetworkPrice("IONITY GmbH", "IONITY GmbH", 0.39), NetworkPrice("Fair", "Fair", 0.55)))
        assertEquals(0.39, i.price(liked("Ionity", 0.0).charger), 0.0)
        assertEquals(0.55, i.price(cand("Fair \u00b7 Park", 0.0, op = "Fair").charger), 0.0)
        assertEquals(0.79, i.price(cand("Other", 0.0).charger), 0.0)
        assertEquals(0.5, ionity.price(liked("Ionity", 0.0).charger), 0.0)
        // Without a preferred network the same everywhere, as before.
        assertEquals(0.5, i.copy(preferred = emptySet()).price(cand("Fair", 0.0, op = "Fair").charger), 0.0)
    }

    @Test fun noStopForAFewPercent() {
        // 5 km after the start the battery is nearly as full as it may get.
        val p = RoutePlanner.plan(road(200.0), listOf(liked("Start", 5.0), cand("Late", 150.0)), ionity)
        assertEquals(listOf("Late"), names(p))
    }

    @Test fun unreachableDestinationKeepsTheFirstPlan() {
        val p = RoutePlanner.plan(road(600.0), listOf(liked("Near", 75.0), cand("Late", 150.0)), ionity)
        assertFalse(p.reachable)
        assertEquals(listOf("Late"), names(p))
    }

    @Test fun aPreferredStationIsAlwaysAmongTheOthers() {
        val late = (0..5).map { cand("Late $it", 140.0 + it) }
        val p = RoutePlanner.plan(road(300.0), late + liked("Nearer", 40.0, 22.0) + liked("Near", 60.0, 22.0), ionity)
        val others = p.stops.first().alternatives.map { it.charger.name }
        assertEquals(listOf("Late 4", "Late 3", "Late 2", "Near"), others)
        val plain = RoutePlanner.plan(road(300.0), late + liked("Near", 60.0), input)
        assertEquals(listOf("Late 4", "Late 3", "Late 2", "Late 1"), plain.stops.first().alternatives.map { it.charger.name })
    }

    @Test fun aStopChosenAfterASlowOneStaysInThePlan() {
        // 175 km between them: that takes more than the usual 80 % at the slow station.
        val first = slow("Slow", 150.0, 50.0); val far = liked("Far", 325.0)
        val p = RoutePlanner.plan(road(480.0), listOf(first, liked("Mid", 300.0), far), ionity, mapOf(0 to first, 1 to far))
        assertEquals(listOf("Slow", "Far"), names(p))
        assertTrue(p.stops.first().more); assertTrue(p.stops.first().departSoc in 80.0..90.0)
    }

    @Test fun chosenStopIsNeverSwapped() {
        val cands = listOf(liked("Near", 75.0), cand("Late", 150.0))
        assertEquals(listOf("Late"), names(RoutePlanner.plan(road(230.0), cands, ionity, mapOf(0 to cands[1]))))
    }

    /** Preferred stations up to a border, others all the way. */
    private val border = listOf(100.0, 160.0, 230.0, 290.0, 300.0).map { liked("L${it.toInt()}", it) } + (30..590 step 20).map { cand("O$it", it.toDouble()) }

    private fun foreign(p: TripPlan) = p.stops.filter { it.at.charger.operator != "Ionity" }

    @Test fun preferredNetworksAsFarAsTheyGo() {
        val p = RoutePlanner.plan(road(600.0), border, ionity)
        assertTrue(p.reachable)
        // The last preferred stop is the last one before the border, and then only others.
        assertEquals("L300", names(p).filter { it.startsWith("L") }.last())
        assertTrue(names(p).toString(), names(p).dropWhile { it.startsWith("L") }.none { it.startsWith("L") })
        // At the last stop only what the rest of the way needs.
        assertEquals(15.0, p.arriveSoc, 0.01)
        val plain = RoutePlanner.plan(road(600.0), border, input)
        assertTrue(p.totalMin <= plain.totalMin + 36.0)
        assertTrue(foreign(p).sumOf { it.kwh } < plain.stops.sumOf { it.kwh } / 2)
    }

    @Test fun withoutChosenNetworksNothingChanges() {
        val p = RoutePlanner.plan(road(600.0), border, input)
        assertEquals(listOf("O150", "O310", "O470"), names(p))
        assertEquals(p, RoutePlanner.plan(road(600.0), border, input.copy(preferred = setOf("Tesla"))))
    }

    @Test fun aLittleMoreAtTheLastPreferredStopSavesAnother() {
        // From "End" 170 km are left: 68 % and the reserve, more than 80 %.
        val cands = listOf(liked("End", 150.0), cand("Other", 200.0), cand("Next", 250.0))
        val p = RoutePlanner.plan(road(320.0), cands, ionity)
        assertEquals(listOf("End"), names(p))
        assertTrue(p.stops.single().more)
        assertEquals(88.2, p.stops.single().departSoc, 0.01); assertEquals(20.0, p.arriveSoc, 0.01)
        // Never above 90 %, and never at another network.
        val far = RoutePlanner.plan(road(345.0), cands, ionity)
        assertEquals(2, far.stops.size); assertTrue(far.stops.none { it.more || it.departSoc > 80.0 })
        val other = RoutePlanner.plan(road(320.0), listOf(cand("End", 150.0), cand("Next", 250.0)), ionity)
        assertEquals(2, other.stops.size); assertTrue(other.stops.none { it.more })
        // The user's own wish counts when it is higher.
        assertFalse(RoutePlanner.plan(road(320.0), cands, ionity.copy(maxChargeSoc = 100)).stops.any { it.more })
    }

    @Test fun oneStopWithALittleMoreIsBetterThanTwo() {
        val cands = listOf(liked("Early", 20.0), liked("End", 150.0), liked("Later", 180.0), cand("Other", 200.0), cand("Next", 250.0))
        val p = RoutePlanner.plan(road(320.0), cands, ionity)
        assertEquals(listOf("End"), names(p))
        assertTrue(p.stops.single().more)
    }

    @Test fun afterMoreThanTheUsualLevelOnlyStationsThatCanBeChosen() {
        // "Far" is slow: only a way out, also at the preferred network.
        val cands = listOf(liked("End", 150.0), cand("Next", 200.0), cand("O1", 316.0), cand("O2", 317.0), liked("Far", 315.0, 22.0))
        val p = RoutePlanner.plan(road(470.0), cands, ionity)
        assertTrue(p.stops[0].more); assertEquals(2, p.stops.size)
        val others = p.stops[1].alternatives
        assertTrue(others.isNotEmpty())
        others.forEach { o -> assertEquals(o, RoutePlanner.plan(road(470.0), cands, ionity, mapOf(0 to p.stops[0].at, 1 to o)).stops[1].at) }
    }

    @Test fun aSlowStopChosenByHandLeavesTheUsualLimitForTheRest() {
        // After the slow stop the preferred station may be far out of the way, the other one next to the road.
        val slow = cand("Slow", 100.0, 22.0)
        fun rest(min: Double) = names(RoutePlanner.plan(road(330.0), listOf(slow, cand("Other", 230.0).copy(roadMin = 0.0), liked("Own", 230.0).copy(roadMin = min)), ionity, mapOf(0 to slow)))
        assertEquals(listOf("Slow", "Own"), rest(10.0))
        assertEquals(listOf("Slow", "Other"), rest(70.0))
    }

    @Test fun afterAGapThePreferredNetworkComesBack() {
        // Between 130 and 330 km there is no preferred station.
        val cands = listOf(liked("A", 130.0), cand("Gap", 230.0), liked("B", 330.0), cand("End", 400.0))
        val p = RoutePlanner.plan(road(480.0), cands, ionity)
        assertEquals(listOf("A", "Gap", "B"), names(p))
        // In between only as much as it takes to the next preferred one: 100 km, the ways off the road, the reserve and 5 %.
        assertEquals(60.4, p.stops[1].departSoc, 0.01); assertEquals(20.0, p.stops[2].arriveSoc, 0.01)
    }

    @Test fun aShortStopCountsWhereItSavesAnother() {
        // The car starts with 80 %: at "Early" only 8 % go in, but with them it gets to "Later".
        val cands = listOf(liked("Early", 20.0), cand("Other", 100.0), liked("Later", 180.0))
        val p = RoutePlanner.plan(road(300.0), cands, ionity)
        assertEquals(listOf("Early", "Later"), names(p))
        // Not where it saves none.
        assertEquals(listOf("Later"), names(RoutePlanner.plan(road(260.0), listOf(liked("Early", 20.0), liked("Later", 150.0)), ionity)))
    }

    @Test fun aLastPreferredStationCloseByIsNoExtraStop() {
        val cands = listOf(liked("L1", 150.0), liked("L2", 154.0), cand("O", 300.0))
        assertEquals(1, names(RoutePlanner.plan(road(400.0), cands, ionity)).count { it.startsWith("L") })
    }

    @Test fun chargingAboveEightyPercentIsSlow() {
        // 5 kWh each from a fast charger, without the 5 minutes to plug in.
        fun min(from: Double, to: Double) = RoutePlanner.chargeMinutes(from, to, 50.0, 150.0) - 5
        assertEquals(4, min(70.0, 80.0)); assertEquals(12, min(80.0, 90.0)); assertEquals(16, min(70.0, 90.0))
        // A slow one stays as slow as it is.
        assertEquals(RoutePlanner.chargeMinutes(70.0, 80.0, 50.0, 22.0), RoutePlanner.chargeMinutes(80.0, 90.0, 50.0, 22.0))
    }

    private fun at(name: String, along: Double, kw: Double?, points: Int?, near: Int = 0, op: String = name) =
        Candidate(Charger(name, 0.0, 0.0, 0.0, points, kw, true, false, op, near = near), along, 1.0)

    @Test fun strongStationsComeBeforeSlowOnes() {
        // The slow ones are further along the road and used to be taken for that.
        val cands = listOf(at("Strong", 130.0, 150.0, 4), at("Slow", 150.0, 50.0, 4), at("Nobody knows", 155.0, null, 4))
        val p = RoutePlanner.plan(road(230.0), cands, input)
        assertEquals(listOf("Strong"), names(p))
        assertEquals(listOf("Nobody knows", "Slow"), p.stops.single().alternatives.map { it.charger.name })
        // Also within the preferred network.
        val own = cands.map { it.copy(charger = it.charger.copy(operator = "Ionity")) }
        assertEquals(listOf("Strong"), names(RoutePlanner.plan(road(230.0), own, ionity)))
    }

    @Test fun aSlowStationIsBetterThanNone() {
        for (kw in listOf(50.0, null)) {
            val p = RoutePlanner.plan(road(230.0), listOf(at("Only", 150.0, kw, 1)), input)
            assertTrue(p.reachable); assertEquals(listOf("Only"), names(p))
            // What speaks against a station is never part of the time shown.
            assertEquals(p.driveMin + p.stops.single().chargeMin + 1.2, p.totalMin, 0.001)
        }
    }

    @Test fun placesWithSeveralChargePointsAreWorthAFewMinutes() {
        val few = at("Two", 150.0, 300.0, 2); val many = at("Eight", 145.0, 300.0, 8)
        assertEquals(listOf("Eight"), names(RoutePlanner.plan(road(230.0), listOf(few, many), input)))
        assertEquals(listOf("Eight"), names(RoutePlanner.plan(road(230.0), listOf(few, many.copy(roadMin = 4.0)), input)))
        assertEquals(listOf("Two"), names(RoutePlanner.plan(road(230.0), listOf(few.copy(roadMin = 0.0), many.copy(roadMin = 8.0)), input)))
    }

    @Test fun theRealWayCounts() {
        // Next to the road, but on the other side of the motorway.
        val other = at("Other side", 130.0, 300.0, 8); val right = at("Right side", 120.0, 300.0, 8)
        assertEquals(listOf("Other side"), names(RoutePlanner.plan(road(230.0), listOf(other, right), input)))
        val known = other.copy(detourKm = 28.0, roadMin = 17.0)
        val p = RoutePlanner.plan(road(230.0), listOf(known, right), input)
        assertEquals(listOf("Right side"), names(p))
        assertTrue(p.stops.single().alternatives.contains(known))
        // Chosen by hand it stays, with the time it takes.
        val chosen = RoutePlanner.plan(road(230.0), listOf(known, right), input, mapOf(0 to known))
        assertEquals(listOf("Other side"), names(chosen))
        assertEquals(chosen.driveMin + 17.0 + chosen.stops.single().chargeMin, chosen.totalMin, 0.001)
    }

    @Test fun oneStopLessCountsInTheWholeTime() {
        // With the first one near the end of the reach a single stop is enough.
        val cands = listOf(at("Many", 60.0, 300.0, 8), at("Few", 155.0, 300.0, 2), at("Late", 200.0, 300.0, 8))
        assertEquals(listOf("Few"), names(RoutePlanner.plan(road(310.0), cands, input)))
    }

    @Test fun somethingToEatOnlyDecidesBetweenEqualStations() {
        val food = 1 shl app.plumen.car.Nearby.FOOD.ordinal
        fun first(vararg c: Candidate) = names(RoutePlanner.plan(road(230.0), c.toList(), input)).single()
        assertEquals("Food", first(at("None", 150.0, 300.0, 8), at("Food", 145.0, 300.0, 8, food)))
        assertEquals("None", first(at("None", 150.0, 300.0, 8).copy(roadMin = 0.0), at("Food", 145.0, 300.0, 8, food).copy(roadMin = 2.0)))
        assertEquals("None", first(at("None", 150.0, 300.0, 8), at("Food", 145.0, 50.0, 8, food)))
    }

    @Test fun asksForTheStopsAndWhatCouldReplaceThem() {
        val cands = (1..40).map { at("S$it", it * 5.0, 300.0, 8) }
        val ask = RoutePlanner.toAsk(road(230.0), cands, input, emptyMap(), 6)
        assertEquals(6, ask.size); assertEquals(6, ask.toSet().size)
        assertEquals(RoutePlanner.plan(road(230.0), cands, input).stops.single().at, ask.first())
        // Fewer when there are no more.
        assertEquals(2, RoutePlanner.toAsk(road(230.0), listOf(at("A", 150.0, 300.0, 8), at("B", 140.0, 300.0, 8)), input, emptyMap(), 6).size)
    }

    @Test fun longRouteWithManyStationsIsPlannedQuickly() {
        val km = DoubleArray(1001) { it.toDouble() }
        val energy = RouteEnergy(km, DoubleArray(1001) { it * 0.2 + kotlin.math.sin(it / 9.0) * 0.4 })
        val cands = (0 until 600).map { if (it % 12 == 0) liked("P$it", 1.0 + it * 1.66) else cand("S$it", 1.0 + it * 1.66) }
        val from = System.nanoTime()
        val p = RoutePlanner.plan(road(1000.0), cands, ionity.copy(energy = energy))
        val ms = (System.nanoTime() - from) / 1_000_000
        println("1000 km, 600 stations: $ms ms")
        val asked = System.nanoTime()
        assertEquals(20, RoutePlanner.toAsk(road(1000.0), cands, ionity.copy(energy = energy), emptyMap(), 20).size)
        println("What to ask for: ${(System.nanoTime() - asked) / 1_000_000} ms")
        assertTrue(p.reachable)
        assertTrue("took $ms ms", ms < 3000)
    }
}
