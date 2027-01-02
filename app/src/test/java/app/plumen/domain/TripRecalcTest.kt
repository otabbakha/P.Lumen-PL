package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripRecalcTest {
    private val day = 86400L
    private val since = 1_797_900_000L
    private val energy = TripEnergy(36.0, since)
    private fun trip(id: Int, kwh: Double?, from: Double? = 60.0, to: Double? = 50.0, estimated: Boolean = true, source: String = "cloud", entry: Long? = null, km: Double = 20.0) =
        Trip(id = id.toLong(), vehicleId = "v", startTs = since - id * 3600L, endTs = since - id * 3600L + 1800, distanceKm = km, kwh = kwh, kwhEstimated = estimated, startSoc = from, endSoc = to, source = source, socEntry = entry)
    private fun plan(vararg t: Trip) = TripRecalc.plan(t.toList(), energy, 45.0, emptyList())
    private fun after(t: Trip) = plan(t)?.months?.single()?.changes?.single()

    @Test fun ownLevelsCountAndChainsAreScaled() {
        assertEquals(3.6, after(trip(1, 4.5))!!.after.kwh!!, 1e-9)
        // Another log with its own size: the levels count, not its value.
        assertEquals(3.6, after(trip(1, 4.6, estimated = false, source = "live"))!!.after.kwh!!, 1e-9)
        val chain = after(trip(1, 2.0, to = null))!!
        assertEquals(1.6, chain.after.kwh!!, 1e-9); assertTrue(chain.scaled); assertTrue(plan(trip(1, 2.0, to = null))!!.months.single().scaled)
        // Only the energy is touched.
        assertEquals(chain.before, chain.after.copy(kwh = 2.0, packKwh = null))
    }

    @Test fun whatStaysIsCounted() {
        val p = plan(trip(1, 4.5), trip(2, 4.0, estimated = false), trip(3, 3.0, from = null, source = "live"), trip(4, null, estimated = false))!!
        assertEquals(1, p.months.sumOf { it.changes.size }); assertEquals(1, p.measured); assertEquals(1, p.noLevel)
        assertNull(plan(trip(2, 4.0, estimated = false)))
        // After the change of size, without a measured size, or without the nominal one there is nothing to do.
        assertNull(plan(trip(-1, 4.5))); assertNull(TripRecalc.plan(listOf(trip(1, 4.5)), TripEnergy(45.0, 0), 45.0, emptyList())); assertNull(TripRecalc.plan(listOf(trip(1, 4.5)), energy, null, emptyList()))
    }

    @Test fun aCorrectedTripKeepsItsValue() {
        for (t in listOf(trip(1, 4.5), trip(1, 4.5, to = null), trip(1, 4.5, from = null, to = null)).map { it.copy(reportedOff = true) }) {
            assertEquals(listOf(t), energy.comparable(listOf(t))); assertNull(plan(t))
        }
    }

    @Test fun typedInLevelsAreSharedOutAgain() {
        // 60 to 50 % for two trips: 3.6 kWh, of which one kWh was measured for the first.
        val e = since - 2 * 3600L
        val p = plan(trip(2, 1.0, to = null, estimated = false, entry = e), trip(1, 3.5, from = null, entry = e))!!
        assertEquals(2.6, p.months.single().changes.single().after.kwh!!, 1e-9)
    }

    /** An entry of an older version that reaches over a charge; no levels are known at the stop. */
    @Test fun anEntryOverAChargeIsNotOffered() {
        val e = since - 5 * 3600L
        val two = listOf(trip(5, 1.0, to = null, estimated = false, entry = e), trip(1, 3.5, from = null, entry = e))
        val charge = Charge(vehicleId = "v", startTs = since - 4 * 3600L, endTs = since - 3 * 3600L)
        assertEquals(1, TripRecalc.plan(two, energy, 45.0, emptyList())!!.months.single().changes.size)
        assertNull(TripRecalc.plan(two, energy, 45.0, listOf(charge)))
    }

    @Test fun doneTripsAreNotOldAnyMore() {
        val done = after(trip(1, 4.5))!!.after
        assertNull(plan(done))
        assertEquals(done, energy.comparable(listOf(done)).single())
        assertTrue(energy.mixed(listOf(done, trip(2, 4.5))))
    }
}
