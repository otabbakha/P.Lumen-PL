package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.core.isoToEpoch
import app.plumen.data.KwhCorrection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarStateTest {
    private val now = isoToEpoch("2026-12-22T15:52:43Z")!!

    /** The shape an e-2008 sent while driving: ignition on, no "kinetic" at all. The place is made up. */
    private fun status(km: Double, lat: Double = 50.0, ignition: String = "StartUp", kinetic: String = "", plugged: Boolean = false, at: String = "2026-12-22T15:52:41Z") =
        AppJson.parseToJsonElement("""{"updatedAt":"$at",$kinetic"ignition":{"createdAt":"$at","type":"$ignition"},"odometer":{"mileage":$km},
            "lastPosition":{"type":"Feature","geometry":{"type":"Point","coordinates":[10.0,$lat,300]}},
            "energies":[{"updatedAt":"$at","type":"Electric","level":60,"extension":{"electric":{"charging":{"plugged":$plugged,"status":"Disconnected"}}}}]}""")
    private fun read(j: kotlinx.serialization.json.JsonElement, prev: VehicleStatus? = null, at: Long = now) = StatusParser.parse(j, at, KwhCorrection.OFF, null, prev)
    private fun before(km: Double, lat: Double = 50.0, ago: Long = 300) =
        VehicleStatus(fetchedAt = now - ago, updatedAt = now - ago, reportedAt = now - ago, odometerKm = km, latitude = lat, longitude = 10.0)

    @Test fun ignitionAloneIsNotDriving() {
        val s = read(status(1000.0))
        assertFalse(s.moving); assertTrue(s.inUse)
        assertEquals(CarState.IGNITION_ON, s.state(now))
        // Still where it was.
        assertEquals(CarState.IGNITION_ON, read(status(1000.1, 50.001), before(1000.0)).state(now))
    }

    @Test fun gettingOnIsDriving() {
        assertEquals(CarState.DRIVING, read(status(1004.0), before(1000.0)).state(now))
        assertEquals(CarState.DRIVING, read(status(1000.0, 50.01), before(1000.0)).state(now))
        // Too long ago: that was another trip.
        assertEquals(CarState.IGNITION_ON, read(status(1040.0), before(1000.0, ago = 3600)).state(now))
        // The same report read again keeps its state.
        val s = read(status(1004.0), before(1000.0))
        assertEquals(CarState.DRIVING, read(status(1004.0), s, now + 60).state(now + 60))
        // At a light: a new report from the same place.
        val later = read(status(1004.0, at = "2026-12-22T15:54:41Z"), s, now + 120)
        assertEquals(CarState.IGNITION_ON, later.state(now + 120)); assertTrue(later.inUse)
    }

    @Test fun whatTheCarSaysCounts() {
        fun kinetic(moving: Boolean) = "\"kinetic\":{\"createdAt\":\"2026-12-22T15:52:41Z\",\"moving\":$moving},"
        assertEquals(CarState.DRIVING, read(status(1000.0, kinetic = kinetic(true))).state(now))
        assertEquals(CarState.IGNITION_ON, read(status(1004.0, kinetic = kinetic(false)), before(1000.0)).state(now))
        assertEquals(CarState.PARKED, read(status(1004.0, ignition = "Stop"), before(1000.0)).state(now))
        val cable = read(status(1004.0, plugged = true), before(1000.0))
        assertEquals(CarState.PLUGGED, cable.state(now)); assertFalse(cable.inUse)
        // The cable state can lag behind.
        assertEquals(CarState.DRIVING, read(status(1000.0, kinetic = kinetic(true), plugged = true)).state(now))
    }

    @Test fun directionOfTheLastPosition() {
        fun heading(v: String) = read(AppJson.parseToJsonElement("""{"lastPosition":{"properties":{"heading":$v}}}""")).heading
        assertEquals(270.0, heading("270")!!, 0.0)
        assertEquals(null, heading("-1"))
        assertEquals(null, heading("null"))
    }

    @Test fun anOldReportSaysNothing() {
        assertEquals(CarState.PARKED, read(status(1000.0), at = now + 1000).state(now + 1000))
        // Read in time, shown much later.
        assertEquals(CarState.PARKED, read(status(1000.0)).state(now + 1000))
        assertEquals(CarState.PARKED, read(status(1004.0), before(1000.0)).state(now + 1000))
    }

    @Test fun movingWithAnOldTimeStillCounts() {
        fun d(movingAt: Long, ignition: String, reportedAt: Long) = StatusParser.driving(true, movingAt, ignition, reportedAt, false, false, false, now)
        // On the motorway "moving" may keep the time of the start.
        assertTrue(d(now - 3600, "StartUp", now - 60))
        assertFalse(d(now - 3600, "StartUp", now - 3600))
        assertFalse(d(now - 3600, "", now))
    }
}
