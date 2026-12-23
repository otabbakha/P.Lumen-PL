package app.plumen.route

import app.plumen.domain.DayPlan
import app.plumen.domain.DayPlan.Point
import app.plumen.route.DayRoads.Way
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DayRoadsTest {
    @get:Rule val folder = TemporaryFolder()

    // Invented points; 0.001° of latitude are about 111 m.
    private val a = Point(10.0, 20.0)
    private val b = Point(10.05, 20.0)
    private val leg = DayPlan.Leg(a, b, 30.0)
    private val ways = listOf(Way(40.0, "abc \\d"), Way(32.0, "xyz"))

    @Test fun aRoadHasToFitTheDrivenKilometres() {
        assertTrue(DayRoads.fits(33.0, 30.0)); assertFalse(DayRoads.fits(33.1, 30.0)); assertFalse(DayRoads.fits(26.9, 30.0))
        // On short trips one kilometre.
        assertTrue(DayRoads.fits(2.4, 1.5)); assertFalse(DayRoads.fits(2.6, 1.5))
    }

    @Test fun theFirstWayThatFitsIsTaken() {
        assertEquals("xyz", DayRoads.choose(ways, 30.0)?.line)
        assertEquals("abc \\d", DayRoads.choose(ways, 38.0)?.line)
        assertNull(DayRoads.choose(ways, 60.0)); assertNull(DayRoads.choose(emptyList(), 1.0))
    }

    @Test fun eachLegIsAskedOnlyOnce() = runBlocking {
        var asked = 0
        val dir = folder.root.resolve("roads")
        val store = DayRoads.Store(dir) { _, _ -> asked++; ways }
        assertNull(store.known(leg))
        assertEquals(ways, store.ways(leg)); assertEquals(ways, store.ways(leg))
        // Parked a few metres further, and after the app was opened again.
        val later = DayRoads.Store(dir) { _, _ -> asked++; ways }
        assertEquals(ways, later.ways(leg.copy(from = Point(10.0003, 20.0), km = 41.0)))
        assertEquals(1, asked)
        // The way back is another one.
        assertNull(later.known(DayPlan.Leg(b, a, 30.0)))
        later.ways(DayPlan.Leg(b, a, 30.0)); assertEquals(2, asked)
    }

    @Test fun noRoadIsKeptButNoAnswerIsNot() = runBlocking {
        var answer: List<Way>? = null
        var asked = 0
        val store = DayRoads.Store(folder.root.resolve("roads")) { _, _ -> asked++; answer }
        assertNull(store.ways(leg)); assertNull(store.known(leg))
        answer = emptyList()
        assertEquals(emptyList<Way>(), store.ways(leg)); assertEquals(emptyList<Way>(), store.ways(leg))
        assertEquals(2, asked)
    }

    @Test fun keptLegsDoNotWaitForASlowService() = runBlocking {
        val answer = kotlinx.coroutines.CompletableDeferred<List<Way>>()
        var wait = false
        val store = DayRoads.Store(folder.root.resolve("roads")) { _, _ -> if (wait) answer.await() else ways }
        store.ways(leg)
        wait = true
        val back = DayPlan.Leg(b, a, 30.0)
        val slow = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { store.ways(back) }
        assertEquals(ways, kotlinx.coroutines.withTimeout(5000) { store.ways(leg) })
        answer.complete(emptyList())
        assertEquals(emptyList<Way>(), slow.await()); assertEquals(emptyList<Way>(), store.known(back))
    }

    @Test fun readsTheAnswerWithItsAlternatives() {
        val json = """{"code":"Ok","routes":[{"distance":4200.0,"duration":300,"geometry":"_p~iF~ps|U"},{"distance":5100,"duration":400,"geometry":"x"}],"waypoints":[]}"""
        assertEquals(listOf(Way(4.2, "_p~iF~ps|U"), Way(5.1, "x")), Routing.parseWays(json))
        assertEquals(emptyList<Way>(), Routing.parseWays("""{"code":"NoRoute","message":"Impossible route between points"}"""))
        assertNull(Routing.parseWays("""{"code":"TooBig"}""")); assertNull(Routing.parseWays("<html>busy</html>")); assertNull(Routing.parseWays(""))
    }
}
