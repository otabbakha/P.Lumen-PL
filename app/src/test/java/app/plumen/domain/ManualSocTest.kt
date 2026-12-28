package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualSocTest {
    private fun trip(id: Long, start: Long, km: Double, kwh: Double? = null) =
        Trip(id = id, vehicleId = "v", startTs = start, endTs = start + 900, distanceKm = km, kwh = kwh)

    @Test fun oneTrip() {
        val t = ManualSoc.set(listOf(trip(1, 1_000, 12.4)), 61.0, 55.0, 44.0).single()
        assertEquals(2.64, t.kwh!!, 1e-9)
        assertTrue(t.kwhEstimated)
        assertEquals(61.0, t.startSoc!!, 1e-9)
        assertEquals(55.0, t.endSoc!!, 1e-9)
        assertEquals(1_000L, t.socEntry)
    }

    @Test fun mergedTripsShareByKilometres() {
        val out = ManualSoc.set(listOf(trip(1, 1_000, 10.0), trip(2, 2_000, 30.0), trip(3, 3_000, 5.0, 1.0)), 60.0, 50.0, 50.0)
        assertEquals(1.0, out[0].kwh!!, 1e-9)
        assertEquals(3.0, out[1].kwh!!, 1e-9)
        assertEquals(1.0, out[2].kwh!!, 1e-9)
        assertFalse(out[2].kwhEstimated)
        assertEquals(60.0, out[0].startSoc!!, 1e-9)
        assertNull(out[0].endSoc)
        assertEquals(50.0, out[2].endSoc!!, 1e-9)
    }

    @Test fun endNotBelowStartGivesNoEnergy() {
        assertNull(ManualSoc.kwh(50.0, 50.0, 46.0))
        assertNull(ManualSoc.kwh(50.0, 60.0, 46.0))
        assertNull(ManualSoc.kwh(60.0, 50.0, null))
    }

    @Test fun clearHandsBackToTheApp() {
        val t = trip(1, 1_000, 12.4)
        assertEquals(t, ManualSoc.clear(ManualSoc.set(listOf(t), 61.0, 55.0, 44.0)).single())
        val measured = trip(1, 1_000, 12.4, 2.5)
        assertEquals(measured, ManualSoc.clear(ManualSoc.set(listOf(measured), 61.0, 55.0, 44.0)).single())
    }

    @Test fun measuredValueReplacesItAndTheRestIsSharedAgain() {
        val out = ManualSoc.set(listOf(trip(1, 1_000, 10.0), trip(2, 2_000, 10.0)), 60.0, 50.0, 50.0)
        assertTrue(TripImporter.hasGaps(out[0]))
        val m = TripImporter.fillGaps(out[0], trip(0, 1_000, 10.0, 2.0))!!
        assertFalse(m.kwhEstimated)
        assertEquals(1_000L, m.socEntry)
        val changed = ManualSoc.reshare(listOf(m, out[1]), 50.0).single()
        assertEquals(2, changed.id)
        assertEquals(3.0, changed.kwh!!, 1e-9)
        // Nothing measured: nothing changes, also with another battery size.
        assertTrue(ManualSoc.reshare(out, 60.0).isEmpty())
    }

    @Test fun automaticEstimateLeavesItAlone() {
        val t = ManualSoc.set(listOf(trip(1, 10_000, 20.0)), 61.0, 51.0, 46.0).single()
        val log = listOf(SocPoint(9_900, 80.0), SocPoint(11_000, 70.0))
        assertNull(SocLog.apply(t, SocLog.estimateAll(log, listOf(t), 46.0)[1]))
        assertNull(SocLog.apply(t, SocLog.Estimate(null, null, null)))
        // Handed back, the app calculates it.
        val auto = ManualSoc.clear(listOf(t)).single()
        assertEquals(80.0, SocLog.apply(auto, SocLog.estimateAll(log, listOf(auto), 46.0)[1])!!.startSoc!!, 1e-9)
    }

    private fun charge(from: Long, to: Long) = Charge(vehicleId = "v", startTs = from, endTs = to, kind = "charge")
    /** Two charges on the way; only the second stretch has a trip without a measured value. */
    private val long = listOf(trip(1, 1_000, 50.0, 9.0), trip(2, 5_000, 60.0).copy(kwh = 11.0, kwhEstimated = true), trip(3, 6_000, 5.0, 1.0), trip(4, 9_000, 40.0, 8.0))
    private val stops = listOf(charge(2_000, 4_500), charge(7_000, 8_800))

    @Test fun aChargeOnTheWayDividesTheTrip() {
        assertEquals(listOf(listOf(1L), listOf(2L, 3L), listOf(4L)), ManualSoc.stretches(long, stops).map { s -> s.map { it.id } })
        assertEquals(listOf(2L, 3L), ManualSoc.editable(long, stops)!!.map { it.id })
        assertEquals("nothing charged: the whole trip", long, ManualSoc.editable(long, emptyList()))
        assertEquals("from the evening before", long, ManualSoc.editable(long, listOf(charge(100, 1_950))))
        assertNull("all measured", ManualSoc.editable(long.map { it.copy(kwhEstimated = false) }, stops))
        // Best the one without any value.
        val none = long.map { if (it.id == 4L) it.copy(kwh = null) else it }
        assertEquals(listOf(4L), ManualSoc.editable(none, stops)!!.map { it.id })
        // A charge nobody saw: the level is higher than where the car was parked.
        val rose = listOf(long[0].copy(endSoc = 30.0), long[1].copy(startSoc = 80.0), long[2].copy(startSoc = 50.0), long[3])
        assertEquals(listOf(1, 3), ManualSoc.stretches(rose, emptyList()).map { it.size })
    }

    @Test fun nothingLeftNeverRemovesAValue() {
        val part = long.subList(1, 3)
        assertTrue(ManualSoc.fits(part, 12.0)); assertFalse(ManualSoc.fits(part, 1.0))
        val out = ManualSoc.set(long, 90.0, 60.0, 50.0)
        assertEquals("15 kWh are less than what was measured", long.map { it.kwh }, out.map { it.kwh })
        assertTrue("an entry over a charge stays as it is", ManualSoc.reshare(out, 90.0, stops).isEmpty())
        assertEquals(listOf(1L, 2L, 3L, 4L), ManualSoc.entryOf(ManualSoc.editable(out, stops)!!, out).map { it.id })
    }
}
