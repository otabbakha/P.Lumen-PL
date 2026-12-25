package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All cars and trips here are made up. */
class LevelUseTest {
    private val start = 1_700_000_000L

    /** A trip of 20 km that used [drop] % and for which the car reported [wh]. */
    private fun trip(i: Int, drop: Double, wh: Double?, factor: Double = 1.0) = Trip(
        id = i.toLong(), vehicleId = "car", startTs = start + i * 7200, endTs = start + i * 7200 + 1800, distanceKm = 20.0, startOdo = 1000.0 + i * 20, endOdo = 1020.0 + i * 20,
        kwh = wh?.let { it / 1000 * factor }, reportedStartSoc = 80.0, reportedEndSoc = 80 - drop, reportedWh = wh,
    )

    /** [n] trips with 10 % each, whose reported energy is [ratio] of what a battery of 50 kWh lost. */
    private fun trips(ratio: Double, n: Int = 24) = List(n) { trip(it, 10.0, 5000 * ratio) }
    private fun use(before: Boolean, ratio: Double, learned: Boolean, n: Int = 24) = LevelUse.use(before, LevelUse.check(trips(ratio, n), 1.0, 50.0, learned))

    @Test fun theLimits() {
        assertTrue(use(false, 0.79, learned = true)); assertFalse(use(false, 0.81, learned = true))
        // With the size the car reports the limit is lower.
        assertTrue(use(false, 0.69, learned = false)); assertFalse(use(false, 0.71, learned = false)); assertFalse(use(false, 0.82, learned = false))
        // Back only from 0.9 on.
        assertTrue(use(true, 0.89, learned = true)); assertTrue(use(true, 0.89, learned = false)); assertFalse(use(true, 0.91, learned = true))
    }

    @Test fun aTypedInSizeCountsLikeTheReportedOne() {
        // The gross size typed in for a car that fits: 0.82 with 45 kWh would be 0.74 with 50.
        val all = List(24) { trip(it, 10.0, 4500 * 0.82) }
        val typed = LevelUse.check(all, 1.0, 50.0, learned = false, typed = true)!!
        assertFalse(LevelUse.use(false, typed)); assertTrue(typed.toString(), "typed in" in typed.toString())
        assertTrue(LevelUse.use(false, LevelUse.check(all, 1.0, 50.0, learned = true)))
    }

    @Test fun fewTripsChangeNothing() {
        assertFalse(use(false, 0.5, learned = true, n = 19)); assertTrue(use(true, 1.0, learned = true, n = 19))
        // 24 trips, but only 144 % together.
        val short = List(24) { trip(it, 6.0, 1500.0) }
        assertFalse(LevelUse.use(false, LevelUse.check(short, 1.0, 50.0, true)))
        // Trips under 5 % do not count at all.
        assertNull(LevelUse.check(List(100) { trip(it, 4.0, 100.0) }, 1.0, 50.0, true))
        assertNull(LevelUse.check(trips(0.5), 1.0, null, false))
        assertFalse(LevelUse.use(false, null)); assertTrue(LevelUse.use(true, null))
    }

    @Test fun aCarThatFitsStaysAsItIs() {
        val all = trips(1.05) + trip(50, 1.0, 400.0) + trip(51, 0.0, null)
        val check = LevelUse.check(all, 1.0, 50.0, true)
        assertFalse(LevelUse.use(false, check))
        assertEquals(emptyList<Trip>(), LevelUse.update(all, null, 50.0))
        assertNull(LevelUse.plan(all, null, 50.0))
        assertEquals(all, TripEnergy(50.0, 0).comparable(all))
        // Sums and averages are what the reported energy says.
        val st = Stats.summary(all, all.size, emptyList(), 0.3, 0.0)
        assertEquals(all.sumOf { it.kwh ?: 0.0 }, st.kwh, 1e-9); assertFalse(st.kwhEstimated)
        assertNull(TripGroup(listOf(all.last())).kwh)
    }

    @Test fun onlyNewTripsAreWorkedOut() {
        val all = trips(0.6)
        val since = all[20].startTs
        val changed = LevelUse.update(all, since, 50.0)
        assertEquals(all.drop(20).map { it.id }, changed.map { it.id })
        changed.forEach {
            assertEquals(5.0, it.kwh!!, 0.0); assertTrue(it.kwhEstimated && it.byLevel); assertEquals(50.0, it.packKwh!!, 0.0)
            assertEquals(80.0, it.startSoc!!, 0.0); assertEquals(70.0, it.endSoc!!, 0.0); assertEquals(3000.0, it.reportedWh!!, 0.0)
        }
        // A better size later changes none of them, and switching back does not either.
        val now = all.take(20) + changed
        assertEquals(emptyList<Trip>(), LevelUse.update(now, since, 44.0))
        assertEquals(emptyList<Trip>(), LevelUse.update(now, null, 44.0))
    }

    @Test fun smallDropsShowNothingButCountInTheSum() {
        val big = trip(1, 10.0, 2000.0); val one = trip(2, 1.0, 100.0); val zero = trip(3, 0.0, 50.0); val charged = trip(4, -30.0, 900.0)
        val out = LevelUse.update(listOf(big, one, zero, charged), 0, 50.0)
        assertEquals(listOf(5.0, null, null, null), out.map { it.kwh })
        assertEquals(listOf(5.0, 0.5, 0.0, null), out.map { it.sumKwh })
        // 5.5 kWh over the 60 km of three trips; the one with a charge in between is unknown.
        val st = Stats.summary(out, 4, emptyList(), 0.3, 0.0)
        assertEquals(5.5, st.kwh, 1e-9); assertEquals(5.5 / 60 * 100, st.kwhPer100!!, 1e-9); assertTrue(st.kwhEstimated); assertEquals(1.65, st.cost, 1e-9)
        assertNull(TripGroup(listOf(out[1])).kwh); assertNull(TripGroup(listOf(out[1])).kwhPer100)
        // Two short ones driven together did use enough.
        val twice = LevelUse.update(listOf(trip(1, 1.0, 1.0), trip(2, 1.0, 1.0)), 0, 50.0)
        assertEquals(1.0, TripGroup(twice).kwh!!, 1e-9); assertTrue(TripGroup(twice).kwhEstimated)
        assertEquals(0.5, TripEnergy(50.0, 0).comparable(out)[1].kwh!!, 1e-9)
    }

    @Test fun withoutAnEnergyTheLevelIsEnough() {
        val t = LevelUse.update(listOf(trip(1, 8.0, null)), 0, 50.0).single()
        assertEquals(4.0, t.kwh!!, 0.0)
        assertEquals(emptyList<Trip>(), LevelUse.update(listOf(trip(1, 8.0, 900.0).copy(reportedEndSoc = null)), 0, 50.0))
        // Levels typed in by the user and trips of another log stay.
        assertEquals(emptyList<Trip>(), LevelUse.update(listOf(trip(1, 8.0, 900.0).copy(socEntry = 5), trip(2, 8.0, 900.0).copy(source = "live")), 0, 50.0))
    }

    @Test fun theLogLeavesThemAlone() {
        val t = LevelUse.update(listOf(trip(1, 10.0, 2000.0)), 0, 50.0).single()
        val log = listOf(SocPoint(t.startTs - 60, 90.0, odo = t.startOdo), SocPoint(t.endTs + 60, 60.0, odo = t.endOdo))
        assertNull(SocLog.apply(t, SocLog.estimateAll(log, listOf(t), 50.0)[t.id]))
        assertFalse(TripImporter.hasGaps(t.copy(startLat = 1.0, endLat = 1.0)))
    }

    @Test fun theHistoryDoesNotBringTheOldValueBack() {
        val fresh = trip(1, 10.0, 2000.0)
        val saved = LevelUse.update(listOf(fresh), 0, 50.0).single()
        assertNull(TripImporter.fillGaps(saved, fresh)); assertFalse(TripImporter.hasGrown(saved, fresh))
        // The trip went on: its new levels are used, with the same size again.
        val longer = fresh.copy(endTs = fresh.endTs + 600, distanceKm = 30.0, reportedEndSoc = 65.0, reportedWh = 3000.0, kwh = 3.0)
        assertTrue(TripImporter.hasGrown(saved, longer))
        val grown = TripImporter.grow(saved, longer)
        assertFalse(grown.byLevel)
        assertEquals(7.5, LevelUse.update(listOf(grown), 0, 50.0).single().kwh!!, 0.0)
    }

    @Test fun olderTripsGetTheirLevelsAndNothingElse() {
        val fresh = trips(0.6)
        val old = fresh.map { it.copy(reportedStartSoc = null, reportedEndSoc = null, reportedWh = null, kwh = 9.9) } + trip(90, 5.0, null).copy(reportedStartSoc = null, reportedEndSoc = null)
        val noted = LevelUse.noted(old, fresh)
        assertEquals(fresh.map { it.copy(kwh = 9.9) }, noted)
        assertEquals(emptyList<Trip>(), LevelUse.noted(noted, fresh))
        assertNull(LevelUse.noted(old[0], fresh[0].copy(distanceKm = 22.0)))
    }

    @Test fun theHistoryIsReadWithItsLevels() {
        val j = AppJson.parseToJsonElement("""{"startedAt":"2026-01-05T08:00:00Z","stoppedAt":"2026-01-05T08:20:00Z","distance":12.0,"startMileage":500,
            "energyConsumptions":[{"type":"Electric","consumption":1500}],"startEnergies":[{"type":"Electric","level":70}],"endEnergies":[{"type":"Electric","level":64}]}""")
        val t = TripImporter.parse(j, "car", 2.0)!!
        assertEquals(3.0, t.kwh!!, 0.0); assertEquals(1500.0, t.reportedWh!!, 0.0); assertEquals(70.0, t.reportedStartSoc!!, 0.0); assertEquals(64.0, t.reportedEndSoc!!, 0.0)
        assertFalse(t.byLevel); assertNull(t.startSoc)
    }

    @Test fun olderTripsOnlyWithAPreview() {
        val all = trips(0.6)
        val since = all[20].startTs
        val plan = LevelUse.plan(all, since, 50.0)!!
        assertTrue(plan.byLevel); assertEquals(20, plan.months.sumOf { it.changes.size })
        assertEquals(15.0, plan.months.first().per100Before!!, 1e-9); assertEquals(25.0, plan.months.first().per100After!!, 1e-9)
        val after = plan.months.flatMap { m -> m.changes.map { it.after } }
        assertNull(LevelUse.plan(after, since, 50.0))
    }

    @Test fun withoutABatterySizeItIsLearnedFirst() {
        assertTrue(LevelUse.looksLow(trips(0.5), 1.0)); assertFalse(LevelUse.looksLow(trips(0.95), 1.0)); assertFalse(LevelUse.looksLow(trips(0.5, 10), 1.0))
        val rise = Capacity.Rise(0, 1, 20.0, 8000.0, false)
        assertEquals(3, Capacity.missing(emptyList(), emptyList(), null, null))
        assertEquals(1, Capacity.missing(emptyList(), listOf(rise, rise.copy(start = 5)), null, null))
        assertEquals(0, Capacity.missing(emptyList(), emptyList(), Capacity(40.0, 3), null))
    }

    @Test fun theExampleIsARealTrip() {
        val all = trips(0.5) + trip(40, 12.0, 6000.0) + trip(41, 3.0, 10.0)
        val e = LevelUse.example(all, 1.0, 50.0)!!
        assertEquals(LevelUse.Example(80.0, 70.0, 2.5, 5.0), e)
        assertNull(LevelUse.example(trips(0.95), 1.0, 50.0))
        assertNotNull(LevelUse.check(all, 1.0, 50.0, true).toString())
    }

    /** Right after the switch: the old trips report 12.5, a new one like them is worked out to 25 kWh/100 km. */
    @Test fun oldAndNewTripsAreComparedFairly() {
        val old = trips(0.5); val new = LevelUse.update(listOf(trip(30, 10.0, 2500.0)), 0, 50.0).single()
        val energy = TripEnergy(50.0, 0, byLevel = true)
        val history = energy.comparable(old + new)
        assertEquals(0.0, Stats.ecoPct(TripGroup(listOf(new)), history)!!, 1e-6)
        assertEquals(0.0, Stats.ecoPct(TripGroup(listOf(old.last())), history)!!, 1e-6)
        // 80 % of 50 kWh at 25 kWh/100 km, not at 12.5.
        assertEquals(160.0, Stats.ownRange(history, 80.0, 50.0, null, new.endTs + 60)!!.first, 1.0)
        // Without reported levels an old value cannot be compared; saved values stay.
        assertNull(energy.comparable(listOf(old[0].copy(reportedEndSoc = null))).single().kwh)
        assertEquals(2.5, old[0].kwh!!, 0.0)
        assertTrue(energy.mixed(old + new)); assertFalse(energy.mixed(old)); assertFalse(energy.mixed(listOf(new)))
        // A trip worked out from the readings on the phone stays as it is.
        val own = old[0].copy(kwh = 5.1, kwhEstimated = true)
        assertEquals(own, energy.comparable(listOf(own)).single())
    }
}
