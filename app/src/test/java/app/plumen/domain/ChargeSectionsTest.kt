package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeSectionsTest {
    private val t0 = 1_700_000_000L
    private fun at(min: Int) = t0 + min * 60L
    private fun s(vararg p: Pair<Int, Int>) = p.map { at(it.first) to it.second.toDouble() }
    private fun of(samples: List<Pair<Long, Double>>, charging: Map<Long, Boolean> = emptyMap(), start: Int? = null, end: Int? = null, kwh: Double? = 10.0, dc: Boolean = false) =
        ChargeSections.of(samples, charging, start?.let(::at), end?.let(::at), kwh, dc)
    private fun levels(l: List<ChargeSections.Section>) = l.map { it.levelFrom.toInt() to it.levelTo.toInt() }

    @Test fun oneSectionHasTheMeanPowerOfTheCharge() {
        // On the cable from 0, charging from 300 to 420.
        val one = of(s(0 to 40, 300 to 40, 330 to 45, 360 to 50, 390 to 55, 420 to 60, 480 to 60), start = 300, end = 420, kwh = 8.0).single()
        assertEquals(at(300), one.from); assertEquals(at(420), one.to)
        assertEquals(4.0, one.kw!!, 1e-9)
        // Older charges only know the readings.
        assertEquals(one.copy(points = emptyList()), of(s(0 to 40, 300 to 40, 330 to 45, 360 to 50, 390 to 55, 420 to 60, 480 to 60), kwh = 8.0).single().copy(points = emptyList()))
    }

    @Test fun aPauseSeparatesAndTheMeanStays() {
        val l = of(s(0 to 40, 30 to 45, 60 to 50, 90 to 50, 120 to 50, 150 to 55, 180 to 60), start = 0, end = 180, kwh = 8.0)
        assertEquals(listOf(40 to 50, 50 to 60), levels(l))
        assertEquals(at(60), l[0].to); assertEquals(at(120), l[1].from)
        assertEquals(3600L, ChargeSections.pauseSeconds(l))
        assertEquals(8.0, l.sumOf { it.kw!! * it.seconds / 3600 }, 1e-9)
    }

    @Test fun theCarSaysWhetherItIsAPause() {
        val samples = s(0 to 40, 30 to 45, 60 to 50, 95 to 50, 125 to 55, 155 to 60)
        // Slow, but it says that it charges.
        assertEquals(1, of(samples, samples.associate { it.first to true }).size)
        // It stopped at 60 and went on at some time before 155, with the usual speed at 125.
        val coarse = s(0 to 40, 30 to 45, 60 to 50, 155 to 55, 185 to 60)
        val l = of(coarse, mapOf(at(60) to false, at(155) to true))
        assertEquals(listOf(40 to 50, 50 to 60), levels(l))
        assertEquals(at(60), l[0].to); assertEquals(at(125), l[1].from)
    }

    @Test fun shortBreaksAndSlowChargingAreNoPause() {
        assertEquals(1, of(s(0 to 40, 30 to 45, 45 to 45, 75 to 50)).size)
        assertEquals(1, of(s(0 to 40, 30 to 45, 45 to 45, 75 to 50), mapOf(at(30) to false, at(45) to true)).size)
        // A socket: one percent in 25 minutes, read every 5.
        assertEquals(1, of((0..40).map { at(it * 5) to 40.0 + it / 5 }).size)
    }

    @Test fun aSmallSectionStaysWithoutPower() {
        val l = of(s(0 to 40, 30 to 45, 60 to 50, 120 to 50, 135 to 53), kwh = 6.5)
        assertEquals(listOf(40 to 50, 50 to 53), levels(l))
        assertEquals(5.0, l[0].kw!!, 1e-9); assertNull(l[1].kw)
    }

    @Test fun nothingChargedIsNothing() {
        assertEquals(emptyList<ChargeSections.Section>(), of(s(0 to 40, 60 to 40)))
        assertEquals(emptyList<ChargeSections.Section>(), of(emptyList(), start = 0))
        assertEquals(emptyList<ChargeSections.Section>(), of(s(0 to 40), start = 0, end = 60))
    }

    @Test fun whileChargingItEndsAtTheLastLevel() {
        val l = of(s(0 to 12, 30 to 17, 60 to 22), start = 0, kwh = 4.0)
        assertEquals(at(60), l.single().to); assertEquals(4.0, l.single().kw!!, 1e-9)
        assertEquals(12.0, l.single().levelFrom, 0.0)
    }

    @Test fun aLowerLevelInBetweenChangesNothing() {
        assertEquals(listOf(40 to 50), levels(of(s(0 to 40, 10 to 45, 20 to 44, 30 to 50))))
    }

    @Test fun fastChargingNeedsFourPiecesForALine() {
        val four = of(s(0 to 20, 5 to 30, 10 to 40, 16 to 50, 24 to 60, 26 to 61), kwh = 20.5, dc = true)
        val steps = ChargeSections.steps(four, 20.5)
        assertEquals(listOf(20 to 30, 30 to 40, 40 to 50, 50 to 61), steps.map { it.levelFrom.toInt() to it.levelTo.toInt() })
        assertEquals(60.0, steps[0].kw, 1e-9); assertTrue(steps[3].kw < steps[2].kw)
        assertTrue(ChargeSections.steps(of(s(0 to 20, 5 to 30, 10 to 40, 16 to 50), dc = true), 15.0).isEmpty())
        assertEquals(100, ChargeSections.top(72.0)); assertEquals(350, ChargeSections.top(320.0))
    }

    private fun charge(kwh: Double, end: Int?) = app.plumen.db.Charge(vehicleId = "v", startTs = at(0), endTs = end?.let(::at), kwh = kwh, chargeStartTs = at(0), chargeEndTs = end?.let(::at), source = ChargeCalc.LEVEL)
    private fun course(samples: List<Pair<Long, Double>>, charging: Map<Long, Boolean> = emptyMap(), end: Int?) = ChargeSections.course(samples, charging, at(0), end?.let(::at), 13.6, false)

    @Test fun pausesDoNotCountForTimeAndPower() {
        // 52 min, a pause of 1 h 20 min, 60 min.
        val c = charge(13.6, 192)
        val withPause = course(s(0 to 46, 26 to 53, 52 to 61, 132 to 61, 162 to 70, 192 to 78), end = 192)
        assertEquals(80 * 60L, withPause.pauses)
        assertEquals(112 * 60L, ChargeCalc.seconds(c, at(192), withPause.pauses))
        assertEquals(7.29, ChargeCalc.averageKw(c, at(192), withPause.pauses)!!, 0.01)
        assertEquals(13.6, withPause.sections.sumOf { it.kw!! * it.seconds / 3600 }, 1e-9)
        // Without a pause, with a short one, and without readings everything stays as it was.
        for (same in listOf(s(0 to 46, 64 to 56, 128 to 67, 192 to 78), s(0 to 46, 90 to 60, 105 to 60, 192 to 78), emptyList()))
            assertEquals(4.25, ChargeCalc.averageKw(c, at(192), course(same, end = 192).pauses)!!, 0.01)
    }

    @Test fun aPauseAtTheEndDoesNotCountEither() {
        // Finished: the charge itself ends before it.
        assertEquals(0L, course(s(0 to 46, 30 to 55, 60 to 64, 120 to 64), end = 60).pauses)
        // Still on the cable, went on at 150, and the level has not risen yet.
        val samples = s(0 to 46, 30 to 55, 60 to 64, 90 to 64, 150 to 64, 155 to 64)
        val says = mapOf(at(0) to true, at(30) to true, at(60) to false, at(90) to false, at(150) to true, at(155) to true)
        val running = course(samples, says, end = null)
        assertEquals(1, running.sections.size); assertEquals(90 * 60L, running.pauses)
        assertEquals(13.6 / 65 * 60, ChargeCalc.averageKw(charge(13.6, null), at(155), running.pauses)!!, 1e-9)
    }
}
