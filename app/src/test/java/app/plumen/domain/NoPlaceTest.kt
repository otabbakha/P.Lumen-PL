package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoPlaceTest {
    private fun trips(n: Int, lat: Double? = null) = (1..n).map { Trip(id = it.toLong(), vehicleId = "v", startTs = it * 1000L, endTs = it * 1000L + 500, distanceKm = 5.0, endLat = lat, endLon = lat) }
    private val silent = VehicleStatus(fetchedAt = 1)

    @Test fun `only after several trips without a place`() {
        assertTrue(NoPlace.silent(silent, trips(3))); assertFalse(NoPlace.silent(silent, trips(2))); assertFalse(NoPlace.silent(null, trips(3)))
        assertFalse("has a place", NoPlace.silent(silent.copy(latitude = 50.0, longitude = 10.0), trips(3)))
        assertFalse("the newest ones had one", NoPlace.silent(silent, trips(3) + trips(1, 50.0).map { it.copy(startTs = 9000) }))
        assertFalse("a file has none", NoPlace.silent(silent, trips(3).map { it.copy(source = TripFile.SOURCE) }))
        assertTrue("the car says so", NoPlace.silent(silent.copy(locationOff = true), emptyList()))
    }
}
