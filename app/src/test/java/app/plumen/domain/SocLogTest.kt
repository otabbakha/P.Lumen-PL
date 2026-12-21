package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocLogTest {
    private val cap = 46.0
    private fun trip(kwh: Double? = null, estimated: Boolean = false, km: Double = 36.8, id: Long = 3, start: Long = 10_000, end: Long = 12_000) = Trip(
        id = id, vehicleId = "v", startTs = start, endTs = end, distanceKm = km, kwh = kwh, kwhEstimated = estimated,
    )
    private fun one(log: List<SocPoint>, t: Trip, c: Double? = cap) = SocLog.estimateAll(log, listOf(t), c)[t.id]

    @Test fun dropGivesEnergyLikeTheDashboard() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        val e = one(log, trip())!!
        assertEquals(77.0, e.startSoc!!, 1e-9)
        assertEquals(59.0, e.endSoc!!, 1e-9)
        assertEquals(8.28, e.kwh!!, 1e-9)
        val t = SocLog.apply(trip(), e)!!
        assertEquals(8.28, t.kwh!!, 1e-9)
        assertTrue(t.kwhEstimated)
        assertEquals(77.0, t.startSoc!!, 1e-9)
    }

    @Test fun measuredValueIsNeverReplaced() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        val t = SocLog.apply(trip(kwh = 7.1), one(log, trip(kwh = 7.1)))!!
        assertEquals(7.1, t.kwh!!, 1e-9)
        assertFalse(t.kwhEstimated)
        assertEquals(77.0, t.startSoc!!, 1e-9)
    }

    @Test fun chargingInBetweenGivesNothing() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(11_000, 70.0, charging = true), SocPoint(12_500, 59.0))
        assertNull(one(log, trip()))
    }

    @Test fun preconditioningBeforeLeavingGivesNothing() {
        assertNull(one(listOf(SocPoint(9_000, 77.0, precond = true), SocPoint(12_500, 59.0)), trip()))
    }

    @Test fun readingsTooFarAwayGiveNothing() {
        assertNull(one(listOf(SocPoint(500_000 - SocLog.MAX_PARKED_SEC - 1, 77.0), SocPoint(502_500, 59.0)), trip(start = 500_000, end = 502_000)))
        assertNull(one(listOf(SocPoint(9_000, 77.0), SocPoint(12_000 + 3_601, 59.0)), trip()))
    }

    @Test fun smallDropKeepsLevelsButNoEnergy() {
        val e = one(listOf(SocPoint(9_000, 60.0), SocPoint(12_500, 59.0)), trip(km = 3.0))!!
        assertNull(e.kwh)
        val t = SocLog.apply(trip(km = 3.0), e)!!
        assertNull(t.kwh)
        assertFalse(t.kwhEstimated)
        assertEquals(60.0, t.startSoc!!, 1e-9)
    }

    @Test fun noDropOrUnknownCapacity() {
        assertNull(one(listOf(SocPoint(9_000, 59.0), SocPoint(12_500, 59.0)), trip()))
        assertNull(one(listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0)), trip(), null)!!.kwh)
    }

    @Test fun nothingChangedGivesNull() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        val once = SocLog.apply(trip(), one(log, trip()))!!
        assertNull(SocLog.apply(once, one(log, once)))
    }

    // QA example: A 17:00–17:20, B 17:25–17:50, readings 16:55 (80 %), 17:40 (70 %), 17:55 (66 %).
    @Test fun tripsWithoutReadingBetweenShareTheDrop() {
        val h = 17 * 3600L
        val a = trip(id = 1, km = 10.0, start = h, end = h + 1200)
        val b = trip(id = 2, km = 30.0, start = h + 1500, end = h + 3000)
        val log = listOf(SocPoint(h - 300, 80.0), SocPoint(h + 2400, 70.0), SocPoint(h + 3300, 66.0))
        val est = SocLog.estimateAll(log, listOf(b, a), cap)
        val total = 14.0 / 100 * cap
        assertEquals(total, est.getValue(1).kwh!! + est.getValue(2).kwh!!, 1e-9)
        assertEquals(total * 0.25, est.getValue(1).kwh!!, 1e-9)
        assertEquals(80.0, est.getValue(1).startSoc!!, 1e-9)
        assertNull(est.getValue(1).endSoc)
        assertNull(est.getValue(2).startSoc)
        assertEquals(66.0, est.getValue(2).endSoc!!, 1e-9)
    }

    @Test fun readingBetweenTripsSplitsThem() {
        val a = trip(id = 1, km = 10.0, start = 10_000, end = 11_000)
        val b = trip(id = 2, km = 10.0, start = 12_000, end = 13_000)
        val log = listOf(SocPoint(9_900, 80.0), SocPoint(11_500, 76.0), SocPoint(13_100, 70.0))
        val est = SocLog.estimateAll(log, listOf(a, b), cap)
        assertEquals(4.0 / 100 * cap, est.getValue(1).kwh!!, 1e-9)
        assertEquals(6.0 / 100 * cap, est.getValue(2).kwh!!, 1e-9)
    }

    @Test fun measuredTripInChainIsSubtracted() {
        val a = trip(id = 1, km = 10.0, kwh = 2.0, start = 10_000, end = 11_000)
        val b = trip(id = 2, km = 10.0, start = 11_200, end = 12_000)
        val log = listOf(SocPoint(9_900, 80.0), SocPoint(12_100, 70.0))
        val est = SocLog.estimateAll(log, listOf(a, b), cap)
        assertEquals(4.6 - 2.0, est.getValue(2).kwh!!, 1e-9)
        assertNull(est.getValue(1).kwh)
        // Measured more than the battery lost: nothing left for the other trip.
        val big = SocLog.estimateAll(log, listOf(a.copy(kwh = 5.0), b), cap)
        assertNull(big[2]?.kwh)
    }

    @Test fun earlierEstimateIsRecalculatedWhenATripJoins() {
        val log = listOf(SocPoint(9_900, 80.0), SocPoint(12_100, 70.0))
        val old = trip(id = 1, km = 10.0, kwh = 4.6, estimated = true, start = 10_000, end = 11_000)
        val joined = trip(id = 2, km = 10.0, start = 11_200, end = 12_000)
        val est = SocLog.estimateAll(log, listOf(old, joined), cap)
        assertEquals(2.3, SocLog.apply(old, est[1])!!.kwh!!, 1e-9)
        // And removed when no estimate is possible any more.
        val charging = log + SocPoint(11_100, 75.0, charging = true)
        val gone = SocLog.apply(old, SocLog.estimateAll(charging.sortedBy { it.ts }, listOf(old), cap)[1])!!
        assertNull(gone.kwh)
        assertFalse(gone.kwhEstimated)
    }

    @Test fun chainsAtTheStartOfTheLogAreLeftAlone() {
        val log = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        val old = trip(kwh = 5.0, estimated = true)
        assertTrue(SocLog.estimateAll(log, listOf(old), cap, logFrom = 9_500).isEmpty())
    }

    // Parked since 10:02, next trip 17:56–18:38: the car slept, its last reading is hours old.
    @Test fun parkedCarWithAnOldReadingIsEstimated() {
        val start = 100_000L; val end = start + 42 * 60
        val t = trip(start = start, end = end)
        assertEquals(8.28, one(listOf(SocPoint(start - 8 * 3600, 77.0), SocPoint(end + 60, 59.0)), t)!!.kwh!!, 1e-9)
        // The last report can carry a time just before the end of the trip.
        assertEquals(8.28, one(listOf(SocPoint(start - 8 * 3600, 77.0), SocPoint(end - 90, 59.0)), t)!!.kwh!!, 1e-9)
    }

    @Test fun importedValueIsNotRecalculated() {
        val t = trip(kwh = 8.3, estimated = true).copy(source = "live", startSoc = 77.0, endSoc = 59.0)
        assertTrue(SocLog.estimateAll(listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 60.0)), listOf(t), cap).isEmpty())
        assertTrue(SocLog.estimateAll(listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 77.0)), listOf(t), cap).isEmpty())
    }

    @Test fun logKeepsSevenDaysAndNeverRunsBackwards() {
        val now = 2_000_000L
        var log = SocLog.add(emptyList(), SocPoint(now - SocLog.KEEP_SEC - 1, 90.0), now)
        assertTrue(log.isEmpty())
        log = SocLog.add(log, SocPoint(now - 20, 82.0), now)
        log = SocLog.add(log, SocPoint(now - 10, 80.0), now)
        log = SocLog.add(log, SocPoint(now - 10, 81.0, charging = true), now)
        log = SocLog.add(log, SocPoint(now - 15, 79.0), now)
        assertEquals(listOf(now - 20, now - 10), log.map { it.ts })
        assertEquals(80.0, log.last().soc, 1e-9)
        assertEquals(log, SocLog.decode(SocLog.encode(log)))
    }

    @Test fun tripJoiningInFrontTakesTheStartLevel() {
        val log = listOf(SocPoint(9_900, 80.0), SocPoint(12_100, 70.0))
        val b = SocLog.apply(trip(id = 2, km = 10.0, start = 11_200, end = 12_000), SocLog.estimateAll(log, listOf(trip(id = 2, km = 10.0, start = 11_200, end = 12_000)), cap)[2])!!
        assertEquals(80.0, b.startSoc!!, 1e-9)
        val a = trip(id = 1, km = 10.0, start = 10_000, end = 11_000)
        val est = SocLog.estimateAll(log, listOf(a, b), cap)
        val b2 = SocLog.apply(b, est[2])!!
        assertNull(b2.startSoc)
        assertEquals(70.0, b2.endSoc!!, 1e-9)
        assertEquals(80.0, SocLog.apply(a, est[1])!!.startSoc!!, 1e-9)
    }

    @Test fun missingReadingsChangeNothing() {
        val old = trip(kwh = 8.28, estimated = true).copy(startSoc = 77.0, endSoc = 59.0)
        // An older log (e.g. from a backup) without the readings around the trip.
        assertTrue(SocLog.estimateAll(listOf(SocPoint(1_000, 90.0)), listOf(old), cap).isEmpty())
        assertTrue(SocLog.estimateAll(emptyList(), listOf(old), cap).isEmpty())
    }

    @Test fun historyValueReplacesTheEstimate() {
        val saved = trip(kwh = 8.28, estimated = true)
        val filled = TripImporter.fillGaps(saved, trip(kwh = 7.1))!!
        assertEquals(7.1, filled.kwh!!, 1e-9)
        assertFalse(filled.kwhEstimated)
        // The same value from the history is measured too.
        val same = TripImporter.fillGaps(saved, trip(kwh = 8.28))!!
        assertFalse(same.kwhEstimated)
        // No history value: the estimate stays and stays marked.
        assertNull(TripImporter.fillGaps(saved, trip()))
    }
}
