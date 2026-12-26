package app.plumen.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoadDirectionTest {
    private fun road(vararg p: RoutePoint) = Road(p.toList(), p.last().km, 1.0)

    @Test fun looksAlongTheFirstHundredMetres() {
        val start = RoutePoint(0.0, 0.0, 0.0)
        assertEquals(90.0, road(start, RoutePoint(0.0, 0.01, 1.1)).startsToward()!!, 0.1)
        assertEquals(270.0, road(start, RoutePoint(0.0, -0.01, 1.1)).startsToward()!!, 0.1)
        // A short way out of a car park does not count.
        assertEquals(0.0, road(start, RoutePoint(-0.0001, 0.0, 0.01), RoutePoint(0.01, 0.0, 1.2)).startsToward()!!, 0.1)
        assertNull(road(start).startsToward())
    }
}
