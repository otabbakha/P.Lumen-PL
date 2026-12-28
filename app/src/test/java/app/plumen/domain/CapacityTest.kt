package app.plumen.domain

import app.plumen.db.Charge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All numbers are made up. */
class CapacityTest {
    private val day = 86400L
    /** A home charge from [from] to [to] %, metered so that the battery holds [kwh] kWh. */
    private fun metered(n: Int, from: Double, to: Double, kwh: Double) = Charge(
        vehicleId = "v", startTs = n * day, endTs = n * day + 20000, chargeStartTs = n * day, chargeEndTs = n * day + 18000,
        socStart = from, socEnd = to, meterKwh = kwh * (to - from) / 100 / 0.88, dc = false, source = ChargeCalc.EVCC,
    )
    private fun rise(n: Int, percent: Double, wh: Double, climate: Boolean = false) = Capacity.Rise(n * day, n * day + 10000, percent, wh, climate)
    private fun p(ts: Long, soc: Double, charging: Boolean, wh: Double?, precond: Boolean = false, at: Long? = ts, odo: Double? = 1000.0) =
        SocPoint(ts, soc, charging, precond, odo, wh?.let { BatteryLoad(it, null, null, at) })

    @Test fun threeMeteredChargesAreEnough() {
        val two = listOf(metered(1, 20.0, 80.0, 40.0), metered(2, 30.0, 80.0, 42.0))
        assertNull(Capacity.fromMeter(two, emptyList(), 46.0))
        val c = Capacity.fromMeter(two + metered(3, 40.0, 90.0, 41.0), emptyList(), 46.0)!!
        assertEquals(41.0, c.kwh, 0.001)
        assertEquals(3, c.charges)
    }

    @Test fun onlyTheNewestTenCount() {
        val old = (1..5).map { metered(it, 20.0, 80.0, 46.0) }
        val new = (6..15).map { metered(it, 20.0, 80.0, 40.0) }
        assertEquals(Capacity(40.0, 10).charges, Capacity.fromMeter(old + new, emptyList(), 46.0)!!.charges)
        assertEquals(40.0, Capacity.fromMeter(old + new, emptyList(), 46.0)!!.kwh, 0.001)
    }

    @Test fun chargesThatSayNothingAreLeftOut() {
        val good = (1..3).map { metered(it, 20.0, 80.0, 40.0) }
        val bad = listOf(
            metered(4, 60.0, 80.0, 30.0),                       // a small rise
            metered(5, 20.0, 80.0, 30.0).copy(dc = true),
            metered(6, 20.0, 80.0, 30.0).copy(source = ChargeCalc.LEVEL),
            metered(7, 20.0, 80.0, 30.0).copy(endTs = null),    // still plugged in
            metered(8, 20.0, 80.0, 30.0).copy(socStart = null),
            metered(9, 20.0, 80.0, 12.0),                       // evcc missed most of it
            metered(10, 20.0, 80.0, 30.0),                      // with climate control
        )
        val c = Capacity.fromMeter(good + bad, listOf(rise(10, 0.0, 0.0, climate = true)), 46.0)!!
        assertEquals(40.0, c.kwh, 0.001)
        assertEquals(3, c.charges)
    }

    @Test fun oneChargeWithAGapDoesNotMoveTheValue() {
        val l = (1..4).map { metered(it, 20.0, 80.0, 40.0) } + metered(5, 20.0, 80.0, 28.0)
        assertEquals(40.0, Capacity.fromMeter(l, emptyList(), 46.0)!!.kwh, 0.001)
    }

    @Test fun withoutAWallboxTheCarsOwnValuesCountTogether() {
        // 300 Wh per percent, as reported; the factor makes 40.29 kWh of it.
        val l = listOf(rise(1, 40.0, 12000.0), rise(2, 30.0, 9300.0), rise(3, 30.0, 8700.0), rise(4, 5.0, 9000.0), rise(5, 50.0, 25000.0, climate = true))
        val c = Capacity.of(emptyList(), l, StatusParser.KWH_FACTOR, 46.0)!!
        assertEquals(30 * StatusParser.KWH_FACTOR, c.kwh, 0.001)
        assertEquals(3, c.charges)
        assertEquals(30.0, Capacity.of(emptyList(), l, 1.0, 34.0)!!.kwh, 0.001)
    }

    @Test fun tooLittleFromTheCar() {
        assertNull(Capacity.fromCar(listOf(rise(1, 60.0, 18000.0), rise(2, 60.0, 18000.0)), 1.0, null))
        assertNull(Capacity.fromCar((1..4).map { rise(it, 20.0, 6000.0) }, 1.0, null)) // 80 % in all
        assertNull(Capacity.fromCar((1..4).map { rise(it, 40.0, 30000.0) }, 1.0, 46.0)) // cannot be right
    }

    @Test fun manySmallChargesReachFurtherBack() =
        assertEquals(10, Capacity.fromCar((1..20).map { rise(it, 10.0, 3000.0) }, 1.0, null)!!.charges)

    @Test fun theWallboxComesFirst() {
        val rises = (1..3).map { rise(it + 20, 40.0, 13000.0) }
        assertEquals(40.0, Capacity.of((1..3).map { metered(it, 20.0, 80.0, 40.0) }, rises, 1.0, 46.0)!!.kwh, 0.001)
    }

    /** The sheet says which charges count: with a wallbox only those at home. */
    @Test fun itKnowsWhichChargesCount() {
        val rises = (1..3).map { rise(it + 20, 40.0, 13000.0) }
        val home = (1..3).map { metered(it, 20.0, 80.0, 40.0) }
        assertEquals(true, Capacity.of(home, rises, 1.0, 46.0)!!.wallbox)
        assertEquals("too few at home", false, Capacity.of(home.take(2), rises, 1.0, 46.0)!!.wallbox)
        assertEquals("without a wallbox", false, Capacity.of(emptyList(), rises, 1.0, 46.0)!!.wallbox)
        assertEquals("the demo", false, Capacity(46.0, 12).wallbox)
    }

    @Test fun readingsBecomeCharges() {
        val log = listOf(
            p(0, 40.0, false, 12000.0), p(100, 40.0, true, 12000.0), p(200, 50.0, true, 15000.0, at = 200 + 900), p(300, 60.0, true, 18000.0), p(400, 60.0, false, 18000.0),
            p(5000, 30.0, true, null, precond = true), p(5100, 40.0, true, null), p(5200, 40.0, false, null),
            p(9000, 20.0, true, 6000.0), p(9100, 30.0, true, 9000.0), // still going on
        )
        assertEquals(listOf(Capacity.Rise(100, 300, 20.0, 6000.0, false), Capacity.Rise(5000, 5100, 0.0, 0.0, true)), Capacity.rises(log))
    }

    @Test fun drivenInBetweenIsAnotherCharge() {
        val log = listOf(p(100, 40.0, true, 12000.0), p(200, 60.0, true, 18000.0), p(9000, 70.0, true, 21000.0, odo = 1040.0), p(9100, 80.0, true, 24000.0, odo = 1040.0), p(9200, 80.0, false, 24000.0, odo = 1040.0))
        assertEquals(listOf(20.0, 10.0), Capacity.rises(log).map { it.percent })
    }

    @Test fun aChargeIsKeptOnceAndWhole() {
        val whole = Capacity.Rise(100, 900, 50.0, 15000.0, false); val rest = Capacity.Rise(500, 900, 20.0, 6000.0, false); val next = Capacity.Rise(2000, 2900, 30.0, 9000.0, false)
        assertEquals(listOf(whole, next), Capacity.merge(listOf(whole), listOf(rest, next)))
        assertEquals(listOf(whole), Capacity.merge(listOf(rest), listOf(whole)))
        assertTrue(Capacity.merge((1..60).map { rise(it, 10.0, 1.0) }, emptyList()).size <= 40)
    }

    @Test fun keptAsText() {
        val l = listOf(rise(1, 40.0, 12000.5), rise(2, 0.0, 0.0, climate = true))
        assertEquals(l, Capacity.decode(Capacity.encode(l)))
        for (s in listOf(null, "", "x", "1,2,3")) assertEquals(emptyList<Capacity.Rise>(), Capacity.decode(s))
    }
}
