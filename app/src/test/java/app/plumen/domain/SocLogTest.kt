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

    // A trip between two fast chargers: 100 km, on the road a reading every 5 km with 2 % less each time.
    private val fast = odo(trip(km = 100.0, start = 10_000, end = 16_000), 500.0)
    private fun road(kms: IntProgression = 5..95 step 5) = kms.map { SocPoint(10_000L + it * 60, 80.0 - it * 0.4, odo = 500.0 + it) }
    private val parked = SocPoint(9_900, 80.0, odo = 500.0)
    private val left = SocPoint(9_900, 78.0, charging = true, odo = 500.0)
    private val plugged = SocPoint(16_200, 45.0, charging = true, odo = 600.0)

    @Test fun chargingRightAfterArrivingKeepsTheTrip() {
        val e = one(listOf(parked) + road() + plugged, fast)!!
        assertEquals(0.4 * cap, e.kwh!!, 1e-9)
        // The level at the charger is not the one on arrival, so there is none.
        assertEquals(80.0, e.startSoc!!, 1e-9); assertNull(e.endSoc)
    }

    @Test fun fromOneFastChargerToTheNext() {
        val e = one(listOf(left) + road() + plugged, fast)!!
        assertEquals(0.4 * cap, e.kwh!!, 1e-9); assertNull(e.startSoc); assertNull(e.endSoc)
        // Only a part of the way is seen: 76 % is enough, 74 % is not.
        assertEquals(0.4 * cap, one(listOf(left) + road(5..81 step 38) + plugged, fast)!!.kwh!!, 1e-9)
        assertNull(one(listOf(left) + road(5..79 step 37) + plugged, fast))
        // Without a mileage nothing says which part it was.
        assertNull(one(listOf(left) + road().map { it.copy(odo = null) } + plugged, fast))
        assertNull(one(listOf(left, plugged), fast))
        // Charged on the way.
        assertNull(one(listOf(left) + road().map { if (it.odo == 550.0) it.copy(charging = true) else it } + plugged, fast))
        // Hardly anything was used where the car was seen: the rest would only be guessed.
        val short = odo(trip(km = 4.0, start = 10_000, end = 10_400), 500.0)
        assertNull(one(listOf(parked, SocPoint(10_200, 78.4, odo = 503.6), plugged.copy(ts = 10_500, odo = 504.0)), short))
    }

    @Test fun onlyTheEdgesOfAChainMayCharge() {
        val a = odo(trip(id = 1, km = 50.0, start = 10_000, end = 13_000), 500.0)
        val b = odo(trip(id = 2, km = 50.0, start = 13_060, end = 16_000), 550.0)
        val seen = listOf(left) + road(5..45 step 5) + road(55..95 step 5) + plugged
        val est = SocLog.estimateAll(seen, listOf(a, b), cap)
        assertEquals(0.4 * cap, est.getValue(1).kwh!! + est.getValue(2).kwh!!, 1e-9)
        val between = (seen + SocPoint(12_800, 61.0, charging = true, odo = 550.0)).sortedBy { it.ts }
        assertTrue(SocLog.estimateAll(between, listOf(a, b), cap).values.all { it.kwh == null })
    }

    @Test fun theChargeAfterItStaysTheSame() {
        val log = listOf(parked) + road() + plugged
        val filled = SocLog.apply(fast, one(log, fast))!!
        assertTrue(filled.kwhEstimated)
        val charge = app.plumen.db.Charge(vehicleId = "v", startTs = 16_200, socStart = 45.0, odometerKm = 600.0)
        assertEquals(ChargeCalc.fit(charge, listOf(fast), log), ChargeCalc.fit(charge, listOf(filled), log))
    }

    @Test fun aTripIsOverOnceTheCarStandsStill() {
        assertTrue(SocLog.over(listOf(plugged.copy(ts = 16_010)), fast))
        assertTrue(SocLog.over(listOf(plugged.copy(charging = false)), fast))
        assertFalse(SocLog.over(listOf(plugged.copy(ts = 16_010, charging = false)), fast))
        // It drove on, or it does not say where it is.
        assertFalse(SocLog.over(listOf(plugged.copy(odo = 603.0)), fast)); assertFalse(SocLog.over(listOf(plugged.copy(odo = null)), fast))
        assertFalse(SocLog.over(listOf(left) + road(), fast))
    }

    private fun odo(t: Trip, from: Double) = t.copy(startOdo = from, endOdo = from + t.distanceKm)

    @Test fun mileageProvesTheCarOnlySlept() {
        val t = odo(trip(start = 500_000, end = 502_000), 1_000.0)
        fun log(days: Int, before: Double?, after: Double?) = listOf(SocPoint(500_000L - days * 86_400, 77.0, odo = before), SocPoint(502_100, 59.0, odo = after))
        assertEquals(8.28, one(log(2, 1_000.0, 1_036.8), t)!!.kwh!!, 1e-9)
        assertEquals(8.28, one(log(5, 1_000.4, 1_036.4), t)!!.kwh!!, 1e-9)
        // Older entries without a mileage: at most three days.
        assertEquals(8.28, one(log(2, null, null), t)!!.kwh!!, 1e-9)
        assertNull(one(log(5, null, null), t))
    }

    @Test fun missingTripInTheHistoryGivesNothing() {
        val t = odo(trip(start = 500_000, end = 502_000), 1_000.0)
        // 12 km were driven since the reading, but the history has no trip for them.
        assertNull(one(listOf(SocPoint(490_000, 77.0, odo = 988.0), SocPoint(502_100, 59.0, odo = 1_036.8)), t))
        assertNull(one(listOf(SocPoint(490_000, 77.0, odo = 1_000.0), SocPoint(502_100, 59.0, odo = 1_050.0)), t))
        // The same between two trips of a chain.
        val a = odo(trip(id = 1, km = 10.0, start = 500_000, end = 501_000), 1_000.0)
        val b = odo(trip(id = 2, km = 10.0, start = 503_000, end = 504_000), 1_020.0)
        val log = listOf(SocPoint(499_000, 80.0, odo = 1_000.0), SocPoint(504_100, 60.0, odo = 1_030.0))
        assertTrue(SocLog.estimateAll(log, listOf(a, b), cap).isEmpty())
        assertEquals(2, SocLog.estimateAll(listOf(log[0], log[1].copy(odo = 1_020.0)), listOf(a, odo(b, 1_010.0)), cap).size)
    }

    @Test fun batteryEnergyIsLoggedAsReported() {
        val j = app.plumen.core.AppJson.parseToJsonElement(
            """{"energies":[{"type":"Electric","level":77,"extension":{"electric":{"battery":{"load":{"createdAt":"1970-01-01T00:00:12Z","capacity":33500,"residual":25795},"health":{"capacity":94}}}}}]}""",
        )
        val l = StatusParser.batteryLoad(j)!!
        assertEquals(BatteryLoad(25_795.0, 33_500.0, 94.0, 12), l)
        assertNull(StatusParser.batteryLoad(app.plumen.core.AppJson.parseToJsonElement("""{"energies":[{"type":"Electric","level":77}]}""")))
        // With and without a mileage, and with single values missing.
        val list = listOf(SocPoint(10, 77.0, load = l), SocPoint(20, 76.0, odo = 1_234.5, load = BatteryLoad(null, 33_500.0, null)), SocPoint(30, 75.0, odo = 1_240.0))
        assertEquals(list, SocLog.decode(SocLog.encode(list)))
        assertEquals("level 77.0 % · residual 25795.0 Wh · capacity 33500.0 Wh · health 94.0 % · energy time 2 s", SocLog.summary(list).last())
        // Only collected: the estimate does not change.
        val plain = listOf(SocPoint(9_000, 77.0), SocPoint(12_500, 59.0))
        assertEquals(one(plain, trip()), one(plain.map { it.copy(load = l) }, trip()))
    }

    @Test fun oldLogEntriesStayReadable() {
        assertEquals(listOf(SocPoint(10, 77.0), SocPoint(20, 76.0, charging = true, odo = 1_234.5)), SocLog.decode("10,77.0,0,0;20,76.0,1,0,1234.5"))
        val l = listOf(SocPoint(10, 77.0, precond = true), SocPoint(20, 76.0, odo = 1_234.5))
        assertEquals(l, SocLog.decode(SocLog.encode(l)))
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

    @Test fun logNeverRunsBackwards() {
        val now = 2_000_000L
        var log = emptyList<SocPoint>()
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

    /** Kept for 14 days for reports, but calculated with the 7 days as before. */
    @Test fun olderReadingsAreOnlyForTheReport() {
        val day = 86_400L
        val now = 100 * day
        var log = emptyList<SocPoint>()
        for (d in 20 downTo 0) log = SocLog.add(log, SocPoint(now - d * day, 50.0 + d), now - d * day)
        assertEquals(now - 15 * day, log.first().ts)
        assertEquals(now - 8 * day, SocLog.recent(log, now).first().ts)
        assertEquals(9, SocLog.recent(log, now).size)
        val lines = SocLog.all(log, now) { "t$it" }
        assertEquals(15, lines.size)
        assertEquals("t$now · level 50.0 % · residual – Wh · capacity – Wh · health – % · energy time –", lines.first())
    }

    @Test fun parkedForWeeksKeepsTheLastReading() {
        val parked = 1_000_000L
        val now = parked + 20 * 86_400
        var log = listOf(SocPoint(parked - 5_000, 90.0), SocPoint(parked, 77.0, odo = 1_000.0))
        // The car reports nothing new: only the newest old reading stays.
        log = SocLog.add(log, SocPoint(parked, 77.0, odo = 1_000.0), now)
        assertEquals(listOf(parked), log.map { it.ts })
        val t = odo(trip(start = now, end = now + 2_000), 1_000.0)
        log = SocLog.add(log, SocPoint(now + 2_060, 59.0, odo = 1_036.8), now + 2_100)
        assertEquals(8.28, one(log, t)!!.kwh!!, 1e-9)
    }

    @Test fun mileageOnlyFromTheSameTime() {
        assertEquals(1_000.0, SocLog.mileageAt(5_000, 1_000.0, 4_800)!!, 1e-9)
        assertNull(SocLog.mileageAt(5_000, 1_000.0, 4_000))
        assertNull(SocLog.mileageAt(5_000, 1_000.0, 6_000))
        assertNull(SocLog.mileageAt(5_000, 1_000.0, null))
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

    @Test fun `the first reading at the charger is not the end of the trip`() {
        // The history ends the trip some minutes after the car reported its last level.
        val t = trip(km = 100.0, start = 10_000, end = 14_000).copy(startOdo = 1000.0, endOdo = 1100.0)
        val log = listOf(SocPoint(9_900, 85.0, odo = 1000.0), SocPoint(13_800, 45.0, odo = 1100.0), SocPoint(14_100, 51.0, odo = 1100.0))
        val e = one(log, t, 50.0)!!
        assertEquals(20.0, e.kwh!!, 1e-9)
        assertEquals(45.0, e.endSoc!!, 0.0)
    }

    @Test fun `how warm it was on the way`() {
        val log = listOf(SocPoint(9_000, 80.0, temp = 20.0), SocPoint(10_500, 79.0, temp = 8.0), SocPoint(11_000, 78.0), SocPoint(11_500, 77.0, temp = 9.0))
        assertEquals(8.5, SocLog.temperature(log, trip())!!, 1e-9)
        assertNull("one reading is not enough", SocLog.temperature(log.take(2), trip()))
        val all = log + SocPoint(12_000, 70.0, odo = 5.0, load = BatteryLoad(100.0, null, null, 11_990), temp = -3.5)
        assertEquals(all, SocLog.decode(SocLog.encode(all)))
        assertEquals("written by an older version", SocPoint(1, 50.0, odo = 7.0), SocLog.decode("1,50.0,0,0,7.0").single())
    }

}
