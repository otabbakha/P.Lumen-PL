package app.plumen.navi

import app.plumen.route.RoutePoint
import app.plumen.route.Routing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drives that are played again: on the road, past a turn, through a tunnel and back beside the same road. */
class DriveTest {
    /** A road through places given in metres east and north, somewhere in the sea. */
    private fun road(vararg at: Pair<Int, Int>): List<RoutePoint> =
        Routing.withDistance(at.map { (e, n) -> n / 110_540.0 to e / 111_320.0 })

    private fun drive(f: Following, r: Replay): List<Spot?> = buildList { while (!r.over) add(r.next()?.let(f::next)) }

    @Test fun theCarStaysOnTheRoadWithABadPosition() {
        val road = road(0 to 0, 0 to 1000, 800 to 1000, 800 to 2000)
        val seen = drive(Following(road), Replay(road, { 14.0 }, off = { s -> (if (s % 2 == 0) 9.0 else -7.0) to (if (s % 3 == 0) -8.0 else 6.0) }))
        assertTrue(seen.all { it!!.km != null && !it.lost })
        // Never back by more than a position can be wrong.
        seen.zipWithNext().forEach { (a, b) -> assertTrue("${a!!.km} ${b!!.km}", b.km!! > a.km!! - 0.02) }
        assertEquals(road.last().km, seen.last()!!.km!!, 0.02)
    }

    @Test fun aWrongTurnIsSeenSoonButNotAtOnce() {
        val road = road(0 to 0, 0 to 1000, 800 to 1000)
        val driven = road(0 to 0, 0 to 2000)
        val seen = drive(Following(road), Replay(driven, { 14.0 }))
        val lost = seen.indexOfFirst { it!!.lost }
        // 1 km at 14 m/s, then the way it takes to be sure.
        assertTrue("$lost", lost in 73..82)
        assertTrue(seen.take(70).all { it!!.km != null })
        assertNull(seen[lost]!!.km)
    }

    @Test fun turningBackOnTheSameRoadIsLeavingIt() {
        val road = road(0 to 0, 0 to 2000)
        val seen = drive(Following(road), Replay(road(0 to 0, 0 to 1000, 5 to 1000, 5 to 0), { 12.0 }))
        assertTrue(seen.any { it!!.lost })
    }

    @Test fun behindATunnelItGoesOn() {
        val road = road(0 to 0, 0 to 6000)
        val seen = drive(Following(road), Replay(road, { 25.0 }, gaps = listOf(1.0..4.0)))
        assertTrue(seen.count { it == null } in 119..121)
        assertTrue(seen.filterNotNull().all { it.km != null && !it.lost })
        assertTrue(seen.filterNotNull().last().km!! > 5.9)
    }

    @Test fun aWayOutAndBackBesideItselfIsDrivenInOrder() {
        // To a charging stop and back on the same street.
        val road = road(0 to 0, 0 to 1000, 6 to 1000, 6 to 0, 500 to 0)
        val seen = drive(Following(road), Replay(road, { 10.0 }))
        seen.zipWithNext().forEach { (a, b) -> assertTrue("${a!!.km} ${b!!.km}", b.km!! - a.km!! in -0.01..0.06) }
    }

    @Test fun standingStillWithAJumpingPositionIsNotLeaving() {
        val f = Following(road(0 to 0, 0 to 1000))
        f.next(Fix(0.001, 0.0, 10.0, 0.0, 5.0, 0))
        repeat(30) { i -> assertFalse(f.next(Fix(0.001, 0.0008, 0.3, null, 25.0, 1000L * i)).lost) }
    }

    @Test fun theServiceIsAskedLessAndLess() {
        val a = Again()
        val times = (0L..3_600_000L step 1000).filter { t -> a.may(t).also { if (it) a.asked(t) } }
        assertEquals(0L, times[0])
        assertEquals(listOf(10_000L, 20_000L, 40_000L), times.zipWithNext { x, y -> y - x }.take(3))
        assertTrue("${times.size}", times.size <= 31)
    }
}
