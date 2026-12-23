package app.plumen.domain

import app.plumen.core.AppJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPlaceCheckTest {
    /** Made-up places on the equator, where 0.1° are about 11.1 km. */
    private fun answer(start: String, end: String, km: Double, from: Double, to: Double) = AppJson.parseToJsonElement(
        """{"id":"$start","startedAt":"$start","stoppedAt":"$end","distance":$km,"startMileage":100,
        "startPosition":{"geometry":{"coordinates":[$from,0.0]}},"stopPosition":{"geometry":{"coordinates":[$to,0.0]}}}""",
    )
    private val t1 = "2026-01-01T08:00:00Z" to "2026-01-01T08:20:00Z"
    private val t2 = "2026-01-01T09:00:00Z" to "2026-01-01T09:20:00Z"
    private val now = 1_767_261_600L

    @Test fun showsAnEndThatIsCorrectedLater() {
        var log = TripRawLog.add(null, listOf(answer(t1.first, t1.second, 12.0, 10.0, 10.0)), now)
        log = TripRawLog.add(log, listOf(answer(t1.first, t1.second, 12.0, 10.0, 10.1)), now + 300)
        log = TripRawLog.add(log, listOf(answer(t2.first, t2.second, 12.0, 10.1, 10.2)), now + 600)
        val (second, first) = TripRawLog.placeCheck(log)
        assertEquals("driven 12.0 km · straight line 11.1 km · start moved 0.0 km · end moved 11.1 km · end to next start 0.0 km", first)
        assertTrue("end moved 0.0 km" in second)
        assertFalse("next start" in second)
    }

    @Test fun showsAnEndThatStaysAtTheStart() {
        var log = TripRawLog.add(null, listOf(answer(t1.first, t1.second, 12.0, 10.0, 10.0)), now)
        log = TripRawLog.add(log, listOf(answer(t2.first, t2.second, 12.0, 10.1, 10.2)), now)
        assertTrue("straight line 0.0 km · start moved 0.0 km · end moved 0.0 km · end to next start 11.1 km" in TripRawLog.placeCheck(log).last())
    }
}
