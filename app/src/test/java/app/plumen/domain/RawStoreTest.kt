package app.plumen.domain

import app.plumen.core.AppJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class RawStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = 86_400L
    private val t0 = 20_000 * day + 600
    private fun json(s: String) = AppJson.parseToJsonElement(s)
    private fun store() = RawStore(tmp.root) { LocalDate.ofEpochDay(it / day) }

    @Test fun `every fetch is kept and only a new value counts as a change`() {
        val s = store()
        assertTrue(s.add(RawKind.STATUS, "v1", json("""{"level":64,"updatedAt":"a","_links":{"self":1}}"""), t0))
        assertFalse(s.add(RawKind.STATUS, "v1", json("""{"level":64,"updatedAt":"b"}"""), t0 + 60))
        assertTrue(s.add(RawKind.STATUS, "v1", json("""{"level":63,"updatedAt":"c"}"""), t0 + 120))
        val list = s.read(RawKind.STATUS, "v1", t0 + 200)
        assertEquals(listOf(true, false, true), list.map { it.changed })
        // An unchanged answer still opens with the answer it repeats; links are left out.
        assertEquals("""{"level":64,"updatedAt":"a"}""", list[1].text)
        assertTrue(s.read(RawKind.ALERTS, "v1", t0).isEmpty())
        assertTrue(s.read(RawKind.STATUS, "v2", t0).isEmpty())
    }

    @Test fun `the comparison goes on after a restart and over midnight`() {
        store().add(RawKind.STATUS, "v1", json("""{"level":64}"""), t0)
        val s = store()
        assertFalse(s.add(RawKind.STATUS, "v1", json("""{"level":64}"""), t0 + day))
        // The first answer of the day is complete even without a change.
        assertEquals("""{"level":64}""", s.read(RawKind.STATUS, "v1", t0 + day).last().text)
    }

    @Test fun `answers older than seven days are deleted`() {
        val s = store()
        s.add(RawKind.STATUS, "v1", json("""{"level":1}"""), t0)
        s.add(RawKind.STATUS, "v1", json("""{"level":2}"""), t0 + 6 * day)
        assertEquals(2, s.read(RawKind.STATUS, "v1", t0 + 6 * day).size)
        assertEquals(1, s.read(RawKind.STATUS, "v1", t0 + 7 * day).size)
        s.add(RawKind.ALERTS, "v1", json("{}"), t0 + 7 * day)
        assertEquals(2, tmp.root.listFiles()!!.size)
    }

    @Test fun `a change that was not stored does not show an older answer`() {
        val l = RawLog.filled(listOf(RawAnswer(1, true, "{}"), RawAnswer(2, true, null), RawAnswer(3, false, null)))
        assertEquals("{}", l[0].text); assertNull(l[1].text); assertNull(l[2].text)
        assertEquals(RawAnswer(5, true, "a|b"), RawLog.parse(RawLog.line(RawAnswer(5, true, "a|b"))))
        assertNull(RawLog.parse("broken"))
    }

    @Test fun `unusable trips say why`() {
        assertEquals(app.plumen.core.LogText.NO_START, TripImporter.unusable(json("""{"distance":3}""")))
        assertEquals(app.plumen.core.LogText.NO_DISTANCE, TripImporter.unusable(json("""{"startedAt":"2026-12-22T08:00:00Z"}""")))
        assertEquals(app.plumen.core.LogText.TOO_SHORT, TripImporter.unusable(json("""{"startedAt":"2026-12-22T08:00:00Z","distance":0}""")))
        assertNull(TripImporter.unusable(json("""{"startedAt":"2026-12-22T08:00:00Z","distance":3}""")))
    }
}
