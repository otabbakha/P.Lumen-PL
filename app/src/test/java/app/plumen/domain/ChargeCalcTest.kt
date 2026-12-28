package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.evcc.EvccSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeCalcTest {
    private val day = 86400L
    /** 1 December, 00:00; every test counts from here. */
    private val dec = 20_000 * day
    private fun t(d: Int, h: Int, m: Int) = dec + (d - 1) * day + h * 3600 + m * 60
    /** 23.2 ct from 22:00 to 06:00, otherwise 35.6 ct. */
    private val tariff = { ts: Long -> if ((ts % day) / 3600 in 6..21) 0.356 else 0.232 }
    private fun p(ts: Long, soc: Double, charging: Boolean = false, left: Double? = null, leftAt: Long = ts) =
        SocPoint(ts, soc, charging, load = left?.let { BatteryLoad(it, 33504.0, null, leftAt) })
    private fun charge(id: Long, from: Long, to: Long?, s0: Double? = 40.0, s1: Double? = 80.0) =
        Charge(id = id, vehicleId = "v", startTs = from, endTs = to, socStart = s0, socEnd = s1, source = ChargeCalc.LEVEL, provisional = true)

    // ---- the eleven home charges of December, as evcc measured them

    private data class Row(val d: Int, val h: Int, val m: Int, val kwh: Double, val eur: Double, val cable: Int)
    private val december = listOf(
        Row(22, 1, 49, 21.4, 5.33, 319), Row(21, 4, 46, 13.6, 3.48, 961), Row(20, 15, 1, 2.5, 0.57, 24), Row(17, 14, 25, 31.7, 7.62, 982),
        Row(12, 20, 13, 35.8, 8.31, 652), Row(11, 11, 57, 3.5, 1.23, 704), Row(11, 0, 39, 0.2, 0.06, 676), Row(9, 2, 38, 28.9, 7.02, 952),
        Row(5, 16, 18, 24.4, 5.79, 2553), Row(2, 3, 1, 27.5, 6.89, 276), Row(1, 2, 4, 21.4, 5.35, 860),
    )
    private val sessions = december.map { r -> t(r.d, r.h, r.m).let { EvccSession(it, it + r.cable * 60, r.kwh, r.eur, r.eur / r.kwh) } }

    @Test fun decemberShowsWhatEvccMeasured() {
        // The app noticed most of them late, one of them (20 December) not at all, and both of 11 December as one.
        val seen = december.mapIndexedNotNull { i, r ->
            val s = sessions[i]
            if (r.d == 20 || r.d == 11 && r.h == 11) null
            else if (r.d == 11) charge(i + 1L, s.start + 1800, sessions[5].end + 900)
            else charge(i + 1L, s.start + 1800, s.end + 900)
        }
        val now = t(23, 0, 0)
        val claimed = ChargeCalc.claim(ChargeCalc.ofThisCar(sessions, seen, now), seen, now)
        val own = seen.map { ChargeCalc.withSessions(it, claimed.getValue(it.id), tariff) }
        val added = sessions.filter { it !in claimed.values.flatten() }.map { ChargeCalc.fromSession(it, "v", null, tariff) }
        assertEquals(1, added.size); assertEquals(t(20, 15, 1), added.single().startTs); assertNull(added.single().socStart)
        val all = own + added
        assertEquals(210.9, all.sumOf { it.kwh!! }, 0.001) // of the rounded rows; evcc itself says 210.7
        assertEquals(51.65, all.sumOf { it.cost!! }, 0.001)
        assertTrue(all.all { it.source == ChargeCalc.EVCC && !it.provisional })
        seen.forEachIndexed { i, c ->
            val rows = claimed.getValue(c.id)
            assertEquals(rows.sumOf { it.kwh }, own[i].kwh!!, 1e-9); assertEquals(rows.sumOf { it.price!! }, own[i].cost!!, 1e-9)
            assertEquals(rows.minOf { it.start }, own[i].startTs)
        }
    }

    @Test fun importingTwiceChangesNothing() {
        val c = ChargeCalc.withSessions(charge(1, t(22, 2, 0), null).copy(chargeStartTs = t(22, 3, 32)), listOf(sessions[0]), tariff)
        assertEquals(c, ChargeCalc.withSessions(c, listOf(sessions[0]), tariff))
        assertNull(c.endTs) // still plugged in
        assertEquals(t(22, 1, 49), c.startTs); assertEquals(sessions[0].end, c.chargeEndTs); assertEquals(t(22, 3, 32), c.chargeStartTs)
    }

    @Test fun aTypedInPriceStaysButTheMeterCounts() {
        val c = ChargeCalc.withSessions(charge(1, t(22, 2, 0), t(22, 8, 8)).copy(priceManual = true, pricePerKwh = 0.10), listOf(sessions[0]), tariff)
        assertEquals(0.10, c.pricePerKwh!!, 0.0); assertEquals(21.4, c.kwh!!, 0.0); assertEquals(2.14, c.cost!!, 1e-9)
    }

    @Test fun moreInTheBatteryThanFromTheWallboxIsDropped() {
        fun with(kwh: Double) = ChargeCalc.withSessions(charge(1, t(22, 2, 0), t(22, 8, 8)).copy(batteryKwh = kwh), listOf(sessions[0]), tariff).batteryKwh
        assertEquals(19.3, with(19.3)!!, 0.0); assertNull(with(22.9))
    }

    @Test fun aSessionCountsOnceAndGuestsDoNot() {
        val s = EvccSession(t(3, 10, 0), t(3, 14, 0), 10.0, 2.0, 0.2, "mine")
        val guest = EvccSession(t(4, 10, 0), t(4, 14, 0), 30.0, 6.0, 0.2, "guest")
        val two = listOf(charge(1, t(3, 9, 0), t(3, 10, 30)), charge(2, t(3, 10, 40), t(3, 15, 0)))
        assertEquals(mapOf(2L to listOf(s)), ChargeCalc.claim(listOf(s), two, t(5, 0, 0)))
        assertEquals(listOf(s), ChargeCalc.ofThisCar(listOf(s, guest), two, t(5, 0, 0)))
        assertTrue(ChargeCalc.ofThisCar(listOf(s, guest), emptyList(), t(5, 0, 0)).isEmpty())
    }

    // ---- price

    @Test fun energyIsWeightedByTheTariffItWentInAt() {
        // 03:32 to 07:07 with even power would be 69 % cheap; the readings say 86 %.
        val points = listOf(p(t(22, 3, 32), 0.0, true), p(t(22, 6, 0), 18.5 / 21.4 * 100, true), p(t(22, 7, 7), 100.0))
        val parts = ChargeCalc.parts(points, t(22, 3, 32), t(22, 7, 7), 21.4, tariff)
        assertEquals(listOf(0.232, 0.356), parts.map { it.price })
        assertEquals(18.5, parts[0].kwh, 1e-6); assertEquals(2.9, parts[1].kwh, 1e-6)
        assertEquals(24.9, ChargeCalc.average(parts)!! * 100, 0.05)
        assertEquals(5.33, parts.sumOf { it.kwh * it.price }, 0.01)
    }

    @Test fun theTimeOnTheCableBeforeChargingCostsNothing() {
        // Plugged in at 20:00 (expensive), charging from 23:00: only the cheap price counts.
        val points = listOf(p(t(5, 20, 0), 40.0), p(t(5, 23, 0), 40.0, true), p(t(6, 3, 0), 80.0))
        assertEquals(listOf(0.232), ChargeCalc.parts(points, t(5, 23, 0), t(6, 3, 0), 15.0, tariff).map { it.price })
    }

    @Test fun sharesGiveExactlyTheCostOfTheMeter() {
        val s = ChargeCalc.shares(21.4, 5.33, listOf(0.356, 0.232, 0.232))
        assertEquals(18.5, s[0].kwh, 0.05); assertEquals(2.9, s[1].kwh, 0.05)
        assertEquals(21.4, s.sumOf { it.kwh }, 1e-9); assertEquals(5.33, s.sumOf { it.kwh * it.price }, 1e-9)
        assertEquals(1, ChargeCalc.shares(10.0, 2.32, listOf(0.232, 0.356)).size)
        assertTrue(ChargeCalc.shares(10.0, 1.0, listOf(0.232, 0.356)).isEmpty()) // solar: cheaper than any price
        assertTrue(ChargeCalc.shares(10.0, 2.5, listOf(0.2, 0.25001, 0.3, 0.26)).size <= 1)
        val back = ChargeCalc.decode(ChargeCalc.encode(s)); assertEquals(18.5, back[0].kwh, 0.05); assertEquals(0.356, back[1].price, 0.0)
        assertNull(ChargeCalc.encode(emptyList())); assertTrue(ChargeCalc.decode(null).isEmpty())
    }

    @Test fun evccPricesAreKeptAndReused() {
        fun slot(d: Int, h: Int, to: Long, price: Double) = SpotSlot(t(d, h, 0), to, price)
        val old = listOf(slot(5, 22, t(6, 6, 0), 0.232), slot(6, 6, t(6, 22, 0), 0.4))
        val merged = ChargeCalc.mergeSlots(old, listOf(slot(6, 12, t(6, 13, 0), 0.356), slot(6, 13, t(6, 22, 0), 0.356)), t(6, 12, 0))
        assertEquals(listOf(0.232, 0.4, 0.356), merged.map { it.eurPerKwh })
        assertEquals(t(6, 12, 0), merged[1].end); assertEquals(t(6, 22, 0), merged[2].end)
        assertEquals(0.232, ChargeCalc.slotPrice(merged, t(7, 2, 0))!!, 0.0) // the same time a day earlier
        assertNull(ChargeCalc.slotPrice(emptyList(), t(7, 2, 0)))
    }

    // ---- times

    @Test fun chargingStartsWithTheCurrentNotWithTheCable() {
        val w = ChargeCalc.window(listOf(p(t(22, 1, 49), 49.0), p(t(22, 3, 32), 49.0, true), p(t(22, 5, 0), 70.0, true), p(t(22, 7, 7), 100.0), p(t(22, 8, 8), 100.0)))
        assertEquals(t(22, 3, 32), w.start); assertEquals(t(22, 7, 7), w.end)
    }

    /** The night of the limit test: "charging" for a moment when the cable went in, and once more after the stop. */
    @Test fun aMomentOfChargingThatBroughtNothingIsNoCharging() {
        val night = listOf(
            p(t(22, 21, 19), 49.0, true), p(t(22, 21, 20), 49.0), p(t(23, 3, 1), 49.0), p(t(23, 3, 59), 49.0, true), p(t(23, 4, 58), 70.0, true),
            p(t(23, 5, 27), 80.0, true), p(t(23, 5, 28), 80.0), p(t(23, 6, 24), 80.0), p(t(23, 6, 25), 80.0, true), p(t(23, 8, 12), 80.0),
        )
        assertEquals(ChargeCalc.Window(t(23, 3, 59), t(23, 5, 28)), ChargeCalc.window(night))
        // As long as the car charges, nobody knows what it will bring.
        assertEquals(ChargeCalc.Window(t(22, 21, 19), null), ChargeCalc.window(night.take(1)))
        // Nothing but such moments: better those than nothing.
        assertEquals(ChargeCalc.Window(t(22, 21, 19), t(22, 21, 20)), ChargeCalc.window(night.take(3)))
    }

    @Test fun theCurveLeavesOutAnOldLevelSentAgain() {
        val s = listOf(t(23, 3, 59) to 49.0, t(23, 4, 58) to 70.0, t(23, 5, 26) to 70.0, t(23, 5, 27) to 80.0, t(23, 5, 28) to 80.0)
        assertEquals(s.filterIndexed { i, _ -> i != 2 }, ChargeCalc.curve(s, 40.0, dc = false))
        // 100 kW: right for fast charging.
        val fast = listOf(t(23, 5, 0) to 20.0, t(23, 5, 6) to 40.0, t(23, 5, 12) to 60.0)
        assertEquals(fast, ChargeCalc.curve(fast, 50.0, dc = true))
        assertEquals(emptyList<Pair<Long, Double>>(), ChargeCalc.curve(emptyList(), 40.0, null))
    }

    @Test fun aSleepingCarIsTracedBack() {
        // First report at 04:00 with 10 % more already; 10 % an hour from then on, so it began at 03:00.
        val w = ChargeCalc.window(listOf(p(t(22, 1, 0), 40.0), p(t(22, 4, 0), 50.0, true), p(t(22, 5, 0), 60.0, true)))
        assertEquals(t(22, 3, 0), w.start); assertNull(w.end)
        assertEquals(ChargeCalc.Window(null, null), ChargeCalc.window(listOf(p(1, 50.0), p(2, 50.0), p(3, 49.0))))
    }

    private fun trip(from: Long, to: Long, odo: Double, soc: Double?) =
        Trip(vehicleId = "v", startTs = from, endTs = to, distanceKm = 10.0, startOdo = odo - 10, endOdo = odo, endSoc = soc)

    @Test fun theCableFitsBetweenTheTrips() {
        val c = charge(1, t(22, 3, 32), t(22, 8, 17), 49.0, 100.0).copy(odometerKm = 5000.0, chargeStartTs = t(22, 3, 32), chargeEndTs = t(22, 7, 7))
        val trips = listOf(trip(t(22, 1, 20), t(22, 1, 48), 5000.0, 49.0), trip(t(22, 8, 8), t(22, 8, 40), 5010.0, null))
        val f = ChargeCalc.fit(c, trips, emptyList())
        assertEquals(t(22, 1, 48), f.startTs); assertEquals(t(22, 8, 8), f.endTs); assertEquals(t(22, 7, 7), f.chargeEndTs)
        assertEquals(f, ChargeCalc.fit(f, trips, emptyList()))
        // The car reported "not plugged in" in between: then it was plugged in later.
        assertEquals(c.startTs, ChargeCalc.fit(c, trips, listOf(p(t(22, 2, 30), 49.0))).startTs)
        // Another level or mileage: something is missing in between.
        assertEquals(c.startTs, ChargeCalc.fit(c.copy(socStart = 40.0), trips, emptyList()).startTs)
        assertEquals(c.startTs, ChargeCalc.fit(c.copy(odometerKm = 5020.0), trips, emptyList()).startTs)
        // What evcc says about the start is not touched.
        assertEquals(c.startTs, ChargeCalc.fit(c.copy(source = ChargeCalc.EVCC), trips, emptyList()).startTs)
    }

    @Test fun durationAndPowerCountOnlyTheCharging() {
        val c = charge(1, t(22, 1, 49), t(22, 8, 8)).copy(chargeStartTs = t(22, 3, 32), chargeEndTs = t(22, 7, 7), kwh = 21.4)
        assertEquals(215 * 60L, ChargeCalc.seconds(c, t(23, 0, 0))); assertEquals(6.0, ChargeCalc.averageKw(c, t(23, 0, 0))!!, 0.05)
        assertNull(ChargeCalc.seconds(c.copy(chargeStartTs = null), t(23, 0, 0)))
        assertEquals(379 * 60L, ChargeCalc.seconds(c.copy(source = null), t(23, 0, 0))) // older app version
    }

    @Test fun powerOfARunningChargeEndsWithTheLastLevel() {
        val from = t(22, 3, 0)
        val c = charge(1, from, null).copy(chargeStartTs = from, kwh = 3.0)
        val s = VehicleStatus(fetchedAt = from + 3600, updatedAt = from + 3600, charging = true)
        assertEquals(3.0, ChargeCalc.runningKw(c, s, from + 3600)!!, 1e-9)
        // Nothing new from the car for an hour: the power stays.
        assertEquals(3.0, ChargeCalc.runningKw(c, s, from + 7200)!!, 1e-9)
        // The first six minutes, without a charge, and when it does not charge: nothing.
        assertNull(ChargeCalc.runningKw(c.copy(kwh = 0.3), s.copy(updatedAt = from + 300), from + 300))
        assertNull(ChargeCalc.runningKw(null, s, from + 3600))
        assertNull(ChargeCalc.runningKw(c, s.copy(charging = false, plugged = true), from + 3600))
    }

    // ---- energy

    @Test fun usableSizeComesFromTheEnergyLeft() {
        val f = StatusParser.KWH_FACTOR
        val log = listOf(p(1, 82.0, left = 23168.0), p(2, 81.0, left = 22900.0), p(3, 80.0, left = 22600.0), p(4, 20.0, left = 9000.0), p(5, 70.0, left = 30000.0, leftAt = 5000))
        assertEquals(37.9, ChargeCalc.usable(log, f, 45.0)!!.kwh, 0.1)
        assertNull(ChargeCalc.usable(log.take(2), f, 45.0))
    }

    @Test fun batteryEnergyPrefersTheEnergyTheCarReports() {
        val f = StatusParser.KWH_FACTOR
        val points = listOf(p(1, 49.0, left = 13800.0), p(2, 100.0, left = 28170.0))
        assertEquals((28170 - 13800) / 1000.0 * f, ChargeCalc.batteryKwh(points, 49.0, 100.0, f, 37.9)!!, 1e-9)
        // Values that did not move with the level are not used.
        assertEquals(0.51 * 37.9, ChargeCalc.batteryKwh(listOf(p(1, 49.0, left = 13800.0), p(2, 100.0, left = 13900.0)), 49.0, 100.0, f, 37.9)!!, 1e-9)
        assertEquals(0.51 * 37.9, ChargeCalc.batteryKwh(emptyList(), 49.0, 100.0, f, 37.9)!!, 1e-9)
        assertNull(ChargeCalc.batteryKwh(emptyList(), null, 100.0, f, 37.9))
    }

    @Test fun joinedChargesKeepTheMeter() {
        val metered = charge(1, 1000, 9000).copy(source = ChargeCalc.EVCC, kwh = 21.4, meterKwh = 21.4, meterPrice = 0.249, pricePerKwh = 0.249, provisional = false)
        val m = ChargeDedupe.plan(listOf(metered, charge(2, 1300, 9000, 40.0, 90.0).copy(kwh = 22.9, pricePerKwh = 0.30))).update.single()
        assertEquals(21.4, m.kwh!!, 0.0); assertEquals(0.249, m.pricePerKwh!!, 0.0); assertFalse(m.provisional)
    }

    @Test fun `the reading before a charge that was seen late`() {
        fun r(min: Int, soc: Double, charging: Boolean = false, odo: Double? = 500.0) = SocPoint(min * 60L, soc, charging, odo = odo)
        val log = listOf(r(0, 24.0), r(10, 49.0, true), r(12, 54.0, true))
        assertEquals(24.0, ChargeCalc.arrived(log, 600, 49.0, 500.4)!!.soc, 0.0)
        assertNull("driven since", ChargeCalc.arrived(log, 600, 49.0, 502.0))
        assertNull("mileage not known", ChargeCalc.arrived(log, 600, 49.0, null))
        assertNull(ChargeCalc.arrived(listOf(r(0, 24.0, odo = null)), 600, 49.0, 500.0))
        val without = listOf(r(-9, 30.0, odo = 480.0), r(-4, 25.0), r(0, 24.0, odo = null))
        assertEquals("the mileage before still stands", 24.0, ChargeCalc.arrived(without, 600, 49.0, 500.4)!!.soc, 0.0)
        assertNull("driven since that mileage", ChargeCalc.arrived(without, 600, 49.0, 502.0))
        assertNull("the age is that of the last reading", ChargeCalc.arrived(without, 3 * 3600L + 1, 49.0, 500.0))
        assertNull("was charging already", ChargeCalc.arrived(listOf(r(0, 24.0, true)), 600, 49.0, 500.0))
        assertNull("no higher level", ChargeCalc.arrived(log, 600, 24.0, 500.0))
        assertNull("too old", ChargeCalc.arrived(log, 3 * 3600L + 1, 49.0, 500.0))
    }

    @Test fun `when a charge began that was seen late`() {
        fun r(min: Int, soc: Double, charging: Boolean = true) = SocPoint(min * 60L, soc, charging, odo = 500.0)
        val two = listOf(r(0, 24.0, false), r(10, 40.0))
        assertEquals("the speed is not known yet", 600L, ChargeCalc.startSoFar(two, true, 600))
        assertEquals("2 % a minute", 120L, ChargeCalc.startSoFar(two + r(15, 50.0), true, 600))
        assertEquals("never before the car stood there", 0L, ChargeCalc.startSoFar(listOf(r(0, 24.0, false), r(5, 49.0), r(6, 50.0)), true, 300))
        val c = Charge(vehicleId = "v", startTs = 600, endTs = 1200, socStart = 24.0, socEnd = 50.0, odometerKm = 500.0)
        assertEquals(24.0, ChargeCalc.readings(two + r(15, 50.0), c).first().soc, 0.0)
        assertEquals("one that began with its first reading stays", 40.0, ChargeCalc.readings(two + r(15, 50.0), c.copy(socStart = 40.0)).first().soc, 0.0)
    }

}
