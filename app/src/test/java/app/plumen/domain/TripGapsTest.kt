package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.db.TripCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripGapsTest {
    private fun trip(km: Double, kwh: Double? = null, fuel: Double? = null, lat: Double? = 49.0, cat: TripCategory = TripCategory.PRIVATE) = Trip(
        id = 7, vehicleId = "v", startTs = 1_000, endTs = 3_000, distanceKm = km, startOdo = 100.0, endOdo = 100.0 + km,
        kwh = kwh, fuelL = fuel, startLat = lat, startLon = lat?.let { 11.0 }, endLat = lat, endLon = lat?.let { 11.1 }, category = cat,
    )

    @Test fun laterConsumptionFillsTheGap() {
        val saved = trip(36.8, cat = TripCategory.BUSINESS)
        val filled = TripImporter.fillGaps(saved, trip(36.8, kwh = 7.1))!!
        assertEquals(7.1, filled.kwh!!, 1e-9)
        // What the user set stays.
        assertEquals(TripCategory.BUSINESS, filled.category)
        assertEquals(saved.id, filled.id)
        assertEquals(saved.startTs, filled.startTs)
    }

    @Test fun existingValuesStay() {
        assertNull(TripImporter.fillGaps(trip(36.8, kwh = 6.0), trip(36.8, kwh = 7.1)))
        assertNull(TripImporter.fillGaps(trip(36.8, kwh = 6.0, fuel = 2.0), trip(36.8, kwh = 7.1, fuel = 3.0)))
    }

    @Test fun plugInHybridGetsTheMissingPart() {
        val filled = TripImporter.fillGaps(trip(36.8, kwh = 6.0), trip(36.8, kwh = 7.1, fuel = 1.5))!!
        assertEquals(6.0, filled.kwh!!, 1e-9)
        assertEquals(1.5, filled.fuelL!!, 1e-9)
    }

    @Test fun manualImportCoversAllDays() {
        val now = 2_000_000_000L
        val lastImport = now - 300
        // Normal run: one day of overlap with the last import, or back to a recent gap.
        assertEquals(lastImport - 86400, TripImporter.importSince(now, 40, lastImport, fillAll = false, oldestGapStart = null))
        assertEquals(now - 30 * 3600 - 600, TripImporter.importSince(now, 40, lastImport, false, now - 30 * 3600))
        // Manual history import: a trip from 10 days ago is inside the window despite the recent import.
        val since = TripImporter.importSince(now, 400, lastImport, fillAll = true, oldestGapStart = null)
        assertEquals(now - 400 * 86400L, since)
        assertTrue(now - 10 * 86400L > since)
    }

    @Test fun zeroIsNotAValue() {
        assertNull(TripImporter.fillGaps(trip(36.8), trip(36.8, kwh = 0.0)))
        assertNull(TripImporter.fillGaps(trip(36.8), trip(36.8)))
    }

    @Test fun onlyTheSameTripAndRealTrips() {
        // A part of a longer trip does not give its energy to the whole trip.
        assertNull(TripImporter.fillGaps(trip(36.8), trip(12.0, kwh = 2.0)))
        // Very short hops are not filled.
        assertNull(TripImporter.fillGaps(trip(0.6), trip(0.6, kwh = 0.2)))
        assertFalse(TripImporter.hasGaps(trip(0.6)))
        assertTrue(TripImporter.hasGaps(trip(36.8)))
        assertFalse(TripImporter.hasGaps(trip(36.8, kwh = 7.0)))
    }

    @Test fun missingPositionsAreFilled() {
        val filled = TripImporter.fillGaps(trip(36.8, kwh = 7.0, lat = null), trip(36.8, kwh = 9.0))!!
        assertEquals(49.0, filled.startLat!!, 1e-9)
        assertEquals(7.0, filled.kwh!!, 1e-9)
    }

    @Test fun averagesOnlyOverTripsWithConsumption() {
        val g = TripGroup(listOf(trip(36.0, kwh = 7.2), trip(36.8)))
        assertEquals(20.0, g.kwhPer100!!, 1e-9)
        assertNull(TripGroup(listOf(trip(36.8))).kwhPer100)
        assertEquals(5.0, TripGroup(listOf(trip(40.0, fuel = 2.0), trip(10.0))).lPer100!!, 1e-9)
    }
}
