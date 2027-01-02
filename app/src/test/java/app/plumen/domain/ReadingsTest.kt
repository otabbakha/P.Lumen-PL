package app.plumen.domain

import app.plumen.domain.Readings.Reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingsTest {
    private val t = 20_000L * 86_400

    private fun List<Reading>.entry() = fold(null as String?) { e, r -> Readings.add(e, r) ?: e }

    @Test fun whatGoesInComesBack() {
        val list = listOf(Reading(t, 80.0, 1234.5, -3.5), Reading(t + 300, 79.0, 1240.0, null), Reading(t + 600, 79.5, null, 4.0, charging = true))
        assertEquals(list, Readings.decode(list.entry()))
        assertEquals(emptyList<Reading>(), Readings.decode(null))
        assertEquals(listOf(list[0]), Readings.decode("rubbish;;5;" + listOf(list[0]).entry()))
    }

    @Test fun onlyWhatIsNew() {
        val e = listOf(Reading(t, 80.0, 1234.5)).entry()
        assertNull("the same report again", Readings.add(e, Reading(t, 80.0, 1234.5)))
        assertNull("an older one", Readings.add(e, Reading(t - 60, 81.0)))
        assertNull("the same values within the hour", Readings.add(e, Reading(t + 600, 80.0, 1234.5)))
        assertEquals(2, Readings.decode(Readings.add(e, Reading(t + 3600, 80.0, 1234.5))).size)
        assertEquals(2, Readings.decode(Readings.add(e, Reading(t + 60, 80.0, 1234.5, charging = true))).size)
    }

    /** Of a reading only what the privacy policy names; the keys sort by day, so the old ones go together. */
    @Test fun nothingElseAndNotForLongerThanAYear() {
        val p = SocPoint(t, 63.04, charging = true, precond = true, odo = 1000.04, load = BatteryLoad(1.0, 2.0, 3.0), temp = 7.96, leftSec = 900)
        assertEquals("$t,63,1000,8,1", Readings.add(null, Readings.of(p)))
        val now = t + 400 * 86_400L
        val keys = (0L..400L).map { Readings.key(t + it * 86_400, "V") }
        assertEquals(keys, keys.shuffled(java.util.Random(1)).sorted())
        assertEquals(366, keys.count { it >= Readings.oldest(now) })
        assertEquals(t, Readings.dayOf(keys[0]))
        assertTrue(keys.all { it.startsWith("raw:") })
    }

    /** A year with much driving and charging stays near a megabyte. */
    @Test fun aYearIsSmall() {
        val day = (0 until 90).map { Reading(t + it * 300L, 80 - it * 0.5, 23456.7 + it * 4, 7.5) }.entry()!!
        assertTrue(day.length * 365 < 1_200_000)
    }
}
