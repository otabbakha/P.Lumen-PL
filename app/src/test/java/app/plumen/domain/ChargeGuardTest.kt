package app.plumen.domain

import app.plumen.domain.ChargeGuard.Act
import app.plumen.domain.ChargeGuard.Input
import app.plumen.domain.ChargeGuard.Rate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeGuardTest {
    private val t0 = 1_000_000L
    private fun input(now: Long, soc: Double?, at: Long = t0, limit: Int = 90, charging: Boolean = true, rate: Rate? = Rate(16.0, 16.0)) =
        Input(now = now, reportedAt = at, soc = soc, limit = limit, charging = charging, rate = rate)

    /** The car reports only when woken. The guard has to stop it close to the limit, not up to an hour later. */
    @Test fun aNightWithASilentCarStopsAtTheLimit() {
        for (speed in listOf(5.0, 16.0, 22.0)) for (start in listOf(21.0, 48.0, 79.0, 88.0)) {
            var now = t0; var at = t0; var soc = start; var lastWake = 0L; var wakes = 0
            var stoppedAt: Double? = null
            fun real() = start + speed * (now - t0) / 3600.0
            while (stoppedAt == null && now < t0 + 24 * 3600) {
                val s = ChargeGuard.next(input(now, soc, at, rate = null).copy(lastWake = lastWake))
                when (s.act) {
                    Act.WAKE -> { lastWake = now; wakes++; now += 60; at = now; soc = Math.floor(real()); now += 30 }
                    Act.STOP -> stoppedAt = real()
                    // The phone sleeps: only the alarm is on time.
                    Act.NONE -> { assertTrue(s.alarmAt > now); now = s.alarmAt }
                }
            }
            assertTrue("$start % at $speed %/h stopped at $stoppedAt", stoppedAt!! in 89.9..92.0)
            assertTrue("$wakes wake-ups", wakes <= 30)
        }
    }

    /** Nobody stops the car there, but it is asked when the level should be reached, not up to an hour later. */
    @Test fun theCarIsAskedWhenItIsEnough() {
        val i = input(t0, 50.0, limit = 0, rate = Rate(60.0, 60.0))
        assertEquals(t0 + ChargeGuard.FRESH, ChargeGuard.next(i).alarmAt)
        assertEquals(t0 + 1320, ChargeGuard.next(i.copy(target = 72)).alarmAt)
        assertEquals(Act.WAKE, ChargeGuard.next(i.copy(target = 72, now = t0 + 1320)).act)
        // The limit still comes first when it is lower, and a level behind it changes nothing.
        assertEquals(t0 + 600, ChargeGuard.next(i.copy(target = 72, limit = 60)).alarmAt)
        assertEquals(t0 + ChargeGuard.FRESH, ChargeGuard.next(i.copy(target = 45)).alarmAt)
        // Worked out only when the car was asked and did not answer, with a margin of 2 %.
        val silent = i.copy(now = t0 + 1500, lastWake = t0 + 1320)
        assertTrue(ChargeGuard.estimatedAt(silent, 72))
        assertFalse(ChargeGuard.estimatedAt(silent, 74)); assertFalse(ChargeGuard.estimatedAt(silent.copy(lastWake = 0), 72))
    }

    /** While charging, the car's data never gets older than an hour, with or without a limit. */
    @Test fun dataIsNeverOlderThanAnHourWhileCharging() {
        for (limit in listOf(0, 90, 100)) for (speed in listOf(4.0, 13.0)) { // stays below the limit for five hours
            var now = t0; var at = t0; var lastWake = 0L; var oldest = 0L
            while (now < t0 + 5 * 3600) {
                val soc = 20 + speed * (at - t0) / 3600.0
                val s = ChargeGuard.next(input(now, soc, at, limit = limit, rate = null).copy(lastWake = lastWake))
                if (s.act == Act.WAKE) { lastWake = now; now += 60; oldest = maxOf(oldest, now - at); at = now }
                else { assertEquals(Act.NONE, s.act); assertTrue(s.alarmAt > now); now = s.alarmAt }
            }
            assertTrue("$oldest s", oldest in 1..3600)
        }
    }

    /** A wake-up without effect is repeated after ten minutes, not after an hour; later less often. */
    @Test fun silentCarIsAskedAgainSoon() {
        for (charging in listOf(true, false)) {
            val i = input(t0 + 3300 + 600, 30.0, charging = charging).copy(lastWake = t0 + 3300)
            assertEquals(Act.WAKE, ChargeGuard.next(i).act)
            assertEquals(Act.NONE, ChargeGuard.next(i.copy(now = t0 + 3300 + 300)).act)
            assertEquals(t0 + 3900, ChargeGuard.next(i.copy(now = t0 + 3300 + 300)).alarmAt)
        }
        val lost = input(t0 + 8000, 30.0).copy(lastWake = t0 + 7000)
        assertEquals(t0 + 8800, ChargeGuard.next(lost).alarmAt)
        assertEquals(t0 + 10600, ChargeGuard.next(lost.copy(charging = false)).alarmAt)
    }

    /** Out of reach for days: few wake-ups, none after a day, and the phone still reads the status. */
    @Test fun carOutOfReachIsNotWokenForever() {
        for (charging in listOf(true, false)) for (soc in listOf(30.0, 88.0)) {
            var now = t0; var lastWake = 0L; val wakes = mutableListOf<Long>()
            while (now < t0 + 72 * 3600) {
                val s = ChargeGuard.next(input(now, soc, charging = charging, rate = null).copy(lastWake = lastWake))
                if (s.act == Act.WAKE) { lastWake = now; wakes += now; now += 90 }
                else { assertEquals(Act.NONE, s.act); assertTrue(s.alarmAt in now + 1..now + 3600); now = s.alarmAt }
            }
            assertTrue("${wakes.size} wake-ups", wakes.size in 20..45)
            assertTrue(wakes.last() < t0 + 24 * 3600)
            val later = input(now, soc, charging = charging, rate = null).copy(lastWake = lastWake)
            assertTrue(ChargeGuard.next(later).gaveUp)
            // It reports again: everything as before.
            assertFalse(ChargeGuard.next(later.copy(reportedAt = now - 60)).gaveUp)
            assertEquals(Act.WAKE, ChargeGuard.next(later.copy(reportedAt = now - 3300)).act)
        }
    }

    @Test fun parkedCarIsCheckedForTheCable() {
        assertEquals(t0 + 1800, ChargeGuard.parkedCheck(t0, t0 - 60))
        assertNull(ChargeGuard.parkedCheck(t0, t0 - 12 * 3600))
        assertNull(ChargeGuard.parkedCheck(t0, null))
    }

    @Test fun wakesWhenTheLimitIsDueNotAfterAnHour() {
        // 87 % at 16 %/h: 90 % after 11 minutes.
        assertEquals(Act.NONE, ChargeGuard.next(input(t0 + 600, 87.0)).act)
        assertEquals(Act.WAKE, ChargeGuard.next(input(t0 + 680, 87.0)).act)
        // Far from the limit: hourly.
        assertEquals(Act.NONE, ChargeGuard.next(input(t0 + 3200, 30.0)).act)
        assertEquals(Act.WAKE, ChargeGuard.next(input(t0 + 3300, 30.0)).act)
    }

    @Test fun stopIsCheckedAndRepeated() {
        val i = input(t0, 91.0)
        assertEquals(Act.STOP, ChargeGuard.next(i).act)
        val sent = i.copy(lastStop = t0, stopTries = 1)
        assertEquals(Act.NONE, ChargeGuard.next(sent.copy(now = t0 + 60)).act)
        assertEquals(Act.WAKE, ChargeGuard.next(sent.copy(now = t0 + 90)).act)
        assertEquals(Act.NONE, ChargeGuard.next(sent.copy(now = t0 + 200, lastWake = t0 + 90)).act)
        assertEquals(Act.STOP, ChargeGuard.next(sent.copy(now = t0 + 600, lastWake = t0 + 90)).act)
        assertEquals(Act.NONE, ChargeGuard.next(sent.copy(now = t0 + 600, stopTries = ChargeGuard.MAX_STOPS)).act)
    }

    @Test fun carThatDoesNotAnswerIsStoppedByTheMeasuredSpeed() {
        // 88 % half an hour ago at 16 %/h = 96 %, the wake-up two minutes ago brought nothing.
        val i = input(t0 + 1800, 88.0).copy(lastWake = t0 + 1680)
        assertEquals(Act.STOP, ChargeGuard.next(i).act)
        // Never by the assumed speed.
        assertTrue(ChargeGuard.next(i.copy(rate = null)).act != Act.STOP)
    }

    @Test fun noStopWithoutLimitOrWhenStartedByHand() {
        for (i in listOf(input(t0 + 60, 95.0, limit = 0), input(t0 + 60, 95.0, limit = 100), input(t0 + 60, 95.0).copy(released = true)))
            assertEquals(Act.NONE, ChargeGuard.next(i).act)
    }

    @Test fun pluggedInButNotCharging() {
        val i = input(t0 + 3600, 60.0, charging = false)
        assertEquals(Act.WAKE, ChargeGuard.next(i).act)
        assertEquals(Act.NONE, ChargeGuard.next(i.copy(wakeIdle = false)).act)
        // Without a limit it is left asleep; while it charges, its data stay fresh all the same.
        for (limit in listOf(0, 100)) {
            assertEquals(Act.NONE, ChargeGuard.next(i.copy(limit = limit)).act)
            assertEquals(Act.WAKE, ChargeGuard.next(i.copy(limit = limit, charging = true)).act)
        }
        assertEquals(Act.NONE, ChargeGuard.next(i.copy(lastWake = t0 + 3300)).act)
        // At the limit and stopped: no command.
        assertEquals(Act.NONE, ChargeGuard.next(input(t0 + 60, 92.0, charging = false)).act)
    }

    @Test fun sleepingCarDoesNotKeepThePhoneAwake() {
        for (hours in listOf(0, 1, 5, 30)) for (woken in listOf(0L, t0 + 60)) {
            val i = input(t0 + hours * 3600L + 120, 60.0, charging = false).copy(lastWake = woken)
            for (quiet in listOf(i.copy(limit = 0), i.copy(limit = 100), i.copy(wakeIdle = false), i.copy(low12v = true))) {
                val s = ChargeGuard.next(quiet)
                assertEquals(Act.NONE, s.act)
                assertTrue("$hours h: ${s.alarmAt - i.now} s", s.alarmAt >= i.now + 900)
            }
        }
    }

    @Test fun weak12vBatteryLetsTheCarSleepUnlessItCharges() {
        val idle = input(t0 + 3600, 60.0, charging = false).copy(low12v = true)
        val step = ChargeGuard.next(idle)
        assertEquals(Act.NONE, step.act)
        assertTrue(step.spared)
        assertFalse(ChargeGuard.next(idle.copy(now = t0 + 60)).spared)
        assertFalse(ChargeGuard.next(idle.copy(wakeIdle = false)).spared)
        // While it charges, the hour and the limit count as before.
        assertEquals(Act.WAKE, ChargeGuard.next(input(t0 + 3300, 30.0).copy(low12v = true)).act)
        assertEquals(Act.STOP, ChargeGuard.next(input(t0, 91.0).copy(low12v = true)).act)
    }

    @Test fun weak12vBatteryInPercentOrVolts() {
        fun low(v: Double?) = VehicleStatus(fetchedAt = t0, battery12v = v).low12v
        for (v in listOf(49.9, 20.0, 12.1)) assertTrue("$v", low(v))
        for (v in listOf(null, 0.0, 50.0, 83.5, 99.0, 12.2, 14.4)) assertFalse("$v", low(v))
    }

    @Test fun speedFromTheCarAndFromTheLog() {
        val s = VehicleStatus(fetchedAt = t0, soc = 80.0, remainingChargeSec = 7200)
        assertEquals(10.0, ChargeGuard.rate(s, emptyList())!!.fast, 1e-9)
        val log = listOf(SocPoint(t0 - 9000, 20.0, true), SocPoint(t0 - 3600, 64.0, true), SocPoint(t0, 80.0, true))
        val r = ChargeGuard.rate(s, log)!!
        assertEquals(16.0, r.fast, 1e-9); assertEquals(10.0, r.slow, 1e-9)
        assertNull(ChargeGuard.rate(s.copy(remainingChargeSec = null), log.map { it.copy(charging = false) }))
    }

    @Test fun chargingDoesNotGoOnTheSameNight() {
        // 90 % at 20:07; without an own time the car would have started again at 23:00.
        assertEquals(19 to 40, ChargeGuard.holdTime(20 * 60 + 7, null))
        assertEquals(19 to 40, ChargeGuard.holdTime(20 * 60 + 7, 22 to 30))
        // Own start at 22:30, full at 02:00: the next start is far away, it stays.
        assertNull(ChargeGuard.holdTime(2 * 60, 22 to 30))
        assertEquals(23 to 50, ChargeGuard.holdTime(12, null))
    }

    /** If the car takes a time that has just passed as "start at once", the third stop holds. */
    @Test fun stopWithoutEffectSwitchesToALaterTime() {
        val now = 20 * 60 + 7
        assertEquals(19 to 40, ChargeGuard.holdTime(now, null, tries = 1))
        assertEquals(23 to 50, ChargeGuard.holdTime(now, null, tries = 2))
        // Also instead of the own time: 06:00 is 15 hours away, but earlier than now.
        assertNull(ChargeGuard.holdTime(15 * 60, 6 to 0, tries = 1))
        assertEquals(23 to 50, ChargeGuard.holdTime(15 * 60, 6 to 0, tries = 2))
        // Shortly before midnight 23:50 would be too soon.
        assertEquals(12 to 0, ChargeGuard.holdTime(23 * 60 + 40, null, tries = 2))
    }

    @Test fun ownDelayedChargingComesBack() {
        val r = ChargeGuard.Restore(now = t0, connected = false, driven = true, newPlugIn = false, delayed = false, soc = 91.0, limit = 90)
        // Driven away.
        assertTrue(ChargeGuard.restoreNow(r))
        // Not driven since the stop: the limit holds, whatever the car says about the cable.
        assertFalse(ChargeGuard.restoreNow(r.copy(driven = false)))
        assertFalse(ChargeGuard.restoreNow(r.copy(driven = false, connected = true, soc = 60.0)))
        assertFalse(ChargeGuard.restoreNow(r.copy(driven = false, delayed = true)))
        // Plugged in again without a drive: clearly below the limit it may charge, at the limit it may not.
        val replug = r.copy(driven = false, connected = true, newPlugIn = true)
        assertTrue(ChargeGuard.restoreNow(replug.copy(soc = 80.0)))
        assertTrue(ChargeGuard.restoreNow(replug.copy(limit = 0)))
        assertFalse(ChargeGuard.restoreNow(replug.copy(soc = 89.0)))
        assertFalse(ChargeGuard.restoreNow(replug.copy(soc = 89.0, delayed = true)))
        assertFalse(ChargeGuard.restoreNow(replug.copy(soc = 60.0, connected = false)))
        val again = r.copy(connected = true)
        // Plugged in anew below the limit; at the limit, "charge now" would go past it.
        assertTrue(ChargeGuard.restoreNow(again.copy(soc = 60.0)))
        assertFalse(ChargeGuard.restoreNow(again))
        assertTrue(ChargeGuard.restoreNow(again.copy(delayed = true)))
        assertTrue(ChargeGuard.restoreNow(again.copy(limit = 0)))
        // Not too often, and at most five times, with or without the cable.
        assertFalse(ChargeGuard.restoreNow(r.copy(lastTry = t0 - 60, tries = 1)))
        assertFalse(ChargeGuard.restoreNow(r.copy(tries = 5)))
        assertFalse(ChargeGuard.restoreNow(again.copy(soc = 60.0, tries = 5)))
        assertTrue(ChargeGuard.restoreNow(again.copy(soc = 60.0, tries = 4)))
    }

    @Test fun aHeldCarWithoutTheCableIsAskedOnceAnHour() {
        val stop = t0 - 2 * 3600
        assertTrue(ChargeGuard.wakeHeld(t0, reportedAt = t0 - 3300, lastWake = t0 - 3400, heldSince = stop))
        assertFalse(ChargeGuard.wakeHeld(t0, reportedAt = t0 - 600, lastWake = t0 - 3400, heldSince = stop))
        // It does not answer: not more often than every hour, and not for longer than six hours.
        assertFalse(ChargeGuard.wakeHeld(t0, reportedAt = t0 - 7000, lastWake = t0 - 600, heldSince = stop))
        assertFalse(ChargeGuard.wakeHeld(t0, reportedAt = t0 - 7000, lastWake = t0 - 7000, heldSince = t0 - 6 * 3600))
    }

    @Test fun anOldLevelIsNotAFreshReport() {
        val s = VehicleStatus(fetchedAt = t0, updatedAt = t0, energyAt = t0 - 1678, charging = true, soc = 70.0)
        assertEquals(t0 - 1678, s.levelAt)
        assertEquals(t0, s.copy(energyAt = t0 - 30).levelAt)
        assertEquals(t0, s.copy(charging = false).levelAt)
        assertEquals(t0, s.copy(energyAt = t0 - 5 * 3600).levelAt)
        assertEquals(t0, s.copy(energyAt = null).levelAt)
    }

    @Test fun onlyDrivingCountsAsUnplugged() {
        assertEquals(false, ChargeGuard.driven(12000.0, 12000.0, moving = false))
        assertEquals(false, ChargeGuard.driven(12000.0, 12000.3, moving = false))
        assertEquals(true, ChargeGuard.driven(12000.0, 12000.8, moving = false))
        assertEquals(true, ChargeGuard.driven(12000.0, 12000.0, moving = true))
        assertEquals(null, ChargeGuard.driven(null, 12000.0, moving = false))
        assertEquals(null, ChargeGuard.driven(12000.0, null, moving = false))
    }

    @Test fun heldCarIsLookedAtMoreOftenWithoutTheCable() {
        // Stopped an hour ago, last driven yesterday: still watched, every ten minutes.
        assertEquals(t0 + 600, ChargeGuard.parkedCheck(t0, t0 - 20 * 3600, heldSince = t0 - 3600))
        assertEquals(null, ChargeGuard.parkedCheck(t0, t0 - 20 * 3600, heldSince = t0 - 13 * 3600))
        assertEquals(t0 + 1800, ChargeGuard.parkedCheck(t0, t0 - 3600))
    }

    @Test fun nothingToRestoreWhenTheCarShowsIt() {
        val s = VehicleStatus(fetchedAt = t0, updatedAt = t0, nextDelayedTime = "PT22H30M")
        assertTrue(ChargeGuard.restored(s, delayed = true, own = 22 to 30, lastTry = t0 - 60))
        assertFalse(ChargeGuard.restored(s, delayed = true, own = 23 to 0, lastTry = t0 - 60))
        assertFalse(ChargeGuard.restored(s, delayed = true, own = null, lastTry = t0 - 60))
        // Not sent yet, or a report from before the try.
        assertFalse(ChargeGuard.restored(s, delayed = true, own = 22 to 30, lastTry = 0))
        assertFalse(ChargeGuard.restored(s, delayed = true, own = 22 to 30, lastTry = t0))
        // "Charge now" shows only while it charges.
        assertFalse(ChargeGuard.restored(s, delayed = false, own = 22 to 30, lastTry = t0 - 60))
        assertTrue(ChargeGuard.restored(s.copy(charging = true), delayed = false, own = null, lastTry = t0 - 60))
    }
}
