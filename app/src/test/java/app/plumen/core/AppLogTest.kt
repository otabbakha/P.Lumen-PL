package app.plumen.core

import app.plumen.api.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneOffset

class AppLogTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = 86_400_000L
    private val t0 = 20_000 * day + 1000

    @Test fun `newest first, fourteen days, no secrets`() {
        val s = LogStore(tmp.root) { ZoneOffset.UTC }
        s.add(LogEntry(t0, LogEvent.FETCH_START, listOf(LogText.OPENED.arg)))
        s.add(LogEntry(t0 + 1, LogEvent.CRASH, listOf("X", "line 1\nline 2 pin=1234")))
        assertEquals(listOf(LogEvent.CRASH, LogEvent.FETCH_START), s.read(t0).map { it.event })
        assertEquals("line 1\nline 2 pin=<removed>", s.read(t0).first().args[1])
        assertEquals(2, s.read(t0 + 13 * day).size)
        assertTrue(s.read(t0 + 14 * day).isEmpty())
        s.add(LogEntry(t0 + 14 * day, LogEvent.FETCH_DONE, emptyList()))
        assertEquals(1, tmp.root.listFiles()!!.size)
    }

    @Test fun `known reasons are stored by name`() {
        assertEquals("HTTP 503 · @text:SERVER", AppLog.reason(ApiException("http 503", 503)))
        assertEquals("HTTP 429 · @text:LIMIT", AppLog.reason(ApiException("http 429", 429)))
        assertEquals("@text:OFFLINE", AppLog.reason(java.net.UnknownHostException("x")))
        assertEquals("IllegalStateException odd", AppLog.reason(IllegalStateException("odd")))
        assertEquals(LogText.OFFLINE, AppLog.known(java.net.UnknownHostException("Unable to resolve host \"example.org\"")))
        assertEquals(LogText.REFUSED, AppLog.known(ApiException("http 404", 404)))
        assertEquals(null, AppLog.known(IllegalStateException("odd")))
        // Where it happened, but not the text of the error.
        val place = AppLog.place(IllegalStateException("odd"))
        assertTrue(place, Regex("IllegalStateException · AppLogTest.kt:\\d+").matches(place))
    }

    @Test fun `five taps within three seconds`() {
        val t = TwoFingerTaps()
        assertFalse((0L..3L).any { t.tap(it * 500) })
        assertTrue(t.tap(2_000))
        assertFalse(t.tap(2_100))
        val slow = TwoFingerTaps()
        assertFalse((0L..9L).any { slow.tap(it * 800) })
    }
}
