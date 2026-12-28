package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CableTrustTest {
    private val t = 1898589600L
    private var trust = CableTrust()

    /** One reading, [min] minutes after the start. */
    private fun read(
        min: Int, plugged: Boolean?, charging: Boolean = false, soc: Double = 60.0, km: Double = 100.0, status: String? = null,
        excused: Boolean = false, moving: Boolean = false, saidAt: Int? = null, movingAt: Int? = null, kmAt: Int? = null,
    ): CableTrust {
        fun at(m: Int?) = m?.let { t + it * 60 }
        val s = VehicleStatus(fetchedAt = t + min * 60, plugged = plugged == true, charging = charging, soc = soc, odometerKm = km, odometerAt = at(kmAt), moving = moving, movingAt = at(movingAt))
        trust = trust.next(s, CableTrust.Said(plugged, status ?: if (charging) "InProgress" else "Disconnected", at(saidAt)), excused)
        return trust
    }

    private fun falseAlarm(min: Int) { read(min, true); read(min + 10, false) }

    @Test fun twiceInARowWithoutChargingIsEnough() {
        falseAlarm(0)
        assertFalse(read(100, true).doubt)
        read(110, false)
        assertTrue(read(200, true).doubt)
        assertEquals("\"plugged in\" alone counts: no · without charging, in a row: 2 · then charged, in a row: 0 · now: not charged", trust.summary())
    }

    @Test fun silenceIsNoEnd() {
        read(0, true); read(10, null); read(20, true); read(30, null)
        assertEquals(0, trust.wrong)
        assertEquals(1, read(40, false).wrong)
        // Driven away without another word about the cable.
        read(50, true); assertEquals(2, read(60, null, km = 105.0).wrong)
        assertNull(trust.session)
    }

    /** Announced by "plugged in", then charged, then unplugged. */
    private fun realCharge(min: Int) { read(min, true); assertFalse(read(min + 10, true, charging = true).doubt); read(min + 60, false) }

    @Test fun onlyThreeAnnouncedChargesInARowBringTrustBack() {
        falseAlarm(0); falseAlarm(20)
        realCharge(100)
        assertTrue("after one charge still not shown", read(200, true).doubt); read(210, false)
        assertEquals("a wrong one starts the count anew", 0, trust.right)
        realCharge(300); realCharge(400)
        assertTrue(trust.off); assertEquals(2, trust.right)
        realCharge(500)
        // Believed again, but now once is enough.
        assertFalse(read(600, true).doubt); assertEquals(1, trust.wrong)
        assertTrue(read(610, false).off); assertEquals(0, trust.right)
    }

    @Test fun whatWasSavedBeforeStaysReadable() {
        val old = app.plumen.core.AppJson.decodeFromString(CableTrust.serializer(), """{"wrong":2,"off":true}""")
        assertEquals(CableTrust(2, true), old)
    }

    @Test fun aChargeCountsForItselfButOnlyAnnouncedForTheNextOnes() {
        falseAlarm(0); falseAlarm(20)
        // Said nothing before: this charge is real to its end, the next "plugged in" is still doubted.
        assertFalse(read(100, true, charging = true).doubt)
        assertFalse(read(110, true, soc = 80.0).doubt); assertTrue(read(115, true, soc = 80.0).off)
        read(120, false, soc = 80.0)
        assertTrue(read(200, true, soc = 80.0).doubt)
        assertEquals(0, trust.right)
        // Now the same session charges after it was announced: shown, and counted once.
        assertFalse(read(210, true, charging = true, soc = 80.0).doubt)
        read(290, true, soc = 90.0); assertEquals(1, trust.right)
    }

    @Test fun aCarThatWasNeverDoubtedStartsAtZeroAfterACharge() {
        falseAlarm(0); assertEquals(1, trust.wrong)
        read(100, true); assertEquals(0, read(110, true, charging = true).wrong)
    }

    @Test fun chargingCanAlsoBeSeenInTheLevel() {
        falseAlarm(0)
        read(20, true, soc = 50.0); read(80, true, soc = 58.0)
        assertEquals(0, read(90, false, soc = 58.0).wrong)
        // A warmer battery is no charge.
        read(100, true, soc = 58.0); read(110, true, soc = 59.0)
        assertEquals(1, read(120, false, soc = 59.0).wrong)
    }

    @Test fun pluggedInOnPurposeWithoutChargingDoesNotCount() {
        repeat(3) { read(it * 100, true); read(it * 100 + 10, true, excused = true); read(it * 100 + 20, false) }
        assertEquals(CableTrust(), trust)
        // States that need a cable.
        listOf("Stopped", "Finished", "Failure").forEachIndexed { i, st -> read(1000 + i * 100, true, status = st); read(1010 + i * 100, false) }
        assertEquals(CableTrust(), trust)
        fun s(soc: Double, delayed: String? = null) = VehicleStatus(fetchedAt = t, soc = soc, nextDelayedTime = delayed)
        assertTrue(CableTrust.mayWait(s(79.0), 80)); assertFalse(CableTrust.mayWait(s(78.0), 80))
        assertTrue(CableTrust.mayWait(s(95.0), 0)); assertFalse(CableTrust.mayWait(s(94.0), 0)); assertTrue(CableTrust.mayWait(s(95.0), 100))
        assertTrue(CableTrust.mayWait(s(50.0, "PT22H30M"), 0)); assertFalse(CableTrust.mayWait(s(50.0, "PT0S"), 0))
    }

    @Test fun pluggedInWhileMovingIsWrongAtOnce() {
        assertTrue(read(0, true, moving = true, movingAt = 0, saidAt = 0).doubt)
        assertTrue(read(10, true).doubt)
    }

    @Test fun anOldMovingAfterTheArrivalIsNoDrive() {
        // Arrived, plugged in, and the last report from the road still counts as fresh.
        listOf(6, 9, 12).forEach { assertFalse(read(it, true, moving = true, movingAt = 0, saidAt = 5).doubt); assertEquals(0, trust.wrong) }
        read(20, false)
        assertEquals(1, trust.wrong); assertFalse(trust.off)
        // A real drive still ends it.
        read(100, true, saidAt = 99)
        assertEquals(2, read(130, true, moving = true, movingAt = 125, saidAt = 99).wrong)
    }

    @Test fun theStateFromBeforeADriveProvesNothing() {
        read(0, true, charging = true); read(60, true, soc = 80.0)
        // On the road the car still sends the old state of the cable.
        read(100, true, soc = 79.0, km = 103.0, moving = true, movingAt = 95, saidAt = 60)
        read(110, true, soc = 78.0, km = 110.0, moving = true, movingAt = 105, saidAt = 60)
        assertEquals(CableTrust(), read(120, false, soc = 78.0, km = 112.0))
    }

    @Test fun theMileageOfTheWayThereIsNoDrive() {
        read(0, true, km = 100.0); read(10, true, km = 112.0, kmAt = -3)
        assertEquals(0, trust.wrong)
        assertEquals(t, trust.session!!.since)
        assertEquals(1, read(20, true, km = 120.0, kmAt = 15).wrong)
    }

    @Test fun shownOnlyWhenBelievedButTheLimitSeesWhatTheCarSays() {
        val s = VehicleStatus(fetchedAt = t, plugged = true, cableDoubt = true)
        assertEquals(CarState.PARKED, s.state(t)); assertFalse(s.connected); assertTrue(s.plugged)
        assertEquals(CarState.PLUGGED, s.copy(cableDoubt = false).state(t))
        assertTrue(s.copy(charging = true).connected)
    }
}
