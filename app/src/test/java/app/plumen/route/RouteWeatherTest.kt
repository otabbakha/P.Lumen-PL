package app.plumen.route

import app.plumen.car.Charger
import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteWeatherTest {
    /** Straight north from nowhere in particular, 1° of latitude is about 111.2 km. */
    private fun north(km: Double, kmh: Double = 100.0): Road {
        val points = (0..200).map { RoutePoint(km / 111.195 * it / 200, 0.0, km * it / 200) }
        return Road(points, km, km / kmh * 60)
    }
    private val calm = Air(15.0, 0.0, 0.0)
    private fun conditions(vararg h: Pair<Double, Double>, air: List<Air> = listOf(calm)) = RouteConditions(h.map { HeightAt(it.first, it.second) }, air)
    private val same: (Double) -> Double? = { 18.0 }
    private fun total(road: Road, c: RouteConditions, useAt: (Double) -> Double? = same) = RouteWeather.energy(road, 18.0, c, useAt).let { (e, i) ->
        assertEquals(i.base + i.extra, e.between(0.0, road.km), 1e-6)
        i
    }

    @Test fun flatAndCalmChangesNothing() {
        val i = total(north(100.0), conditions(1.0 to 50.0, 40.0 to 55.0, 99.0 to 48.0))
        assertEquals(18.0, i.base, 1e-9); assertEquals(0.0, i.extra, 1e-9)
        assertTrue(i.reasons.isEmpty())
    }

    @Test fun upCostsMoreThanDownBrings() {
        val up = total(north(40.0), conditions(1.0 to 100.0, 20.0 to 600.0, 39.0 to 1100.0))
        assertEquals(5.0, up.height, 1e-6)
        assertEquals(listOf(Influence.Reason.UPHILL), up.reasons)
        val down = total(north(100.0), conditions(1.0 to 600.0, 50.0 to 350.0, 99.0 to 100.0))
        assertEquals(-1.5, down.height, 1e-6)
        assertEquals(listOf(Influence.Reason.DOWNHILL), down.reasons)
    }

    /** Over a pass and back to the same height: only what goes beyond an ordinary road counts. */
    @Test fun passCountsOnlyBeyondOrdinaryHills() {
        val i = total(north(40.0), conditions(1.0 to 100.0, 20.0 to 1100.0, 39.0 to 100.0))
        assertEquals((1000 - 40 * 5) * 0.002, i.height, 1e-6)
        assertEquals(0.0, total(north(40.0), conditions(1.0 to 100.0, 20.0 to 250.0, 39.0 to 100.0)).height, 1e-6)
        // Noise, bridges and tunnels.
        assertEquals(0.0, total(north(40.0), conditions(1.0 to 100.0, 10.0 to 109.0, 20.0 to 100.0, 30.0 to 109.0, 39.0 to 100.0)).height, 1e-6)
    }

    /** Down all the way never makes the level on arrival look better than 15 % less consumption. */
    @Test fun gainsAreLimited() {
        val i = total(north(30.0), conditions(1.0 to 2000.0, 15.0 to 1000.0, 29.0 to 100.0))
        assertEquals(-0.15 * i.base, i.extra, 1e-6)
    }

    /** The long way down takes nothing away from the climb before it. */
    @Test fun climbBeforeALongDescentCostsInFull() {
        val (e, i) = RouteWeather.energy(north(40.0), 18.0, conditions(1.0 to 2000.0, 10.0 to 2300.0, 39.0 to 100.0), same)
        assertEquals(-0.15 * 7.2, i.extra, 1e-6); assertEquals(7.2 * 0.85, e.between(0.0, 40.0), 1e-6)
        // 300 m up without the 200 m of an ordinary road.
        assertEquals(1.8 + 1.1, e.between(0.0, 10.0), 1e-6)
    }

    /** A cold headwind first, then a tailwind that is worth too much: only the tailwind shrinks. */
    @Test fun onlySavingsShrink() {
        val c = conditions(1.0 to 0.0, 59.0 to 0.0, air = listOf(Air(15.0, 3.0, 0.0), Air(15.0, 25.0, 180.0)))
        val (e, i) = RouteWeather.energy(north(60.0), 18.0, c, same)
        assertEquals(-0.15 * i.base, i.extra, 1e-6)
        val alone = RouteWeather.energy(north(60.0), 18.0, c.copy(air = listOf(c.air[0], calm)), same).first
        assertEquals(alone.between(0.0, 30.0), e.between(0.0, 30.0), 1e-6)
    }

    @Test fun onlyTheWindAlongTheRoadCounts() {
        fun wind(from: Double, speed: Double = 8.0) = total(north(100.0), conditions(1.0 to 0.0, 99.0 to 0.0, air = listOf(Air(15.0, speed, from))))
        val head = wind(0.0); val tail = wind(180.0)
        assertTrue(head.wind > 2 && head.wind < 6)
        assertTrue(tail.wind < 0 && -tail.wind < head.wind)
        assertEquals(0.0, wind(90.0).wind, 0.01)
        assertEquals(listOf(Influence.Reason.HEADWIND), head.reasons); assertEquals(listOf(Influence.Reason.TAILWIND), tail.reasons)
        // A storm: at most 40 % more.
        assertEquals(0.40 * 18, wind(0.0, 40.0).extra, 1e-6)
    }

    @Test fun eachPartHasItsOwnTemperature() {
        val road = north(60.0)
        val c = conditions(1.0 to 0.0, 59.0 to 0.0, air = listOf(Air(15.0, 0.0, 0.0), Air(0.0, 0.0, 0.0)))
        val (e, i) = RouteWeather.energy(road, 18.0, c) { t -> if (t < 5) 24.0 else 18.0 }
        assertEquals(1.8, i.temperature, 1e-6); assertEquals(listOf(Influence.Reason.TEMPERATURE), i.reasons); assertEquals(7.5, i.tempC, 1e-9)
        assertEquals(5.4, e.between(0.0, 30.0), 1e-6); assertEquals(7.2, e.between(30.0, 60.0), 1e-6)
        // No own trips yet: nothing is known about other temperatures.
        assertEquals(0.0, total(road, c) { null }.extra, 1e-9)
    }

    @Test fun atMostTwoReasonsInTheDirectionOfTheSum() {
        val i = Influence(18.0, temperature = 2.0, height = -1.0, wind = 3.0, tempC = 2.0)
        assertEquals(listOf(Influence.Reason.HEADWIND, Influence.Reason.TEMPERATURE), i.reasons)
        assertEquals(listOf(Influence.Reason.HEADWIND), i.copy(temperature = 0.2, height = 0.1).reasons)
    }

    @Test fun startAndDestinationAreNeverSent() {
        for (km in listOf(5.0, 12.0, 100.0, 900.0)) {
            val road = north(km)
            val heights = RouteWeather.heightPoints(road); val air = RouteWeather.airPoints(road)
            assertTrue(heights.size in 2..100 && air.size in 1..20)
            (heights + air).forEach { assertTrue("$km ${it.km}", it.km >= 0.99 && it.km <= km - 0.99) }
        }
        assertEquals(20, RouteWeather.airPoints(north(900.0)).size)
        // A round trip passes its start again: also left out there.
        val round = Road(Routing.withDistance((0..100).map { (if (it <= 50) it else 100 - it) / 500.0 to 0.0 }), 22.0, 20.0)
        (RouteWeather.heightPoints(round) + RouteWeather.airPoints(round)).forEach { assertTrue(it.lat * 111 >= 0.99) }
        assertTrue(RouteWeather.heightPoints(north(1.5)).isEmpty())
    }

    @Test fun pointsAreRounded() {
        val p = listOf(RoutePoint(1.23456, -2.34567, 0.0), RoutePoint(3.0, 4.0, 1.0))
        assertTrue(RouteWeather.heightUrl(p).endsWith("latitude=1.235,3.000&longitude=-2.346,4.000"))
        assertTrue("latitude=1.23,3.00&longitude=-2.35,4.00&" in RouteWeather.airUrl(p))
    }

    @Test fun readsTheAnswers() {
        val p = listOf(RoutePoint(1.0, 1.0, 10.0), RoutePoint(2.0, 1.0, 20.0))
        assertEquals(listOf(HeightAt(11.0, 38.0), HeightAt(22.0, 40.5)), RouteWeather.parseHeights("""{"elevation":[38.0,40.5]}""", p, 1.1))
        assertNull(RouteWeather.parseHeights("""{"elevation":[38.0]}""", p, 1.0))
        assertNull(RouteWeather.parseHeights("""{"elevation":[38.0,null]}""", p, 1.0))
        val one = """{"hourly":{"time":[3600,7200],"temperature_2m":[1.5,2.5],"wind_speed_10m":[3,4],"wind_direction_10m":[90,180]}}"""
        assertEquals(listOf(Air(2.5, 4.0, 180.0)), RouteWeather.parseAir(one, listOf(5500)))
        assertEquals(listOf(Air(1.5, 3.0, 90.0), Air(2.5, 4.0, 180.0)), RouteWeather.parseAir("[$one,$one]", listOf(3000, 9000)))
        assertNull(RouteWeather.parseAir(one, listOf(3600, 7200)))
        // Beyond the forecast.
        assertNull(RouteWeather.parseAir(one, listOf(99999)))
        assertNull(RouteWeather.parseAir("""{"error":true}""", listOf(3600)))
    }

    /** Only what was known before the trip counts, and only measured trips. */
    @Test fun checkComparesWithEarlierTrips() {
        val now = 1_700_000_000L
        fun trip(day: Int, km: Double, kwh: Double?, up: Double? = null, estimated: Boolean = false) =
            Trip(vehicleId = "car", startTs = now + day * 86400L, endTs = now + day * 86400L + 3600, distanceKm = km, kwh = kwh, kwhEstimated = estimated, temp = 10.0, avgSpeed = km, startAlt = up?.let { 100.0 }, endAlt = up?.let { 100 + it })
        val lines = RouteWeather.check(listOf(trip(1, 50.0, 9.0), trip(2, 40.0, 9.5, up = 200.0), trip(3, 20.0, 4.0), trip(4, 60.0, 20.0, estimated = true), trip(5, 60.0, null)))
        assertEquals(
            listOf(
                "40.0 km · 60 min · 40 km/h · 10 °C · 200 m · measured 9.50 kWh · expected 7.20 kWh, with height 8.20 kWh · from 50 km of earlier trips",
                "50.0 km · 60 min · 50 km/h · 10 °C · – m · measured 9.00 kWh · expected – kWh, with height – kWh · from – km of earlier trips",
            ),
            lines,
        )
    }

    // ---------- planning with it ----------

    private val input = PlanInput(startSoc = 50.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5)
    private fun fast(name: String, along: Double) = Candidate(Charger(name, 0.0, 0.0, 0.0, null, 150.0, true, false, name), along, 0.0)

    @Test fun evenEnergyPlansAsBefore() {
        val road = north(300.0)
        val c = listOf(fast("a", 60.0), fast("b", 140.0), fast("c", 230.0))
        assertEquals(RoutePlanner.plan(road, c, input), RoutePlanner.plan(road, c, input.copy(energy = RouteEnergy.even(300.0, 20.0))).copy())
    }

    @Test fun reachOverAHill() {
        val e = RouteEnergy(doubleArrayOf(0.0, 10.0, 20.0, 30.0), doubleArrayOf(0.0, 6.0, 4.0, 7.0))
        assertEquals(5.0, e.reach(0.0, 3.0), 1e-9)
        assertEquals(26.666, e.reach(0.0, 6.0), 0.01)
        assertTrue(e.reach(0.0, 7.0) > 30)
        assertEquals(6.0, e.needed(0.0, 20.0), 1e-9); assertEquals(4.0, e.between(0.0, 20.0), 1e-9)
        assertEquals(0.0, e.needed(10.0, 20.0), 1e-9)
    }

    /** Enough for the way as a whole, but not for the hill in it. */
    @Test fun reserveCountsOnTopOfTheHill() {
        val road = north(100.0)
        val hill = RouteEnergy(doubleArrayOf(0.0, 50.0, 100.0), doubleArrayOf(0.0, 18.0, 17.0))
        val plan = RoutePlanner.direct(road, input.copy(energy = hill))
        assertEquals(16.0, plan.arriveSoc, 1e-9); assertFalse(plan.reachable)
        // Empty on top: no level at the destination, even if the way down would bring it above zero again.
        val empty = RoutePlanner.direct(road, input.copy(startSoc = 35.0, energy = hill))
        assertEquals(-1.0, empty.arriveSoc, 1e-9); assertFalse(empty.reachable)
        val stop = RoutePlanner.plan(road, listOf(fast("a", 40.0)), input.copy(energy = hill))
        assertTrue(stop.reachable); assertEquals(1, stop.stops.size)
        assertEquals(50 - 14.4 * 2, stop.stops[0].arriveSoc, 1e-9)
    }
}
