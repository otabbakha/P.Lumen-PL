package app.plumen.domain

import app.plumen.core.AppJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactTest {
    private val vin = "VR3UHZKXZ" + "LT012345"

    @Test fun `copies hold no vin, account or location`() {
        val raw = """{"id":"abc","vin":"$vin","level":64,"note":"car $vin","lastPosition":{"type":"Feature","geometry":{"coordinates":[11.5,48.1]}},"energies":[{"type":"Electric"}]}"""
        val out = Redact.json(AppJson.parseToJsonElement(raw)).toString()
        listOf(vin, "abc", "48.1", "11.5").forEach { assertFalse(it, it in out) }
        assertTrue("\"level\":64" in out && "Electric" in out)
    }

    @Test fun `only the switch keeps the location`() {
        val s = "Status read | 48.1234, 11.5678 | $vin | someone@example.com"
        assertEquals("Status read | <removed> | <removed> | <removed>", Redact.text(s))
        assertEquals("Status read | 48.1234, 11.5678 | <removed> | <removed>", Redact.text(s, keepLocation = true))
    }

    @Test fun `tokens, pin and codes never stay`() {
        val s = Redact.secrets("Authorization: Bearer abcdefgh12345 pin=1234 \"access_token\":\"xyz987\" smsCode: 555111 eyJhbGciOiJI.eyJzdWIi.sig")
        listOf("abcdefgh12345", "1234 ", "xyz987", "555111", "eyJ").forEach { assertFalse(it, it in s) }
    }

    @Test fun `ordinary texts stay as they are`() {
        listOf("Fetch failed HTTP 503", "64 %, 182 km", "at app.plumen.sync.Repository.refresh(Repository.kt:305)", "2026-12-22 09:18:03", "p-lumen-2026-12-22.plumen")
            .forEach { assertEquals(it, Redact.text(it)) }
    }
}
