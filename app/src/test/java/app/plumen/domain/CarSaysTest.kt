package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.ZoneOffset

class CarSaysTest {
    // 1 March 2030, 10:00 UTC.
    private val t = 1898589600L
    private fun answer(min: Int, air: String, more: String = "") = RawAnswer(t + min * 60, true, """{"energies":[],"preconditioning":{"airConditioning":{$air}}$more}""")
    private val place = ""","lastPosition":{"geometry":{"type":"Point","coordinates":[1.5,2.5]}}"""

    @Test fun whyTheClimateControlDidNotStart() {
        val lines = CarSays.summary(listOf(
            answer(0, """"status":"Disabled"""", place), answer(5, """"status":"Disabled","updatedAt":"2030-03-01T10:05:00Z"""", place),
            answer(9, """"status":"Disabled","failureCause":"DoorOpened"""", place),
        ), ZoneOffset.UTC)
        assertEquals(listOf(
            "1 Mar 10:09 · climate Disabled · reason DoorOpened · privacy – · location sent yes",
            "1 Mar 10:00 · climate Disabled · reason – · privacy – · location sent yes",
        ), lines)
        assertFalse("no place", lines.any { "1.5" in it || "2.5" in it })
    }

    @Test fun whetherTheCarKeepsItsLocation() {
        val lines = CarSays.summary(listOf(answer(0, """"status":"Finished"""", ""","privacy":{"state":"Geolocation"}""")), ZoneOffset.UTC)
        assertEquals(listOf("1 Mar 10:00 · climate Finished · reason – · privacy Geolocation · location sent no"), lines)
    }

    @Test fun onlySingleWordsAreRepeated() {
        val lines = CarSays.summary(listOf(answer(0, """"status":"12 Example Street","failureCause":"VR3TESTTESTTEST01"""")), ZoneOffset.UTC)
        assertEquals("1 Mar 10:00 · climate other · reason other · privacy – · location sent no", lines.single())
    }

    @Test fun unreadableAnswersAreLeftOut() {
        assertEquals(emptyList<String>(), CarSays.summary(listOf(RawAnswer(t, true, null), RawAnswer(t, true, "{}"), RawAnswer(t, true, "no json"))))
        val many = List(14) { answer(it, """"status":"${if (it % 2 == 0) "Enabled" else "Disabled"}"""") }
        assertEquals(10, CarSays.summary(many, ZoneOffset.UTC).size)
        assertEquals("1 Mar 10:13", CarSays.summary(many, ZoneOffset.UTC).first().substringBefore(" ·"))
    }
}
