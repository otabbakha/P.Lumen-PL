package app.plumen

import app.plumen.core.AppJson
import app.plumen.core.isoDurationSeconds
import app.plumen.core.isoToEpoch
import app.plumen.data.KwhCorrection
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import app.plumen.domain.Powertrain
import app.plumen.domain.Stats
import app.plumen.domain.StatusParser
import app.plumen.domain.TripImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {

    @Test fun anEmptyListOfEnergiesHidesNothing() {
        val j = app.plumen.core.AppJson.parseToJsonElement("""{"energies":[],"energy":[{"type":"Electric","level":61,"extension":{"electric":{"charging":{"status":"Finished"}}}}]}""")
        val s = app.plumen.domain.StatusParser.parse(j, 1000, app.plumen.data.KwhCorrection.AUTOMATIC, null)
        assertEquals(61.0, s.soc!!, 0.0); assertEquals(true, s.chargeFinished)
        assertEquals("energies: [] · energy: [{type=Electric, level, extension{electric{charging{status}}}}]", app.plumen.domain.StatusParser.energyFields(j))
        assertEquals("energies: missing · energy: missing", app.plumen.domain.StatusParser.energyFields(null))
    }

    @Test
    fun isoDuration() {
        assertEquals(5400L, isoDurationSeconds("PT1H30M"))
        assertEquals(600L, isoDurationSeconds("PT10M"))
        assertEquals(90061L, isoDurationSeconds("P1DT1H1M1S"))
        assertNull(isoDurationSeconds("PT"))
        assertNull(isoDurationSeconds(null))
    }

    @Test
    fun isoTimestamp() {
        assertEquals(1_700_000_000L, isoToEpoch("2023-11-14T22:13:20Z"))
        assertNull(isoToEpoch("not a date"))
    }

    private val ev = """
        {"updatedAt":"2026-12-20T10:00:00Z",
         "energies":[{"type":"Electric","level":64,"autonomy":180,"updatedAt":"2026-12-20T10:00:00Z",
           "extension":{"electric":{"charging":{"plugged":true,"status":"InProgress","remainingTime":"PT2H","chargingMode":"Slow","chargingRate":20},
             "battery":{"load":{"capacity":34000,"residual":20000},"health":{"capacity":94}}}}}],
         "odometer":{"mileage":12345.6},
         "kinetic":{"moving":true,"createdAt":"2026-12-20T09:00:00Z"},
         "ignition":{"type":"StartUp"},
         "lastPosition":{"geometry":{"coordinates":[8.5,49.1,110]}},
         "battery":{"voltage":87}}
    """.trimIndent()

    @Test
    fun parsesElectricStatus() {
        val now = isoToEpoch("2026-12-20T10:05:00Z")!!
        val s = StatusParser.parse(AppJson.parseToJsonElement(ev), now, KwhCorrection.OFF, null)
        assertEquals(Powertrain.ELECTRIC, s.powertrain)
        assertEquals(64.0, s.soc!!, 0.01)
        assertEquals(180.0, s.rangeTotalKm!!, 0.01)
        assertTrue(s.charging)
        assertTrue(s.plugged)
        assertEquals(7200L, s.remainingChargeSec)
        assertEquals(49.1, s.latitude!!, 1e-9)
        assertEquals(8.5, s.longitude!!, 1e-9)
        assertEquals(87.0, s.battery12v!!, 0.01)
        // kinetic reading is older than 15 minutes, so the car is not "moving"
        assertFalse(s.moving)
        assertEquals(34.0, s.energyCapacityKwh!!, 0.01)
    }

    @Test
    fun appliesKwhCorrection() {
        val s = StatusParser.parse(AppJson.parseToJsonElement(ev), 0, KwhCorrection.ON, null)
        assertTrue(s.kwhCorrected)
        assertEquals(34.0 * StatusParser.KWH_FACTOR, s.energyCapacityKwh!!, 0.01)
        assertTrue(StatusParser.correctionOn(KwhCorrection.ON, 34.0, null))
        assertFalse(StatusParser.correctionOn(KwhCorrection.OFF, 34.0, null))
    }

    @Test
    fun detectsPluginHybridAndCombustion() {
        val phev = """{"energies":[{"type":"Electric","level":50,"autonomy":30},{"type":"Fuel","level":40,"autonomy":300}]}"""
        val ice = """{"energies":[{"type":"Fuel","level":40,"autonomy":420}]}"""
        val p = StatusParser.parse(AppJson.parseToJsonElement(phev), 0, KwhCorrection.OFF, null)
        assertEquals(Powertrain.PLUGIN_HYBRID, p.powertrain)
        assertEquals(330.0, p.rangeTotalKm!!, 0.01)
        val c = StatusParser.parse(AppJson.parseToJsonElement(ice), 0, KwhCorrection.OFF, null)
        assertEquals(Powertrain.COMBUSTION, c.powertrain)
        assertEquals(420.0, c.rangeTotalKm!!, 0.01)
    }

    @Test
    fun aMissingProgramListKeepsWhatIsKnown() {
        fun read(ac: String, prev: app.plumen.domain.VehicleStatus?) =
            StatusParser.parse(AppJson.parseToJsonElement("""{"preconditioning":{"airConditioning":$ac}}"""), 0, KwhCorrection.OFF, null, prev)
        val known = read("""{"programs":[{"slot":1,"enabled":true,"start":"PT6H30M","occurence":{"day":["Mon"]}}]}""", null)
        assertEquals(1, StatusParser.activePrograms(known.programsJson))
        assertEquals(known.programsJson, read("""{"status":"Disabled"}""", known).programsJson)
        assertNull(read("""{"status":"Disabled"}""", null).programsJson)
        // An empty list is an answer: there are none.
        assertEquals(0, StatusParser.activePrograms(read("""{"programs":[]}""", known).programsJson))
        assertTrue(app.plumen.domain.Programs.parse(null).all { it.empty })
    }

    @Test
    fun countsActivePrograms() {
        val json = """{"program1":{"day":[1,1,1,1,1,0,0],"hour":7,"minute":15,"on":1},"program2":{"day":[0,0,0,0,0,0,0],"hour":34,"minute":7,"on":0}}"""
        assertEquals(1, StatusParser.activePrograms(json))
        assertEquals(0, StatusParser.activePrograms(null))
        assertTrue(StatusParser.hasPrograms(AppJson.parseToJsonElement("""{"preconditioning":{"airConditioning":{"programs":[]}}}""")))
        assertFalse(StatusParser.hasPrograms(AppJson.parseToJsonElement("""{"preconditioning":{"airConditioning":{"status":"Disabled"}}}""")))
    }

    private fun trip(start: Long, end: Long, km: Double, cat: TripCategory = TripCategory.PRIVATE) =
        Trip(vehicleId = "v", startTs = start, endTs = end, distanceKm = km, category = cat)

    @Test
    fun mergesTripsWithShortPauses() {
        val trips = listOf(
            trip(0, 600, 5.0),
            trip(900, 1500, 4.0),            // 5 min pause → merged
            trip(1500 + 3600, 6000, 10.0),   // 1 h pause → new trip
            trip(6100, 6400, 2.0, TripCategory.BUSINESS), // other category → new trip
        )
        val groups = Stats.merge(trips, 15)
        assertEquals(3, groups.size)
        val oldest = groups.last()
        assertEquals(2, oldest.count)
        assertEquals(9.0, oldest.distanceKm, 1e-9)
        assertEquals(4, Stats.merge(trips, 0).size)
    }

    @Test
    fun averageSpeed() {
        assertEquals(60.0, TripImporter.speed(30.0, 1800)!!, 1e-9)
        assertNull(TripImporter.speed(1.0, 30))       // too short
        assertNull(TripImporter.speed(100.0, 600))    // implausible
    }
}
