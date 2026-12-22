package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.evcc.EvccSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeMatchTest {
    private val h = 3600L
    private val day = 24 * h
    private val now = 100 * day
    private val since = 90 * day
    private fun old(id: Long, start: Long, kwh: Double, price: Double = 0.30) =
        Charge(id = id, vehicleId = "v", startTs = start, endTs = start + 5 * h, socStart = 40.0, socEnd = 90.0, kwh = kwh, pricePerKwh = price)
    private fun session(start: Long, kwh: Double, eur: Double?, vehicle: String = "") = EvccSession(start, start + 5 * h, kwh, eur, eur?.let { it / kwh }, vehicle)
    private fun plan(charges: List<Charge>, sessions: List<EvccSession>, home: (Charge) -> Boolean? = { true }) =
        ChargeMatch.plan(charges, sessions, 10 * day, since, now, home, { ChargeCalc.fromSession(it, "v", null) { null } }, { null })

    @Test fun energyAndPriceOfTheMeter() {
        val c = old(1, 80 * day + h, 22.9)
        val r = plan(listOf(c), listOf(session(80 * day, 21.4, 5.33))).rows.single()
        assertEquals(c, r.before)
        assertEquals(21.4, r.after.kwh!!, 1e-9); assertEquals(5.33, r.after.cost!!, 1e-9)
        assertEquals(40.0, r.after.socStart!!, 0.0); assertEquals(90.0, r.after.socEnd!!, 0.0)
        assertEquals(1L, r.after.id); assertNull(r.evccPrice)
    }

    @Test fun anOwnPriceStaysUnlessChosenOtherwise() {
        val c = old(1, 80 * day, 16.1).copy(priceManual = true)
        val r = plan(listOf(c), listOf(session(80 * day, 15.2, 3.71))).rows.single()
        assertEquals(0.30, r.after.pricePerKwh!!, 1e-9); assertTrue(r.after.priceManual); assertEquals(15.2, r.after.kwh!!, 1e-9)
        assertEquals(3.71, r.evccPrice!!.cost!!, 1e-9); assertEquals(false, r.evccPrice!!.priceManual)
        // evcc knows no cost: nothing to choose
        assertNull(plan(listOf(c), listOf(session(80 * day, 15.2, null))).rows.single().evccPrice)
    }

    @Test fun missingChargesAreProposedOnlyForTheTimeTheAppKnows() {
        val p = plan(emptyList(), listOf(session(80 * day, 2.5, 0.61), session(5 * day, 9.0, 2.0), session(95 * day, 9.0, 2.0), session(70 * day, 0.01, 0.0)))
        assertEquals(listOf(80 * day), p.rows.map { it.after.startTs }); assertNull(p.rows.single().before)
    }

    @Test fun withoutASessionNothingChanges() {
        val c = old(1, 80 * day, 18.0)
        val p = plan(listOf(c), emptyList())
        assertTrue(p.rows.isEmpty()); assertEquals(listOf(c), p.unmatched)
    }

    @Test fun onlyOldHomeCharges() {
        val away = old(1, 80 * day, 20.0); val fast = old(2, 70 * day, 20.0).copy(dc = true)
        val new = old(3, 60 * day, 20.0).copy(source = ChargeCalc.LEVEL); val later = old(4, 92 * day, 20.0)
        val p = plan(listOf(away, fast, new, later), listOf(80, 70, 60, 92).map { session(it * day, 10.0, 2.0) }) { it.id != 1L }
        assertTrue(p.rows.isEmpty()); assertTrue(p.unmatched.isEmpty())
    }

    @Test fun matchedOnceThereIsNothingLeft() {
        val s = listOf(session(80 * day, 21.4, 5.33), session(75 * day, 2.5, 0.61))
        val done = plan(listOf(old(1, 80 * day, 22.9)), s).rows.mapIndexed { i, r -> r.after.copy(id = i + 1L) }
        assertEquals(2, done.size)
        val again = plan(done, s)
        assertTrue(again.rows.isEmpty()); assertTrue(again.unmatched.isEmpty())
        // Already the same numbers (imported by an older version): not shown either.
        assertTrue(plan(listOf(old(1, 80 * day, 21.4, 5.33 / 21.4)), s.take(1)).rows.isEmpty())
    }

    @Test fun theOtherCarOnTheWallboxStaysOut() {
        val s = listOf(session(80 * day, 21.4, 5.33, "mine"), session(75 * day, 30.0, 7.0, "other"))
        val p = plan(listOf(old(1, 80 * day, 22.9)), s)
        assertEquals(1, p.rows.size); assertEquals(1L, p.rows.single().after.id)
    }

    @Test fun whatHardlyFitsIsNotTickedBeforehand() {
        fun doubt(kwh: Double, vararg s: EvccSession) = plan(listOf(old(1, 80 * day, kwh)), s.toList()).rows.single().doubt
        // 22 December: plugged in earlier than the app noticed, 7 % less energy.
        assertNull(doubt(22.9, EvccSession(80 * day - 2 * h, 80 * day + 4 * h, 21.4, 5.33, null)))
        assertEquals(ChargeMatch.Doubt.PART, doubt(22.9, session(80 * day, 0.2, 0.06)))
        assertEquals(ChargeMatch.Doubt.MORE, doubt(10.0, session(80 * day, 14.0, 3.5)))
        // The energy fits, but less than half of the time does.
        assertEquals(ChargeMatch.Doubt.PART, doubt(10.0, EvccSession(80 * day, 80 * day + 2 * h, 9.0, 2.0, null)))
        // Two sessions together make the whole charge.
        assertNull(doubt(20.0, EvccSession(80 * day, 80 * day + 2 * h, 9.0, 2.0, null), EvccSession(80 * day + 2 * h, 80 * day + 5 * h, 9.5, 2.0, null)))
    }
}
