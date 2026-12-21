/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import app.plumen.core.AppJson
import app.plumen.core.obj
import app.plumen.core.str
import app.plumen.domain.VehicleStatus
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class RemoteRequestTest {

    @Test
    fun chargeRequestUsesDelayedTime() {
        val status = VehicleStatus(fetchedAt = 0, nextDelayedTime = "PT22H30M")
        val json = AppJson.parseToJsonElement(
            RemoteControl.buildRequest(Command.CHARGE_START, status, "VIN1", "C1", "tok", "cid", Instant.parse("2026-01-02T03:04:05.678Z")),
        )
        assertEquals("2026-01-02T03:04:05Z", json.str("req_date"))
        assertEquals("immediate", json.obj("req_parameters").str("type"))
        assertEquals("22", json.obj("req_parameters").obj("program").str("hour"))
        assertEquals("30", json.obj("req_parameters").obj("program").str("minute"))
        assertEquals(23 to 0, RemoteControl.delayedTime(null))
    }

    @Test
    fun climateAlwaysSendsPrograms() {
        val p = RemoteControl.parameters(Command.CLIMATE_OFF, null)
        assertEquals("deactivate", p.str("asap"))
        val programs = p["programs"] as JsonObject
        assertEquals(setOf("program1", "program2", "program3", "program4"), programs.keys)
        assertEquals("34", programs.obj("program1").str("hour"))
    }

    @Test
    fun correlationStamp() {
        assertEquals("20260102030405678", RemoteControl.STAMP.format(Instant.parse("2026-01-02T03:04:05.678Z")))
    }
}
