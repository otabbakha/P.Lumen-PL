package app.plumen.domain

import app.plumen.R
import app.plumen.core.AppJson
import app.plumen.core.isoToEpoch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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

    @Test fun anAnswerWithoutTheListChangesNothing() {
        assertThrows(CarAlerts.NoList::class.java) { CarAlerts.update(AppJson.parseToJsonElement("{}"), "v", emptyList(), now) }
        assertTrue(CarAlerts.update(AppJson.parseToJsonElement("""{"total":0,"_links":{}}"""), "v", emptyList(), now).alerts.isEmpty())
    }

    @Test fun names() {
        assertEquals(R.string.al_parking_brake, CarAlerts.name("parkingBreakFault"))
        assertEquals(null, CarAlerts.name("someNewFault"))
        assertEquals("Some new fault", CarAlerts.plain("someNewFault"))
        assertEquals("Fehler in der Feststellbremse", CarAlerts.plain("Fehler in der Feststellbremse"))
    }

    @Test fun onlyTheDocumentedNumberMeansNone() {
        assertTrue(CarAlerts.isNone(app.plumen.api.ApiException("http 404", 404, "40499")))
        for (n in listOf(null, "40400")) assertTrue(!CarAlerts.isNone(app.plumen.api.ApiException("http 404", 404, n)))
        assertTrue(CarAlerts.update(CarAlerts.NONE, "v", emptyList(), now).alerts.isEmpty())
        assertEquals("40499", app.plumen.api.HttpResult(404, """{"code":40499,"message":"x"}""").errorNumber)
        assertEquals(null, app.plumen.api.HttpResult(404, """{"code":"404"}""").errorNumber)
    }

    @Test fun nothingReadIsNoAllClear() {
        assertTrue(CarAlerts.unread("HTTP 404", "", "yes"))
        assertTrue(CarAlerts.unread("", "none (HTTP 404 · 40499)", "no"))
        assertTrue(!CarAlerts.unread("", "none (HTTP 404 · 40499)", "yes"))
        assertTrue(!CarAlerts.unread(null, null, null))
    }
}
