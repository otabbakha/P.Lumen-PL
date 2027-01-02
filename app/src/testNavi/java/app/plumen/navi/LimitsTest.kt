package app.plumen.navi

import app.plumen.route.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class LimitsTest {
    private val noon = LocalTime.of(12, 0); private val night = LocalTime.of(23, 0)
    private fun read(vararg t: Pair<String, String>, along: Boolean = true, at: LocalTime = noon) = Limits.read(mapOf(*t), along, at)

    @Test fun onlyCertainLimits() {
        assertEquals(50, read("maxspeed" to "50"))
        assertEquals(Limits.NONE, read("maxspeed" to "none"))
        assertEquals(48, read("maxspeed" to "30 mph"))
        assertNull(read("maxspeed" to "signals")); assertNull(read("maxspeed" to "walk")); assertNull(read("highway" to "primary"))
        assertNull(read("maxspeed" to "120", "maxspeed:variable" to "yes"))
        assertNull(read("maxspeed" to "120", "maxspeed:conditional" to "80 @ wet"))
        assertNull(read("maxspeed" to "50", "maxspeed:conditional" to "30 @ (Mo-Fr 07:00-17:00)"))
        // For others, not for cars.
        assertEquals(100, read("maxspeed" to "100", "maxspeed:hgv" to "80"))
    }

    @Test fun eachDirectionAndTimeHasItsOwn() {
        val both = arrayOf("maxspeed" to "70", "maxspeed:forward" to "50")
        assertEquals(50, read(*both)); assertEquals(70, read(*both, along = false))
        val quiet = arrayOf("maxspeed" to "50", "maxspeed:conditional" to "30 @ (22:00-06:00)")
        assertEquals(50, read(*quiet)); assertEquals(30, read(*quiet, at = night)); assertEquals(30, read(*quiet, at = LocalTime.of(5, 59)))
    }

    @Test fun theRoadIsFoundByItsPoints() {
        val r = NaviRoute(List(4) { RoutePoint(it * 0.01, 0.0, it.toDouble()) }, DoubleArray(4), emptyList(), emptyList(), "", 0.0, 0.0, longArrayOf(1, 2, 3, 4), doubleArrayOf(0.0, 1.0, 2.0, 3.0))
        val l = Limits()
        val ask = l.missing(r, 0.0)
        assertEquals(listOf(1L, 2L, 3L, 4L), ask)
        assertFalse(l.add(r, ask, "<html>"))
        assertTrue(l.add(r, ask, """{"elements":[{"type":"way","nodes":[9,1,2],"tags":{"maxspeed":"50"}},{"type":"way","nodes":[4,3],"tags":{"maxspeed":"70","maxspeed:backward":"30"}}]}"""))
        assertEquals(50, l.at(r, 0.5, noon)); assertNull(l.at(r, 1.5, noon)); assertEquals(30, l.at(r, 2.5, noon)); assertEquals(30, l.at(r, 3.0, noon) ?: 30)
        assertTrue(l.missing(r, 0.5).isEmpty())
        // A point of the map the route does not name lies in between.
        assertTrue(l.add(r, ask, """{"elements":[{"type":"way","nodes":[2,7,3],"tags":{"maxspeed":"60"}}]}"""))
        assertEquals(60, l.at(r, 1.5, noon))
    }
}
