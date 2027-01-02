package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDateTime
import java.time.LocalTime

class OpeningHoursTest {
    private fun on(text: String, d: DayOfWeek) = OpeningHours.parse(text)!!.on(d).joinToString(", ")

    @Test fun `common forms`() {
        val t = "Mo-Fr 08:00-12:30,14:00-18:00; Sa 9:00-14:00; PH off"
        assertEquals("08:00–12:30, 14:00–18:00", on(t, WEDNESDAY)); assertEquals("09:00–14:00", on(t, SATURDAY)); assertEquals("", on(t, SUNDAY))
        assertEquals("09:00–14:00", on("Mo-Fr 08:00-18:00, Sa 09:00-14:00", SATURDAY))
        assertEquals("10:00–20:00", on("10:00-20:00", SUNDAY)); assertEquals("10:00–20:00", on("Mo-Su,PH 10:00 - 20:00", SUNDAY))
        assertEquals("a later rule counts", "", on("Mo-Su 10:00-18:00; Mo off", MONDAY))
        assertEquals("over the weekend", "08:00–24:00", on("Fr-Mo 08:00-24:00", SUNDAY)); assertEquals("", on("Fr-Mo 08:00-24:00", TUESDAY))
        assertTrue(OpeningHours.parse("24/7")!!.always); assertTrue(OpeningHours.parse("Mo-Su 00:00-24:00")!!.always)
    }

    @Test fun `after a comma a rule adds, after a semicolon it replaces`() {
        val t = "Mo-Fr 08:00-12:00, Fr 14:00-18:00"
        assertEquals("08:00–12:00, 14:00–18:00", on(t, FRIDAY)); assertEquals("08:00–12:00", on(t, MONDAY)); assertEquals("", on(t, SATURDAY))
        assertEquals("the order of the hours", "08:00–12:00, 14:00–18:00", on("Mo-Fr 14:00-18:00, Fr 08:00-12:00", FRIDAY))
        assertEquals("14:00–18:00", on("Mo-Fr 08:00-12:00; Fr 14:00-18:00", FRIDAY))
        assertEquals("the second of two rules after a semicolon adds", "09:00–12:00, 15:00–17:00", on("Mo-Su 08:00-20:00; Sa 09:00-12:00, Sa 15:00-17:00", SATURDAY))
        assertNull("other hours on top", OpeningHours.parse("Mo-Fr 08:00-18:00, Fr 10:00-16:00")); assertNull(OpeningHours.parse("Mo-Fr 18:00-02:00, Fr 23:00-24:00"))
        assertNull("closed after all", OpeningHours.parse("Mo-Fr 08:00-18:00, Fr off"))
    }

    @Test fun `what is not sure gives nothing`() {
        for (t in listOf("Mar-Oct 10:00-18:00", "sunrise-sunset", "Mo-Fr 08:00+", "Mo[1] 10:00-12:00", "Mo-Fr 08:00-18:00 \"by appointment\"", "SH Mo-Fr 10:00-12:00", "Mo-Fr 08:00-18:00 || \"call\"", "PH 10:00-12:00", "", "off", "Mo 25:00-26:00", "whatever"))
            assertNull(t, OpeningHours.parse(t))
    }

    @Test fun `past midnight`() {
        val h = OpeningHours.parse("Fr-Sa 18:00-02:00; Su 12:00-26:00")!!
        assertEquals("18:00–02:00", h.on(FRIDAY).joinToString()); assertEquals("12:00–02:00", h.on(SUNDAY).joinToString())
        // 2 January 2026 is a Friday.
        fun until(day: Int, hour: Int, min: Int = 0) = h.until(LocalDateTime.of(2026, 1, day, hour, min))
        assertNull("Friday, one in the night", until(2, 1)); assertNull(until(2, 23))
        assertEquals(LocalTime.of(2, 0), until(3, 1)); assertEquals("Monday night", LocalTime.of(2, 0), until(5, 1, 59)); assertNull(until(5, 2))
        assertNull("ends with the day", OpeningHours.parse("Mo-Su 08:00-24:00")!!.until(LocalDateTime.of(2026, 1, 3, 0, 0)))
    }

    @Test fun `the week in groups`() {
        val w = OpeningHours.parse("Mo-Th 07:00-22:00; Fr,Sa 07:00-23:00")!!.week()
        assertEquals(listOf(MONDAY, FRIDAY, SUNDAY), w.map { it.first.first() }); assertEquals(listOf(4, 2, 1), w.map { it.first.size })
    }
}
