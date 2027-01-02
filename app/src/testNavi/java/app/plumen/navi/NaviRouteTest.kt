package app.plumen.navi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NaviRouteTest {
    private fun step(m: Int, sec: Int, type: String, side: String, lat: Double, lon: Double, name: String = "", more: String = "", lanes: String = "") =
        """{"distance":$m,"duration":$sec,"name":"$name",$more"maneuver":{"type":"$type","modifier":"$side","location":[$lon,$lat]${if (type == "roundabout") ",\"exit\":2" else ""}},"intersections":[{"lanes":[$lanes]}]}"""
    private fun lane(way: String, good: Boolean) = """{"valid":$good,"indications":["$way"]}"""

    /** 1 km north, 1 km east to a charging stop, 1 km north. */
    private val north = 1 / 110.54
    private val json = """{"code":"Ok","routes":[{"geometry":"${line(0.0 to 0.0, north to 0.0, north to north, 2 * north to north)}","legs":[
        {"distance":2000,"steps":[${step(1000, 60, "depart", "", 0.0, 0.0)},
            ${step(1000, 120, "turn", "right", north, 0.0, "East Street", "\"ref\":\"B 1\",\"destinations\":\"A 7, , : Northport, , Westport, Southport\",", lane("left", false) + "," + lane("none", true))},
            ${step(0, 0, "arrive", "", north, north)}]},
        {"distance":1000,"steps":[${step(500, 30, "depart", "", north, north)}, ${step(500, 30, "new name", "straight", north * 1.5, north, "Other", lanes = lane("straight", true))}, ${step(0, 0, "arrive", "", 2 * north, north)}]}]}]}"""
    private val stop = NaviStop("Park", north, north, 80.0, 20)
    private val route = NaviRoute.parse(json, listOf(stop), "End", 2 * north, north)!!

    private fun line(vararg p: Pair<Double, Double>): String {
        val s = StringBuilder(); var la = 0L; var lo = 0L
        fun put(v: Long) { var x = if (v < 0) (v shl 1).inv() else v shl 1; while (x >= 0x20) { s.append(((x and 0x1f or 0x20) + 63).toInt().toChar()); x = x shr 5 }; s.append((x + 63).toInt().toChar()) }
        p.forEach { (a, b) -> val x = Math.round(a * 1e6); val y = Math.round(b * 1e6); put(x - la); put(y - lo); la = x; lo = y }
        return s.toString().replace("\\", "\\\\")
    }

    @Test fun onlyWhatTheDriverDoesIsAStep() {
        assertEquals(listOf(Turn.RIGHT, Turn.STOP, Turn.ARRIVE), route.steps.map { it.turn })
        val t = route.steps[0]
        assertEquals(1.0, t.km, 0.02)
        assertEquals("East Street", t.street); assertEquals("B 1", t.road); assertEquals("A 7, Northport, Westport", t.toward)
        assertEquals(listOf(false, true), t.lanes.map { it.good })
        assertEquals(emptyList<Turn>(), t.lanes[1].ways)
        assertEquals(2.0, route.stops.single().km, 0.03)
    }

    @Test fun theWayAheadCountsTheCharging() {
        val p = route.progress(0.5)
        assertEquals(Turn.RIGHT, p.next!!.turn); assertEquals(0.5, p.toNext, 0.02)
        assertEquals("Park", p.goal!!.name); assertEquals(2.5, p.goalMin, 0.05)
        assertEquals(3.5 + 20, p.restMin, 0.05)
        // At the stop, also a little behind it, nothing else comes next.
        val at = route.progress(2.01, done = 0)
        assertEquals(Turn.STOP, at.next!!.turn); assertEquals(0.0, at.toNext, 0.01); assertEquals("Park", at.goal!!.name)
        // After the stop.
        val q = route.progress(2.1)
        assertNull(q.goal); assertEquals(Turn.ARRIVE, q.next!!.turn); assertTrue(q.restMin < 1.0)
        assertTrue(route.progress(route.km - 0.01).arrived)
    }

    @Test fun nothingIsMadeUp() {
        assertNull(NaviRoute.parse("""{"code":"NoRoute"}""", emptyList(), "", 0.0, 0.0))
        assertNull(NaviRoute.parse("<html>", emptyList(), "", 0.0, 0.0))
        assertNull(levelAt(null, 0.0, 10.0, 46.0, 16.0))
        assertNull(levelAt(50.0, 0.0, 10.0, null, 16.0))
        assertEquals(46.0, levelAt(50.0, 5.0, 16.5, 46.0, 16.0)!!, 0.01)
    }
}
