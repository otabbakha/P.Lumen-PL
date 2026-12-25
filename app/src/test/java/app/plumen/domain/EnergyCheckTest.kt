package app.plumen.domain

import app.plumen.core.AppJson
import org.junit.Assert.assertEquals
import org.junit.Test

class EnergyCheckTest {
    private fun energies(level: Int?) = if (level == null) "[]" else """[{"type":"Electric","level":$level}]"""
    private fun trip(start: String, km: Int, from: Int?, to: Int?, wh: Int?) = AppJson.parseToJsonElement(
        """{"startedAt":"$start","distance":$km,"startEnergies":${energies(from)},"endEnergies":${energies(to)}""" +
            (wh?.let { ""","energyConsumptions":[{"type":"Fuel","consumption":7},{"type":"Electric","consumption":$it}]""" } ?: "") + "}")

    @Test fun addsUpTheTripsAsReported() {
        val lines = EnergyCheck.trips(listOf(
            trip("2026-02-10T12:00:00Z", 20, 80, 70, 2000),
            trip("2026-02-11T12:00:00Z", 40, 70, 50, 6000),
            trip("2026-03-10T12:00:00Z", 5, 50, 48, 1000),
            // The same trip again with a later answer: only that one counts.
            trip("2026-03-11T12:00:00Z", 1, 48, 47, 10),
            trip("2026-03-11T12:00:00Z", 20, 48, 40, 1600),
            trip("2026-03-12T12:00:00Z", 9, null, null, 900),
            trip("2026-03-13T12:00:00Z", 9, 40, null, 900),
            trip("2026-03-14T12:00:00Z", 9, 40, 35, null),
            trip("2026-03-15T12:00:00Z", 9, 40, 40, 900),
        ))
        assertEquals(listOf(
            "8 trips read · no levels 1 · only one level 1 · levels but no energy 1 · level not lower 1",
            "used: 4 trips · 85 km · 40 % · 10600 Wh · 265 Wh per %",
            "from 5 % on: 3 trips · 80 km · 38 % · 9600 Wh · 252.6 Wh per % · lowest 200 · median 200 · highest 300",
            "2026-02: 2 trips · 60 km · 30 % · 8000 Wh · 266.7 Wh per %",
            "2026-03: 2 trips · 25 km · 10 % · 2600 Wh · 260 Wh per %",
        ), lines)
    }

    @Test fun withoutLevelsThereIsNothingToAddUp() {
        assertEquals(listOf(
            "1 trips read · no levels 1 · only one level 0 · levels but no energy 0 · level not lower 0",
            "used: 0 trips · 0 km · 0 % · 0 Wh · – Wh per %",
            "from 5 % on: 0 trips · 0 km · 0 % · 0 Wh · – Wh per %",
        ), EnergyCheck.trips(listOf(trip("2026-02-10T12:00:00Z", 20, null, null, 2000))))
    }

    private fun point(ts: Long, soc: Double, wh: Double?, charging: Boolean = true, at: Long = ts, odo: Double = 100.0) =
        SocPoint(ts, soc, charging, odo = odo, load = BatteryLoad(wh, 30000.0, null, at))

    @Test fun everyChargeCountsForItself() {
        val lines = EnergyCheck.charging(listOf(
            // Before the time asked for.
            point(100, 10.0, 1000.0), point(200, 60.0, 9000.0),
            point(1000, 20.0, 6000.0), point(2000, 25.0, 7000.0), point(3000, 40.0, 12000.0),
            point(4000, 40.0, 12000.0, charging = false),
            // Less than 5 %.
            point(5000, 40.0, 12000.0), point(6000, 44.0, 13000.0),
            // Driven without a reading in between.
            point(9000, 50.0, 15000.0, odo = 150.0), point(9500, 60.0, 18100.0, odo = 150.0),
            // The energy is from another time.
            point(9900, 70.0, 18100.0, at = 9500, odo = 150.0),
        ), 1000)
        assertEquals(listOf("2 charges · 30 % · 9100 Wh · 303.3 Wh per % · left out, energy from another time: 1 readings", "10 % · 3100 Wh · 310 Wh per %", "20 % · 6000 Wh · 300 Wh per %"), lines)
        assertEquals(listOf("0 charges"), EnergyCheck.charging(emptyList(), 0))
    }
}
