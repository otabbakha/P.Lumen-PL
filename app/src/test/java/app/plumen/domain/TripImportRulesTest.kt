package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.data.KwhCorrection
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripImportRulesTest {
    private fun trip(start: Long, end: Long, km: Double, odo: Double? = null, kwh: Double? = null, id: Long = 0) =
        Trip(id = id, vehicleId = "v", startTs = start, endTs = end, distanceKm = km, startOdo = odo, endOdo = odo?.let { it + km }, kwh = kwh)

    @Test fun halfTripIsExtended() {
        val half = trip(1_000, 2_000, 12.0, 100.0, 2.0, id = 4).copy(category = TripCategory.BUSINESS, endSoc = 70.0, startSoc = 80.0)
        val whole = trip(1_000, 3_500, 36.8, 100.0)
        assertTrue(TripImporter.isPartOf(half, whole))
        val t = TripImporter.extend(half, whole)
        assertEquals(4, t.id)
        assertEquals(3_500, t.endTs)
        assertEquals(136.8, t.endOdo!!, 1e-9)
        assertEquals(TripCategory.BUSINESS, t.category)
        assertEquals(80.0, t.startSoc!!, 1e-9)
        // The energy and level of the half are not those of the whole trip.
        assertNull(t.kwh)
        assertNull(t.endSoc)
        assertFalse(TripImporter.isPartOf(t, whole))
    }

    @Test fun otherTripsAreNotExtended() {
        val a = trip(1_000, 2_000, 0.2, 100.0)
        // The next trip starts at (almost) the same mileage, but later.
        assertFalse(TripImporter.isPartOf(a, trip(4_000, 6_000, 20.0, 100.2)))
        // Another start mileage; the same trip again; a shorter one.
        assertFalse(TripImporter.isPartOf(trip(1_000, 2_000, 12.0, 100.0), trip(1_000, 3_000, 20.0, 95.0)))
        assertFalse(TripImporter.isPartOf(trip(1_000, 2_000, 12.0, 100.0), trip(1_000, 2_010, 12.1, 100.0)))
        // Without a mileage the start time decides.
        assertTrue(TripImporter.isPartOf(trip(1_000, 2_000, 12.0), trip(1_060, 3_000, 20.0)))
        assertFalse(TripImporter.isPartOf(trip(1_000, 2_000, 12.0), trip(1_600, 3_000, 20.0)))
    }

    @Test fun doublesAreCountedOnce() {
        assertEquals(0, TripImporter.possibleDoubles(listOf(trip(1_000, 2_000, 5.0), trip(2_100, 3_000, 5.0))))
        assertEquals(1, TripImporter.possibleDoubles(listOf(trip(1_000, 2_000, 5.0), trip(1_000, 3_000, 9.0))))
        assertEquals(1, TripImporter.possibleDoubles(listOf(trip(1_000, 2_000, 5.0), trip(1_000, 2_000, 5.0))))
        assertEquals(2, TripImporter.possibleDoubles(listOf(trip(1_000, 5_000, 20.0), trip(1_100, 2_000, 5.0), trip(3_000, 4_000, 5.0), trip(6_000, 7_000, 5.0))))
    }

    @Test fun missingFactorIsFound() {
        val f = StatusParser.KWH_FACTOR
        val fresh = trip(1_000, 3_500, 36.8, kwh = 7.0 * f)
        assertTrue(TripImporter.lacksFactor(trip(1_000, 3_500, 36.8, kwh = 7.0), fresh, f))
        assertFalse(TripImporter.lacksFactor(trip(1_000, 3_500, 36.8, kwh = 7.0 * f), fresh, f))
        assertFalse(TripImporter.lacksFactor(trip(1_000, 3_500, 36.8, kwh = 7.0), trip(1_000, 3_500, 36.8, kwh = 7.0), 1.0))
    }

    @Test fun factorUsesTheRememberedResult() {
        assertEquals(StatusParser.KWH_FACTOR, StatusParser.tripFactor(KwhCorrection.AUTOMATIC, true), 1e-9)
        assertEquals(1.0, StatusParser.tripFactor(KwhCorrection.AUTOMATIC, false), 1e-9)
        assertEquals(1.0, StatusParser.tripFactor(KwhCorrection.AUTOMATIC, null), 1e-9)
        assertEquals(StatusParser.KWH_FACTOR, StatusParser.tripFactor(KwhCorrection.ON, null), 1e-9)
        assertEquals(1.0, StatusParser.tripFactor(KwhCorrection.OFF, true), 1e-9)
    }

    private fun raw(start: String, km: Double, more: String = "") =
        AppJson.parseToJsonElement("""{"id":"x$start","startedAt":"$start","distance":$km,"startPosition":{"geometry":{"coordinates":[11.1,49.2]}},"_links":{"self":"a"}$more}""")
    private fun count(s: String) = Regex("\"at\":").findAll(s).count()

    @Test fun rawAnswersAreKeptSevenDaysWithoutRepeats() {
        val now = 10_000_000L
        val a = raw("2026-12-21T16:56:00Z", 36.8)
        val b = raw("2026-12-21T16:56:00Z", 36.8, ""","energyConsumptions":[{"type":"Electric","consumption":6200}]""")
        var s = TripRawLog.add(null, listOf(a), now)
        s = TripRawLog.add(s, listOf(a), now + 900)
        assertEquals(1, count(s))
        s = TripRawLog.add(s, listOf(b), now + 1_800)
        assertEquals(2, count(s))
        // Seven days after the first answer only the second one is left, then none.
        s = TripRawLog.add(s, emptyList(), now + TripRawLog.KEEP_SEC + 1)
        assertEquals(1, count(s))
        assertEquals("[]", TripRawLog.add(s, emptyList(), now + TripRawLog.KEEP_SEC + 1_801))
    }

    @Test fun rawLogTellsTripsApartByAnyStartField() {
        fun t(json: String) = AppJson.parseToJsonElement(json)
        val list = listOf(
            t("""{"timestamps":{"startedAt":"2026-12-21T08:00:00Z"},"distance":1}"""),
            t("""{"timestamps":{"startedAt":"2026-12-21T09:00:00Z"},"distance":2}"""),
            t("""{"stoppedAt":"2026-12-21T11:00:00Z","duration":600,"distance":3}"""),
        )
        val s = TripRawLog.add(null, list, 1_000)
        assertEquals(3, count(s))
        assertEquals(s, TripRawLog.add(s, list, 1_900))
    }

    @Test fun rawLogIsLimitedAndDropsTheOldestTrips() {
        val list = (10..99).map { raw("20${it}-10-10T08:00:00Z", 5.0, ""","note":"${"x".repeat(5_000)}"""") }
        val s = TripRawLog.add(null, list, 1_000)
        assertTrue(s.length <= TripRawLog.MAX_CHARS + 2)
        assertTrue("2099-10-10T" in s)
        assertFalse("2010-10-10T" in s)
    }

    @Test fun reportHasNoPlacesOrTimes() {
        val s = TripRawLog.add(null, listOf(raw("2026-12-21T16:56:00Z", 36.8)), 1_000)
        val line = TripRawLog.summary(s).single()
        assertTrue("36.8 km" in line && "energy: missing" in line)
        assertFalse("49.2" in line || "11.1" in line || "16:56" in line || "x2026" in line)
    }
}
