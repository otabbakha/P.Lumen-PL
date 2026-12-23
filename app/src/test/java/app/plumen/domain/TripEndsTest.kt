package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.domain.TripEnds.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripEndsTest {
    // Invented points along one meridian, 0.01° are about 1.1 km.
    private val home = 10.00; private val school = 10.01; private val work = 10.30
    private fun trip(n: Long, from: Double, to: Double?, odo: Double, km: Double) = Trip(
        id = n, vehicleId = "v", startTs = n * 10_000, endTs = n * 10_000 + 1000, distanceKm = km, startOdo = odo, endOdo = odo + km,
        startLat = from, startLon = 20.0, startAlt = from, endLat = to, endLon = to?.let { 20.0 }, endAlt = to,
    )
    private fun parked(lat: Double, odo: Double, at: Long?) = TripEnds.Parked(lat, 20.0, 5.0, at, odo)
    private val one = trip(1, home, home, 100.0, 1.2)
    private val two = trip(2, school, school, 101.2, 35.0)

    @Test fun theNextStartIsTheEndAndTheParkedCarTheLastOne() {
        val out = TripEnds.resolve(listOf(two, one), parked(work, 136.2, two.endTs + 60))
        assertEquals(listOf(2L, 1L), out.map { it.id })
        assertEquals(work, out[0].endLat!!, 0.0)
        assertEquals(school, out[1].endLat!!, 0.0)
        assertEquals(school, out[1].endAlt!!, 0.0)
    }

    @Test fun withoutAProofTheEndIsUnknown() {
        fun last(p: TripEnds.Parked?) = TripEnds.resolve(listOf(one, two), p).last().endLat
        assertNull(last(null))
        assertNull(last(parked(work, 136.2, two.endTs - 900))) // older than the end
        assertNull(last(parked(school, 136.2, two.endTs + 60))) // still where it started
        assertNull(last(parked(work, 150.0, two.endTs + 60))) // has gone on
        assertEquals(work, last(parked(work, 136.2, null))!!, 0.0)
        // kilometres are missing between the two
        assertNull(TripEnds.resolve(listOf(one, trip(2, school, null, 120.0, 5.0)), null).first().endLat)
    }

    @Test fun aRoundTripStaysOne() {
        val round = trip(1, home, home, 100.0, 12.0)
        val r = TripEnds.sources(listOf(round, trip(2, home, work, 112.0, 35.0)), null)
        assertEquals(Source.NEXT_START, r.getValue(round).first)
        assertEquals(home, r.getValue(round).second.endLat!!, 0.0)
    }

    @Test fun reportedEndsAreKept() {
        val real = trip(1, home, work, 100.0, 35.0)
        val short = trip(2, work, work, 135.0, 0.2)
        assertEquals(listOf(real, short), TripEnds.resolve(listOf(real, short), parked(home, 135.2, null)))
    }
}
