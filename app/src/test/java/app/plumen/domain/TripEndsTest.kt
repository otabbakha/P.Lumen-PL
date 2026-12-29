package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.domain.TripEnds.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripEndsTest {
    // Invented points along one meridian, 0.01° are about 1.1 km.
    private val home = 10.00; private val school = 10.01; private val work = 10.30
    private fun trip(n: Long, from: Double, to: Double?, odo: Double, km: Double) = Trip(
        id = n, vehicleId = "v", startTs = n * 10_000, endTs = n * 10_000 + 1000, distanceKm = km, startOdo = odo, endOdo = odo + km,
        startLat = from, startLon = 20.0, startAlt = from, endLat = to, endLon = to?.let { 20.0 }, endAlt = to,
    )
    private fun parked(lat: Double, odo: Double, at: Long?) = TripEnds.Parked(lat, 20.0, 5.0, at, odo)
    private val one = trip(1, home, home, 100.0, 1.2)
    private val two = trip(2, school, school, 101.2, 35.0)

    @Test fun theNextStartIsTheEndAndTheParkedCarTheLastOne() {
        val out = TripEnds.resolve(listOf(two, one), parked(work, 136.2, two.endTs + 60))
        assertEquals(listOf(2L, 1L), out.map { it.id })
        assertEquals(work, out[0].endLat!!, 0.0)
        assertEquals(school, out[1].endLat!!, 0.0)
        assertEquals(school, out[1].endAlt!!, 0.0)
    }

    @Test fun withoutAProofTheEndIsUnknown() {
        fun last(p: TripEnds.Parked?) = TripEnds.resolve(listOf(one, two), p).last().endLat
        assertNull(last(null))
        assertNull(last(parked(work, 136.2, two.endTs - 900))) // older than the end
        assertNull(last(parked(school, 136.2, two.endTs + 60))) // still where it started
        assertNull(last(parked(work, 150.0, two.endTs + 60))) // has gone on
        assertEquals(work, last(parked(work, 136.2, null))!!, 0.0)
        // kilometres are missing between the two
        assertNull(TripEnds.resolve(listOf(one, trip(2, school, null, 120.0, 5.0)), null).first().endLat)
    }

    @Test fun aRoundTripStaysOne() {
        val round = trip(1, home, home, 100.0, 12.0)
        val r = TripEnds.sources(listOf(round, trip(2, home, work, 112.0, 35.0)), null)
        assertEquals(Source.NEXT_START, r.getValue(round).first)
        assertEquals(home, r.getValue(round).second.endLat!!, 0.0)
    }

    @Test fun reportedEndsAreKept() {
        val real = trip(1, home, work, 100.0, 35.0)
        val short = trip(2, work, work, 135.0, 0.2)
        assertEquals(listOf(real, short), TripEnds.resolve(listOf(real, short), parked(home, 135.2, null)))
    }

    private fun charge(lat: Double, from: Long, odo: Double?) = app.plumen.db.Charge(vehicleId = "v", startTs = from, latitude = lat, longitude = 20.0, odometerKm = odo)
    private fun shown(trips: List<Trip>, vararg c: app.plumen.db.Charge) = TripEnds.resolve(trips, null, c.toList())

    @Test fun anEndPassedBeforeGivesWayToTheNextStart() {
        // Reported end 40 km before the place where the next trip starts a minute later.
        val long = trip(1, 10.0, 10.8, 100.0, 170.0).copy(endTs = 19_940)
        val next = trip(2, 11.16, 11.4, 270.0, 40.0)
        val out = TripEnds.sources(listOf(long, next), null)
        assertEquals(Source.NEXT_START, out.getValue(long).first)
        assertEquals(11.16, out.getValue(long).second.endLat!!, 0.0)
        // After an hour and a half, the charge there tells the same.
        val slow = long.copy(endTs = 14_600)
        assertEquals(11.16, shown(listOf(slow, next), charge(11.16, 14_700, 270.0)).first().endLat!!, 0.0)
    }

    @Test fun aFerryIsNoMistake() {
        // 40 km across the water in an hour and a half, with the same mileage.
        val there = trip(1, 10.0, 10.8, 100.0, 95.0).copy(endTs = 14_600)
        val on = trip(2, 11.16, 11.4, 195.0, 40.0)
        assertEquals(listOf(there, on), shown(listOf(there, on)))
        // Through a tunnel: 50 km in 35 minutes.
        val tunnel = there.copy(endTs = 20_000 - 35 * 60)
        val beyond = trip(2, 11.25, 11.4, 195.0, 40.0)
        assertEquals(listOf(tunnel, beyond), shown(listOf(tunnel, beyond)))
    }

    @Test fun aNextStartThatDoesNotSuitItsOwnDriveReplacesNothing() {
        // The next trip drives 5 km, but from its start to its end it is 40 km.
        val a = trip(1, 10.0, 10.8, 100.0, 170.0).copy(endTs = 19_940); val b = trip(2, 11.16, 10.8, 270.0, 5.0)
        assertEquals(Source.REPORTED, TripEnds.sources(listOf(a, b, trip(3, 10.8, 10.9, 275.0, 20.0)), null).getValue(a).first)
        assertEquals(10.8, shown(listOf(a, b, trip(3, 10.8, 10.9, 275.0, 20.0))).first().endLat!!, 0.0)
    }

    @Test fun ofTwoPlacesTooFarApartTheImpossibleOneIsLeftOut() {
        // 12 km driven between places 89 km apart. Only without the first the rest fits.
        val a = trip(1, 10.0, 10.1, 100.0, 90.0); val b = trip(2, 10.1, 10.9, 190.0, 12.0); val c = trip(3, 10.9, 12.5, 202.0, 180.0)
        val old = shown(listOf(a, b, c))
        assertNull(old[0].endLat); assertNull(old[1].startLat)
        assertEquals(10.9, old[1].endLat!!, 0.0); assertEquals(10.9, old[2].startLat!!, 0.0)
        // Only without the second.
        val d = trip(1, 10.0, 10.8, 100.0, 90.0); val e = trip(2, 10.8, 11.6, 190.0, 12.0); val f = trip(3, 11.6, 11.0, 202.0, 30.0)
        val new = shown(listOf(d, e, f))
        assertEquals(10.8, new[0].endLat!!, 0.0); assertEquals(10.8, new[1].startLat!!, 0.0)
        assertNull(new[1].endLat); assertNull(new[2].startLat)
    }

    @Test fun ifBothCouldBeWrongNoneIsNamedButTheChargerIsRight() {
        val a = trip(1, 10.0, 10.1, 100.0, 90.0); val b = trip(2, 10.1, 10.9, 190.0, 12.0); val c = trip(3, 10.9, 11.2, 202.0, 180.0)
        val none = shown(listOf(a, b, c))
        assertEquals(listOf(null, null, 11.2), none.map { it.endLat })
        assertEquals(listOf(10.0, null, null), none.map { it.startLat })
        val at = shown(listOf(a, b, c), charge(10.9, b.endTs + 60, 202.0))
        assertEquals(listOf(null, 10.9, 11.2), at.map { it.endLat })
    }

    @Test fun anOldPlaceDoesNotStayBecauseTheCarChargedThere() {
        // The place of the charge is as old as the end before it: the neighbours are against both.
        val a = trip(1, 10.0, 10.1, 100.0, 90.0); val b = trip(2, 10.1, 10.9, 190.0, 12.0); val c = trip(3, 10.9, 12.5, 202.0, 180.0)
        val out = shown(listOf(a, b, c), charge(10.1, a.endTs + 60, 190.0))
        assertEquals(listOf(null, 10.9, 12.5), out.map { it.endLat })
        assertNull(out[1].startLat)
    }

    @Test fun aMissingTripMakesNoPlaceDoubtful() {
        // The trip between them is not in the history: the mileage goes on, the sum of the trips does not.
        val a = trip(1, 10.0, 10.8, 100.0, 95.0); val b = trip(2, 11.6, 11.7, 290.0, 12.0)
        assertEquals(listOf(a, b), shown(listOf(a, b)))
    }

    @Test fun aRoundTripAndAFileStayAsTheyAre() {
        val out = trip(1, 10.0, 10.3, 100.0, 40.0); val back = trip(2, 10.3, 10.0, 140.0, 40.0)
        assertEquals(listOf(out, back), shown(listOf(out, back)))
        val file = trip(1, 10.0, 12.0, 100.0, 5.0).copy(source = TripFile.SOURCE)
        assertEquals(listOf(file, back), shown(listOf(file, back)))
    }
    private val long = trip(2, work, 10.60, 150.0, 60.0)
    private fun unsure(trips: List<Trip>, p: TripEnds.Parked? = null, places: List<MyPlace> = emptyList(), vararg c: app.plumen.db.Charge) = TripEnds.unsure(trips, p, c.toList(), places)

    @Test fun theNewestEndAfterALongWayIsNotSure() {
        val before = trip(1, home, work, 100.0, 50.0)
        assertEquals(2L, unsure(listOf(long, before))!!.id)
        // Exactly the limit, and below it.
        assertEquals(2L, unsure(listOf(trip(2, work, 10.35, 150.0, 10.0)))!!.id)
        assertNull(unsure(listOf(trip(2, work, 10.35, 150.0, 9.9))))
        // The position sent at the end is the same one: it proves nothing.
        assertEquals(2L, unsure(listOf(before, long), parked(10.60, 210.0, long.endTs))!!.id)
        assertNull(unsure(emptyList()))
    }

    @Test fun anOwnPlaceMakesTheEndSureAChargeDoesNot() {
        // The place of a charge is the same reported position, and as old.
        assertEquals(2L, unsure(listOf(long), null, emptyList(), charge(10.60, long.endTs + 60, 210.0))!!.id)
        assertNull(unsure(listOf(long), null, listOf(MyPlace("w", PlaceKind.WORK, lat = 10.601, lon = 20.0))))
    }

    @Test fun aLaterPositionIsTheEnd() {
        val seen = parked(10.65, 210.0, long.endTs + 1800)
        assertEquals(Source.PARKED to 10.65, TripEnds.sources(listOf(long), seen).getValue(long).let { it.first to it.second.endLat!! })
        assertNull(unsure(listOf(long), seen))
        // Just after the end it is still the position sent with it.
        assertEquals(listOf(long), TripEnds.resolve(listOf(long), parked(10.65, 210.0, long.endTs + 119)))
        assertEquals(2L, unsure(listOf(long), parked(10.65, 210.0, long.endTs + 119))!!.id)
        assertEquals(10.65, TripEnds.resolve(listOf(long), parked(10.65, 210.0, long.endTs + 120)).single().endLat!!, 0.0)
        // Older, close by, or after more kilometres: the reported end stays, and stays unsure.
        listOf(parked(10.65, 210.0, long.endTs), parked(10.605, 210.0, long.endTs + 1800), parked(10.65, 215.0, long.endTs + 1800), parked(10.65, 210.0, null)).forEach {
            assertEquals(listOf(long), TripEnds.resolve(listOf(long), it))
            assertEquals(2L, unsure(listOf(long), it)!!.id)
        }
    }

    @Test fun theNextTripSettlesTheOneBefore() {
        val next = trip(3, 10.64, 10.65, 210.0, 2.0)
        assertNull(unsure(listOf(long, next)))
        // Only the newest one is ever marked.
        assertEquals(3L, unsure(listOf(long, trip(3, 10.60, 10.90, 210.0, 40.0)))!!.id)
    }

    @Test fun theCarIsMarkedWhileItIsShownThere() {
        val u = unsure(listOf(long))!!
        assertEquals(true, u.isCar(parked(10.60, 210.0, long.endTs)))
        assertEquals(false, u.isCar(parked(10.60, 212.0, long.endTs + 900)))
        assertEquals(false, u.isCar(parked(10.65, 210.0, long.endTs + 900)))
        assertEquals(false, u.isCar(null))
    }

    @Test fun ofAnUnsurePlaceOnlyTheTownIsNamed() {
        assertEquals("≈ Exampletown", DayPlan.aboutTown("Exampletown, Example Street"))
        assertEquals("≈ Exampletown", DayPlan.aboutTown("Exampletown"))
    }

    @Test fun aMissingStartIsWhereTheTripBeforeEnded() {
        val short = trip(1, 10.0, 10.03, 100.0, 5.0)
        val next = trip(2, 10.03, 10.10, 105.0, 14.0).copy(startLat = null, startLon = null, startAlt = null)
        fun start(before: Trip, t: Trip = next) = shown(listOf(before, t)).last().startLat
        assertEquals(10.03, start(short)!!, 0.0)
        assertEquals("the end stays", 10.10, shown(listOf(short, next)).last().endLat!!, 0.0)
        assertNull("kilometres are missing", start(short, next.copy(startOdo = 107.0)))
        assertNull("too far for this drive", start(short, next.copy(endLat = 10.50)))
        assertNull("its end is not known", start(short.copy(endLat = null, endLon = null)))
        assertNull("after a long way the reported end is not sure", start(trip(1, 10.0, 10.03, 85.0, 20.0)))
        assertNull(shown(listOf(next)).single().startLat)
    }

    @Test fun aLateRecordedStartIsWhereTheCarCharged() {
        val short = trip(1, 10.0, 10.03, 100.0, 5.0)
        val next = trip(2, 10.03, 10.10, 106.2, 12.0).copy(startLat = null, startLon = null, startAlt = null)
        val cable = Charge(vehicleId = "v", startTs = short.endTs + 300, endTs = next.startTs - 400, odometerKm = 105.0, latitude = 10.031, longitude = 20.0)
        fun start(c: Charge?, t: Trip = next) = TripEnds.resolve(listOf(short, t), null, listOfNotNull(c)).last().startLat
        assertEquals(10.03, start(cable)!!, 0.0)
        assertEquals("the charge has no position", 10.03, start(cable.copy(latitude = null, longitude = null))!!, 0.0)
        assertNull("nothing tells where it stood", start(null))
        assertNull("unplugged long before", start(cable.copy(endTs = next.startTs - 3000)))
        assertNull("still on the cable", start(cable.copy(endTs = null)))
        assertEquals("the position of the charge is old", 10.03, start(cable.copy(latitude = 10.06))!!, 0.0)
        assertNull("the end before is not sure", TripEnds.resolve(listOf(trip(1, 10.0, 10.03, 85.0, 20.0), next), null, listOf(cable)).last().startLat)
        assertNull("driven on before it charged", start(cable.copy(odometerKm = 106.2)))
        assertNull("too much is missing", start(cable, next.copy(startOdo = 109.0)))
        assertNull("the mileage went back", start(cable, next.copy(startOdo = 104.0)))
        assertNull("too far for this drive", start(cable, next.copy(endLat = 10.50)))
    }

    @Test fun theReportTellsWhyAStartIsMissing() {
        val short = trip(1, 10.0, 10.03, 100.0, 5.0)
        val next = trip(2, 10.03, 10.10, 106.2, 12.0).copy(startLat = null, startLon = null, startAlt = null)
        val cable = Charge(vehicleId = "v", startTs = short.endTs + 300, endTs = next.startTs - 420, odometerKm = 105.0)
        assertEquals(listOf("open · driven 12.0 km · trip before 5.0 km, its end known · in no trip 1.2 km · no charge between · reported there again no"), TripEnds.startCheck(listOf(next, short), null, emptyList()))
        assertEquals(listOf("filled in · driven 12.0 km · trip before 5.0 km, its end known · in no trip 1.2 km · off the cable 7 min before, 0.0 km after that trip, ? from its end · reported there again no"),
            TripEnds.startCheck(listOf(short, next), null, listOf(cable)))
        assertEquals(emptyList<String>(), TripEnds.startCheck(listOf(short), null, emptyList()))
        assertEquals("no trip before", listOf("open · driven 12.0 km · trip before ?, its end unknown · in no trip ? · no charge between · reported there again no"), TripEnds.startCheck(listOf(next), null, emptyList()))
    }

    @Test fun aLateRecordedStartIsWhereTheCarReportedAgain() {
        val short = trip(1, 10.0, 10.03, 100.0, 5.0)
        val next = trip(2, 10.03, 10.10, 106.2, 12.0).copy(startLat = null, startLon = null, startAlt = null)
        fun at(ts: Long, odo: Double?) = SocPoint(ts, 50.0, odo = odo)
        fun start(vararg log: SocPoint, t: Trip = next) = listOf(t, short).let { TripEnds.resolve(it, null, emptyList(), TripEnds.stood(it, log.toList())) }.first().startLat
        val again = at(short.endTs + 900, 105.0)
        assertEquals(10.03, start(again)!!, 0.0)
        assertEquals("already on the way", 10.03, start(again, at(next.startTs - 100, 105.8))!!, 0.0)
        assertNull("nothing reported since", start())
        assertNull("only the report of the end", start(at(short.endTs + 60, 105.0)))
        assertNull("without a mileage", start(at(short.endTs + 900, null)))
        assertNull("it had moved before", start(again, at(next.startTs - 3000, 105.9)))
        assertNull("too much is missing", start(again, t = next.copy(startOdo = 109.0)))
        assertNull("the mileage went back", start(again, t = next.copy(startOdo = 104.0)))
        assertEquals("a named start stays", 10.05, start(again, t = next.copy(startLat = 10.05, startLon = 20.0))!!, 0.0)
    }
}
