package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.domain.TripEnds.Source
import app.plumen.route.DayRoads
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EndCheckTest {
    @get:Rule val folder = TemporaryFolder()

    // Invented points along one meridian, 0.01° are about 1.1 km.
    private fun trip(n: Long, from: Double?, to: Double?, odo: Double, km: Double) = Trip(
        id = n, vehicleId = "v", startTs = n * 10_000, endTs = n * 10_000 + 1000, distanceKm = km, startOdo = odo, endOdo = odo + km,
        startLat = from, startLon = from?.let { 20.0 }, startAlt = from, endLat = to, endLon = to?.let { 20.0 }, endAlt = to,
    )
    private val way = trip(2, 10.0, 10.1, 100.0, 16.0)
    private fun ask(vararg trips: Trip, sure: Set<String> = emptySet()) = EndCheck.question(trips.toList(), TripEnds.resolve(trips.toList(), null, emptyList(), emptySet(), sure), trips.last())
    private fun unsure(trips: List<Trip>, results: List<EndCheck.Result>) = TripEnds.unsure(trips, null, emptyList(), emptyList(), EndCheck.sure(results))

    @Test fun theNoteGoesWhenTheRoadIsAsLongAsTheWay() {
        val r = ask(way)!!.answer(listOf(15.6, 19.0))
        assertEquals(15.6, r.roadKm!!, 0.0)
        assertTrue(r.arrived)
        assertNotNull(unsure(listOf(way), emptyList()))
        assertNull(unsure(listOf(way), listOf(r)))
        // The end itself stays the reported one.
        assertEquals(listOf(way), TripEnds.resolve(listOf(way), null, emptyList(), emptySet(), EndCheck.sure(listOf(r))))
    }

    @Test fun theNoteStaysWhenKilometresAreMissingOrTooMany() {
        val far = trip(2, 10.0, 10.6, 100.0, 110.0)
        // Drove on for 20 km, or took another way round: nobody can tell the two apart.
        for (road in listOf(90.0, 105.0)) {
            val r = ask(far)!!.answer(listOf(road))
            assertFalse(r.arrived)
            assertNotNull(unsure(listOf(far), listOf(r)))
        }
        assertFalse(ask(far)!!.answer(emptyList()).arrived)
        // A way round that is by chance as long as what was driven proves nothing.
        val r = ask(far)!!.answer(listOf(90.0, 110.0))
        assertEquals(90.0, r.roadKm!!, 0.0); assertEquals(110.0, r.nearKm!!, 0.0)
        assertFalse(r.arrived)
        assertNotNull(unsure(listOf(far), listOf(r)))
    }

    @Test fun theLimitIsAKilometreOrATwentieth() {
        assertTrue(EndCheck.fits(14.25, 15.0)); assertFalse(EndCheck.fits(14.24, 15.0))
        assertTrue(EndCheck.fits(15.75, 15.0)); assertFalse(EndCheck.fits(15.76, 15.0))
        assertTrue(EndCheck.fits(99.0, 100.0)); assertFalse(EndCheck.fits(98.9, 100.0)); assertFalse(EndCheck.fits(101.1, 100.0))
    }

    @Test fun theMileageSaysHowFarItWas() {
        // The history says 16 km, the mileage 17.
        assertEquals(17.0, ask(way.copy(endOdo = 117.0))!!.leg.km!!, 1e-9)
        assertEquals(16.0, ask(way.copy(startOdo = null))!!.leg.km!!, 1e-9)
        assertEquals(16.0, ask(way.copy(endOdo = null))!!.leg.km!!, 1e-9)
        // A mileage that runs backwards fits no place.
        assertNull(ask(way.copy(endOdo = 90.0)))
        // A start taken from the end before: what is in no trip belongs to the way, too.
        val before = trip(1, 9.98, 10.0, 97.0, 2.6)
        val open = way.copy(startLat = null, startLon = null)
        val q = ask(before, open)!!
        assertEquals(10.0, q.leg.from.lat, 0.0)
        assertEquals(16.4, q.leg.km!!, 1e-9)
    }

    @Test fun withoutBothPlacesThereIsNothingToAsk() {
        assertNull(ask(way.copy(startLat = null, startLon = null)))
        assertNull(ask(way.copy(endLat = null, endLon = null)))
        // The end before is itself not sure, so no start is taken from it.
        val before = trip(1, 9.8, 10.0, 70.0, 30.0)
        assertNull(ask(before, way.copy(startLat = null, startLon = null)))
    }

    @Test fun aCheckedEndIsAStartForTheNextTrip() {
        val next = trip(3, null, 10.2, 116.0, 14.0)
        val none = TripEnds.resolve(listOf(way, next), null)
        assertNull(none.last().startLat)
        val sure = EndCheck.sure(listOf(ask(way)!!.answer(listOf(16.0))))
        assertEquals(10.1, TripEnds.resolve(listOf(way, next), null, emptyList(), emptySet(), sure).last().startLat!!, 0.0)
        assertEquals(Source.REPORTED, TripEnds.sources(listOf(way, next), null, emptyList(), emptySet(), sure).getValue(way).first)
    }

    @Test fun aTripThatWentOnIsLookedAtAgain() {
        val r = ask(way)!!.answer(listOf(16.0))
        assertNotNull(unsure(listOf(way.copy(endTs = way.endTs + 600)), listOf(r)))
        val later = r.copy(endTs = r.endTs + 600)
        assertEquals(listOf(later), EndCheck.add(listOf(r), later))
    }

    @Test fun onlyKilometresAreKeptAndToldWithoutPlaces() {
        val all = listOf(EndCheck.Result(1, 2, 15.2, 15.0), EndCheck.Result(3, 4, 110.0, 90.0, 109.5), EndCheck.Result(5, 6, 12.0, null))
        assertEquals(all, EndCheck.decode(EndCheck.encode(all)))
        assertEquals(emptyList<EndCheck.Result>(), EndCheck.decode(null)); assertEquals(emptyList<EndCheck.Result>(), EndCheck.decode("x;y"))
        assertEquals(
            listOf("driven 12.00 km · by road no way known · note yes", "driven 110.00 km · by road 90.00 km, closest 109.50 km · note yes", "driven 15.20 km · by road 15.00 km, closest 15.00 km · note no"),
            EndCheck.summary(all),
        )
    }

    @Test fun aWayIsAskedForOnceAndNoAnswerIsNoResult() = runBlocking {
        var asked = 0; var net = false
        val store = DayRoads.Store(folder.newFolder("roads")) { _, _ -> asked++; if (net) listOf(DayRoads.Way(16.0, "abc")) else null }
        val leg = ask(way)!!.leg
        assertNull(store.ways(leg)); net = true
        assertEquals(16.0, store.ways(leg)!!.single().km, 0.0)
        // The page of the day asks for the same way.
        val day = DayPlan.legs(TripGroup(listOf(way)), DayPlan.stops(DayPlan.stations(TripGroup(listOf(way))).filterNotNull())).single()
        assertEquals(16.0, store.ways(day)!!.single().km, 0.0)
        assertEquals(2, asked)
    }
}
