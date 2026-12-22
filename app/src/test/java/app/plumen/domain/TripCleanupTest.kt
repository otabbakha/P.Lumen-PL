package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.db.TripCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripCleanupTest {
    private fun cloud(id: Long, start: Long, end: Long, km: Double, kwh: Double? = null, cat: TripCategory = TripCategory.PRIVATE) =
        Trip(id = id, vehicleId = "v", startTs = start, endTs = end, distanceKm = km, kwh = kwh, category = cat)
    private fun live(id: Long, start: Long, end: Long, km: Double, kwh: Double? = null, cat: TripCategory = TripCategory.PRIVATE) =
        cloud(id, start, end, km, kwh, cat).copy(source = "live", startSoc = 77.0, endSoc = 59.0, temp = 4.0)

    /** The trips after the clean-up; doubles must drop by exactly the removed ones. */
    private fun after(trips: List<Trip>): List<Trip> {
        val p = TripCleanup.plan(trips)
        val upd = p.update.associateBy { it.id }
        val out = trips.filter { t -> p.delete.none { it.id == t.id } }.map { upd[it.id] ?: it }
        val again = TripCleanup.plan(out)
        assertEquals(p.doubles - p.delete.size, again.doubles)
        assertTrue(again.delete.isEmpty())
        assertTrue(again.update.isEmpty())
        return out
    }

    @Test fun oneToOne() {
        val trips = listOf(cloud(1, 10_000, 12_520, 36.8), live(2, 10_020, 12_510, 36.7, 8.3, TripCategory.TAX))
        val p = TripCleanup.plan(trips)
        assertEquals(1, p.energy); assertEquals(1, p.category); assertEquals(0, p.leftAlone)
        val t = after(trips).single()
        assertEquals(1, t.id)
        assertEquals(36.8, t.distanceKm, 1e-9)
        assertEquals(8.3, t.kwh!!, 1e-9)
        assertTrue(t.kwhEstimated)
        assertEquals(TripCategory.TAX, t.category)
        assertEquals(77.0, t.startSoc!!, 1e-9)
        assertEquals(4.0, t.temp!!, 1e-9)
        // A value from Stellantis still replaces it later.
        assertEquals(7.0, TripImporter.fillGaps(t, cloud(0, 10_000, 12_520, 36.8, 7.0))!!.kwh!!, 1e-9)
    }

    @Test fun measuredBeatsCalculated() {
        val trips = listOf(cloud(1, 10_000, 12_520, 36.8, 7.0), live(2, 10_020, 12_510, 36.7, 8.7))
        val t = after(trips).single()
        assertEquals(7.0, t.kwh!!, 1e-9)
        assertFalse(t.kwhEstimated)
        assertEquals("cloud", t.source)
        assertEquals(0, TripCleanup.plan(trips).energy)
    }

    @Test fun oneDashboardTripCoversSeveral() {
        val trips = listOf(cloud(1, 10_000, 11_000, 10.0, 2.3), cloud(2, 11_200, 11_800, 10.0), cloud(3, 11_900, 12_500, 16.7), live(4, 10_020, 12_510, 36.7, 8.3, TripCategory.BUSINESS))
        val out = after(trips)
        assertEquals(listOf(1L, 2L, 3L), out.map { it.id })
        assertEquals(8.3, out.sumOf { it.kwh!! }, 0.011)
        assertEquals(2.3, out[0].kwh!!, 1e-9)
        assertFalse(out[0].kwhEstimated)
        assertTrue(out[1].kwhEstimated && out[2].kwhEstimated)
        assertTrue(out.all { it.category == TripCategory.BUSINESS })
        assertNull(out[1].startSoc)
        assertEquals(59.0, out[2].endSoc!!, 1e-9)
    }

    @Test fun oneTripCoversSeveralOfTheDashboard() {
        val trips = listOf(cloud(1, 10_000, 12_500, 36.8), live(2, 10_020, 11_000, 16.0, 4.0), live(3, 11_300, 12_480, 20.6, 4.3))
        val t = after(trips).single()
        assertEquals(1, t.id)
        assertEquals(8.3, t.kwh!!, 1e-9)
        assertTrue(t.kwhEstimated)
    }

    @Test fun groupStaysWhenAnEnergyValueWouldBeLost() {
        fun stays(trips: List<Trip>) {
            assertEquals(trips.count { it.source == "live" }, TripCleanup.plan(trips).leftAlone)
            assertEquals(trips, after(trips))
        }
        // Only one of the two has a value.
        stays(listOf(cloud(1, 10_000, 12_500, 36.8), live(2, 10_020, 11_000, 16.0, 4.0), live(3, 11_300, 12_480, 20.6)))
        // Nothing is left for the second trip after the measured value of the first.
        stays(listOf(cloud(1, 10_000, 11_000, 18.0, 9.0), cloud(2, 11_200, 12_500, 18.8), live(3, 10_020, 12_510, 36.7, 8.3)))
        // Fuel is not shared out.
        stays(listOf(cloud(1, 10_000, 11_000, 18.0), cloud(2, 11_200, 12_500, 18.8), live(3, 10_020, 12_510, 36.7).copy(fuelL = 2.0)))
    }

    @Test fun fuelIsTakenOver() {
        assertEquals(2.0, after(listOf(cloud(1, 10_000, 12_500, 36.8), live(2, 10_020, 12_510, 36.7).copy(fuelL = 2.0))).single().fuelL!!, 1e-9)
    }

    @Test fun withoutMileageTheTimeDecidesWhatIsAPart() {
        val whole = cloud(2, 10_000, 12_500, 36.8)
        assertEquals(listOf(2L), after(listOf(cloud(1, 11_000, 12_000, 12.0), whole)).map { it.id })
        // Sticks out by more than 5 minutes: not a part, both stay.
        val out = listOf(cloud(1, 11_500, 12_900, 12.0), whole)
        assertEquals(1, TripCleanup.plan(out).leftAlone)
        assertEquals(out, after(out))
        // A known mileage outside of the whole trip: both stay as well.
        val odo = listOf(cloud(1, 11_000, 12_000, 12.0).copy(startOdo = 500.0, endOdo = 512.0), whole.copy(startOdo = 100.0, endOdo = 136.8))
        assertEquals(odo, after(odo))
    }

    @Test fun otherKilometresStay() {
        val trips = listOf(cloud(1, 10_000, 11_000, 10.0), live(2, 10_020, 12_510, 36.7, 8.3))
        val p = TripCleanup.plan(trips)
        assertEquals(1, p.leftAlone)
        assertEquals(trips, after(trips))
    }

    @Test fun categoryConflictStays() {
        val trips = listOf(cloud(1, 10_000, 12_520, 36.8, cat = TripCategory.BUSINESS), live(2, 10_020, 12_510, 36.7, 8.3, TripCategory.TAX))
        assertEquals(1, TripCleanup.plan(trips).leftAlone)
        assertEquals(trips, after(trips))
        // Private is no conflict: what the user chose stays.
        assertEquals(TripCategory.BUSINESS, after(listOf(trips[0], trips[1].copy(category = TripCategory.PRIVATE))).single().category)
    }

    @Test fun wholeTripStaysNotTheHalf() {
        val trips = listOf(cloud(1, 10_000, 11_000, 12.0, 2.0, TripCategory.TAX), cloud(2, 10_000, 12_500, 36.8))
        val t = after(trips).single()
        assertEquals(2, t.id)
        assertNull(t.kwh)
        assertEquals(TripCategory.TAX, t.category)
    }

    @Test fun halvesAndWholeWithDashboardTrip() {
        val trips = listOf(cloud(1, 10_000, 11_000, 12.0), cloud(2, 10_000, 12_500, 36.8), live(3, 10_020, 12_510, 36.7, 8.3))
        val t = after(trips).single()
        assertEquals(2, t.id)
        assertEquals(8.3, t.kwh!!, 1e-9)
    }

    @Test fun sameTripTwiceKeepsTheMeasuredValue() {
        val t = after(listOf(cloud(1, 10_000, 12_500, 36.8), cloud(2, 10_005, 12_500, 36.8, 7.0))).single()
        assertEquals(7.0, t.kwh!!, 1e-9)
        assertFalse(t.kwhEstimated)
    }

    @Test fun tripOnlyInTheDashboardStays() {
        val trips = listOf(cloud(1, 10_000, 12_500, 36.8), live(2, 20_000, 21_000, 9.0, 2.0), live(3, 30_000, 31_000, 9.0), live(4, 30_100, 31_000, 9.0))
        val p = TripCleanup.plan(trips)
        assertTrue(p.delete.isEmpty() && p.update.isEmpty())
        assertEquals(1, p.leftAlone)
    }

    @Test fun otherVehiclesAreNotMixed() {
        assertEquals(0, TripCleanup.plan(listOf(cloud(1, 10_000, 12_500, 36.8), live(2, 10_000, 12_500, 36.8).copy(vehicleId = "w"))).doubles)
    }
}
