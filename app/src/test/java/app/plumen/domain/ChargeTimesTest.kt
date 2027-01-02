package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All cars and charges here are made up. */
class ChargeTimesTest {
    private val t0 = 1_700_000_000L

    /** A charge from [from] % at [perHour] % an hour, whose remaining time counts to [end] %; a reading every 5 min, in whole percent like the car. */
    private fun log(from: Double, perHour: Double, end: Int, min: Int, left: (Double) -> Long = { ((end - it) / perHour * 3600).toLong() }) = (0..min step 5).map { m ->
        val soc = from + perHour * m / 60
        SocPoint(t0 + m * 60L, Math.floor(soc), charging = true, leftSec = left(soc))
    }

    private fun car(log: List<SocPoint>, dc: Boolean = false, left: Long? = log.last().leftSec) = ChargeTimes.with(
        VehicleStatus(fetchedAt = log.last().ts, updatedAt = log.last().ts, soc = log.last().soc, charging = true, chargingMode = if (dc) "Quick" else "Slow", remainingChargeSec = left), log,
    )
    private fun VehicleStatus.at(target: Int) = reachAt(target, updatedAt!!)

    @Test fun aCarThatStopsAt80ByItself() {
        val s = car(log(40.0, 20.0, 80, 30))
        assertEquals(80, s.chargeTo)
        // Without a limit of the app: 80 % is the end, there is no "full".
        assertEquals(listOf(80), s.chargeTimes(0, t0).map { it.level })
        val end = s.at(100)!!
        assertEquals(s.updatedAt!! + s.remainingChargeSec!!, end.at); assertEquals(false, end.about)
        // A limit of the app above that is never reached, one below is: 20 of the 30 % that are left.
        assertEquals(80, s.at(90)!!.level)
        assertEquals(listOf(70, 80), s.chargeTimes(70, t0).map { it.level })
        assertEquals(s.updatedAt!! + s.remainingChargeSec!! * 2 / 3, s.at(70)!!.at.toDouble(), 2.0)
    }

    private fun assertEquals(a: Long, b: Double, d: Double) = org.junit.Assert.assertEquals(a.toDouble(), b, d)

    @Test fun aCarThatGoesOnTo100() {
        val s = car(log(40.0, 20.0, 100, 30))
        assertEquals(100, s.chargeTo)
        assertEquals(listOf(80, 100), s.chargeTimes(80, t0).map { it.level })
        assertEquals("only one time when the limit is 100 %", listOf(100), s.chargeTimes(100, t0).map { it.level })
        assertEquals(false, s.at(80)!!.about)
    }

    @Test fun aboutUntilTheReadingsTell() {
        val first = car(log(40.0, 20.0, 80, 5))
        assertNull(first.chargeTo); assertTrue(first.at(100)!!.about)
        // Above 80 % it is clear at once.
        assertEquals(100, car(log(82.0, 20.0, 100, 5)).chargeTo)
        // A wallbox that follows the sun: every reading has its own speed, and the end is still found.
        var soc = 40.0
        val sun = (0..60 step 5).map { m ->
            val perHour = if (m / 15 % 2 == 0) 10.0 else 22.0
            SocPoint(t0 + m * 60L, Math.floor(soc), charging = true, leftSec = ((100 - soc) / perHour * 3600).toLong()).also { soc += perHour / 12 }
        }
        assertEquals(100, car(sun).chargeTo)
        // While it heats, the rise says nothing.
        assertNull(car(log(40.0, 20.0, 80, 30).map { it.copy(precond = true) }).chargeTo)
    }

    @Test fun aFastChargerGetsSlower() {
        // 120 % an hour now, but the reported time to 100 % already counts the slow end: twice as long.
        val full = log(20.0, 120.0, 100, 15) { ((100 - it) / 120 * 2 * 3600).toLong() }
        assertNull("neither fits", car(full, dc = true).chargeTo)
        assertTrue(car(full, dc = true).at(80)!!.about)
        val care = car(log(20.0, 60.0, 80, 25), dc = true)
        assertEquals(80, care.chargeTo); assertEquals(listOf(80), care.chargeTimes(0, t0).map { it.level })
    }

    @Test fun noRemainingTimeBelow100IsUnknown() {
        // The car says "PT0S" at 61 %: from the speed of the readings, and only as an estimate.
        val slow = car(log(57.0, 4.0, 100, 60) { 0 })
        assertEquals(61.0, slow.soc!!, 0.0)
        val at = slow.at(100)!!
        assertTrue(at.about); assertEquals(slow.updatedAt!! + 39 * 900L, at.at)
        // Too short for a speed: no time at all instead of a wrong one.
        assertNull(car(log(61.0, 4.0, 100, 15) { 0 }).at(100))
        assertEquals(emptyList<ChargeAt>(), car(log(61.0, 4.0, 100, 15) { 0 }).chargeTimes(80, t0))
        // Full.
        assertNull(car(listOf(SocPoint(t0, 100.0, true, leftSec = 0))).at(100))
        // A fast charger has no steady speed up to 100 %.
        val dc = car(log(40.0, 60.0, 100, 30) { 0 }, dc = true)
        assertNull(dc.at(100)); assertEquals(listOf(80), dc.chargeTimes(80, t0).map { it.level })
    }

    @Test fun neverATimeThatHasPassed() {
        val s = car(log(40.0, 20.0, 100, 30))
        val at = s.reachAt(70, s.updatedAt!!)!!.at
        assertNull(s.reachAt(70, at)); assertNull(s.reachAt(70, at + 120))
        assertEquals(listOf(100), s.chargeTimes(70, at + 120).map { it.level })
        assertNull("not charging", s.copy(charging = false).reachAt(100, t0))
    }

    @Test fun onlyTheChargeUnderWayCounts() {
        val before = log(60.0, 20.0, 100, 30).map { it.copy(ts = it.ts - 86400) }
        assertEquals(7, ChargeTimes.run(before + log(40.0, 20.0, 80, 30)).size)
        assertEquals(80, ChargeTimes.with(car(log(40.0, 20.0, 80, 30)), before + log(40.0, 20.0, 80, 30)).chargeTo)
    }

    @Test fun theGuardCountsToTheSameEnd() {
        val s = VehicleStatus(fetchedAt = t0, soc = 60.0, charging = true, remainingChargeSec = 3600)
        assertEquals(40.0, ChargeGuard.rate(s, emptyList())!!.fast, 1e-9)
        assertEquals(20.0, ChargeGuard.rate(s.copy(chargeTo = 80), emptyList())!!.fast, 1e-9)
        assertNull(ChargeGuard.rate(s.copy(chargeTo = 80, soc = 80.0), emptyList()))
    }

    @Test fun theRemainingTimeIsKeptAndInTheReport() {
        val p = SocPoint(t0, 61.0, charging = true, leftSec = 5400)
        assertEquals(p, SocLog.decode(SocLog.encode(listOf(p))).single())
        assertTrue(SocLog.all(listOf(p), t0) { "" }.single().endsWith("charging · remaining 90 min"))
        // A log of an older version.
        assertNull(SocLog.decode("$t0,61.0,1,0,500.0").single().leftSec)
    }
}
