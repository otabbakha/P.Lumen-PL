package app.plumen.domain

import app.plumen.R
import app.plumen.core.AppJson
import app.plumen.core.isoToEpoch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarAlertsTest {
    private val now = isoToEpoch("2026-12-22T18:30:00Z")!!
    private fun answer(vararg a: String) = AppJson.parseToJsonElement("""{"_embedded":{"alerts":[${a.joinToString(",")}]}}""")
    private fun alert(id: String?, at: String, active: Boolean) =
        """{${if (id != null) "\"id\":\"$id\"," else ""}"type":"parkingBreakFault","active":$active,"startedAt":"$at"}"""

    @Test fun shortAlertIsStillTold() {
        val u = CarAlerts.update(answer(alert("1", "2026-12-22T18:11:00Z", false)), "v", emptyList(), now)
        assertEquals(1, u.news.size)
        assertFalse(u.news[0].active)
        // Only once.
        assertTrue(CarAlerts.update(answer(alert("1", "2026-12-22T18:11:00Z", false)), "v", u.alerts, now + 900).news.isEmpty())
    }

    @Test fun oldOnesThatAreOverStayQuiet() {
        assertTrue(CarAlerts.update(answer(alert("1", "2026-12-20T18:11:00Z", false)), "v", emptyList(), now).news.isEmpty())
        // Still active, however old.
        assertEquals(1, CarAlerts.update(answer(alert("1", "2026-12-20T18:11:00Z", true)), "v", emptyList(), now).news.size)
    }

    @Test fun sameFaultAgainIsTold() {
        // Without an id, only the type tells them apart.
        val first = CarAlerts.update(answer(alert(null, "2026-12-22T08:00:00Z", true)), "v", emptyList(), now - 36_000).alerts
        assertTrue(CarAlerts.update(answer(alert(null, "2026-12-22T08:00:00Z", true)), "v", first, now).news.isEmpty())
        val both = answer(alert(null, "2026-12-22T08:00:00Z", false), alert(null, "2026-12-22T18:11:00Z", false))
        val u = CarAlerts.update(both, "v", first, now)
        assertEquals(1, u.alerts.size)
        assertEquals(1, u.news.size)
        assertEquals(first[0].firstSeen, u.alerts[0].firstSeen)
        // Gone in between, then active again with the same start.
        assertEquals(1, CarAlerts.update(answer(alert(null, "2026-12-22T08:00:00Z", true)), "v", first.map { it.copy(active = false) }, now).news.size)
    }

    @Test fun names() {
        assertEquals(R.string.al_parking_brake, CarAlerts.name("parkingBreakFault"))
        assertEquals(null, CarAlerts.name("someNewFault"))
        assertEquals("Some new fault", CarAlerts.plain("someNewFault"))
        assertEquals("Fehler in der Feststellbremse", CarAlerts.plain("Fehler in der Feststellbremse"))
    }

    @Test fun driving() {
        fun d(moving: Boolean, movingAt: Long?, ignition: String, reportedAt: Long?, connected: Boolean = false) =
            StatusParser.driving(moving, movingAt, ignition, reportedAt, connected, now)
        assertTrue(d(true, now - 60, "StartUp", now))
        // On the motorway "moving" may keep the time of the start.
        assertTrue(d(true, now - 3600, "StartUp", now - 60))
        // At a red light.
        assertTrue(d(false, now - 60, "StartUp", now - 60))
        assertFalse(d(true, now - 60, "Stop", now))
        assertFalse(d(true, now - 3600, "StartUp", now - 3600))
        assertFalse(d(true, now - 3600, "", now))
        assertFalse(d(true, now - 60, "StartUp", now, connected = true))
    }
}
