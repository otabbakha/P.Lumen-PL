package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class CableCheckTest {
    // 1 March 2030, 10:00 UTC.
    private val t = 1898589600L
    private fun answer(min: Int, plugged: Boolean, status: String, km: Double) = RawAnswer(t + min * 60, true,
        """{"energies":[{"type":"Electric","updatedAt":"2030-03-01T10:00:00Z","extension":{"electric":{"charging":{"plugged":$plugged,"status":"$status","chargingRate":0}}}}],"ignition":{"type":"Stop"},"odometer":{"mileage":$km}}""")

    @Test fun everyChangeOfTheCableIsOneLine() {
        val list = listOf(answer(0, false, "Disconnected", 100.0), answer(3, true, "Disconnected", 100.0), answer(8, true, "Disconnected", 112.0), answer(20, false, "Disconnected", 112.0))
        val lines = CableCheck.summary(list, ZoneOffset.UTC)
        assertEquals(3, lines.size)
        assertEquals("1 Mar 10:03 · plugged yes · status Disconnected · mode – · rate 0 · ignition Stop · car data 3 min old · since then +12 km", lines[1])
        assertEquals("1 Mar 10:20 · plugged no", lines[0].substringBefore(" · status"))
        assertEquals(1, CableCheck.summary(list, ZoneOffset.UTC, most = 1).size)
        assertEquals(emptyList<String>(), CableCheck.summary(listOf(RawAnswer(t, true, null), RawAnswer(t, true, "{}"))))
    }
}
