package app.plumen.route

import app.plumen.car.Charger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetoursTest {
    /** 100 km straight to the north, a point each kilometre. */
    private val road = Road((0..100).map { RoutePoint(50.0 + it * 0.009, 10.0, it.toDouble()) }, 100.0, 60.0)
    private fun at(km: Double) = Candidate(Charger("S", 50.0 + km * 0.009, 10.001, 0.0, 4, 150.0, true, false, "S"), km, 0.4)

    private fun answer(vararg legs: Pair<Int, Int>) =
        """{"code":"Ok","routes":[{"distance":1,"duration":1,"legs":[${legs.joinToString(",") { (m, s) -> """{"distance":$m,"duration":$s,"steps":[]}""" }}]}]}"""

    @Test fun asksFromTheRoadBeforeToTheRoadBehind() {
        val p = Detours.places(road, listOf(at(50.0), at(5.0))).split(";")
        assertEquals(10, p.size)
        assertEquals(listOf("10.00000,50.27000", "10.00100,50.45000", "10.00000,50.63000", "10.00000,50.27000", "10.00000,50.63000"), p.take(5))
        // Not before the start.
        assertEquals("10.00000,50.00000", p[5])
    }

    @Test fun theExtraWayIsThereAndBackAgainstStayingOnTheRoad() {
        val s = listOf(at(50.0), at(60.0))
        val back = 40_000 to 1500
        val r = Detours.parse(answer(20_100 to 800, 48_000 to 1800, back, 40_000 to 1400, back, 20_000 to 700, 20_000 to 690, back, 40_000 to 1400), s)!!
        assertEquals(28.1, r[0].detourKm, 0.001); assertEquals(20.0, r[0].roadMin!!, 0.001)
        // Never less than nothing.
        assertEquals(0.0, r[1].detourKm, 0.0); assertEquals(0.0, r[1].roadMin!!, 0.0)
        assertEquals(s.map { it.charger }, r.map { it.charger })
    }

    @Test fun anythingElseIsNoAnswer() {
        assertNull(Detours.parse("""{"code":"TooBig","message":"Too many trace coordinates"}""", listOf(at(50.0))))
        assertNull(Detours.parse(answer(1 to 1, 2 to 2), listOf(at(50.0))))
    }

    @Test fun tellsTheSidesOfTheRoadApart() {
        assertEquals(1, Routing.side(road.points, 50.2, 50.45, 9.999))
        assertEquals(-1, Routing.side(road.points, 49.6, 50.45, 10.001))
        // Driving the other way it is the other side.
        val back = Routing.withDistance(road.points.reversed().map { it.lat to it.lon })
        assertEquals(-1, Routing.side(back, 50.0, 50.45, 9.999))
    }
}
