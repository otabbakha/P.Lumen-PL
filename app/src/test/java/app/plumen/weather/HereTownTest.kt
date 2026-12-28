package app.plumen.weather

import android.app.Application
import app.plumen.export.PlaceAnswer
import app.plumen.ui.Places
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HereTownTest {
    private var saved: String? = null
    private var answer: PlaceAnswer = PlaceAnswer.Name("Exampletown")
    private val asked = mutableListOf<Pair<Double, Double>>()
    private val town = HereTown({ _, _ -> saved }, { la, lo -> asked += la to lo; answer })
    private fun at(lat: Double, lon: Double = 20.0, mayAsk: Boolean = true) = runBlocking { town.update(lat, lon, mayAsk); town.name.value }

    @Test fun `a name on the phone needs no question`() {
        saved = "Nearby"
        assertEquals("Nearby", at(10.0))
        assertEquals(0, asked.size)
    }

    @Test fun `asked again from 2 km on, however long the weather holds`() {
        assertEquals("Exampletown", at(10.0))
        answer = PlaceAnswer.Name("Othertown")
        assertEquals("about 1.1 km", "Exampletown", at(10.01))
        assertEquals(1, asked.size)
        assertEquals("about 2.2 km", "Othertown", at(10.02))
        assertEquals(listOf(10.0 to 20.0, 10.02 to 20.0), asked)
        assertEquals("the weather is still the same", true, WeatherNow(10.0, 2, true, fetchedAt = 1000, lat = 10.0, lon = 20.0).holdsAt(10.02, 20.0, 1100))
    }

    @Test fun `without an answer the old name goes and the next time asks again`() {
        at(10.0)
        for (no in listOf(PlaceAnswer.Unreachable, PlaceAnswer.Refused)) { answer = no; assertNull(at(10.05)) }
        answer = PlaceAnswer.Name("Othertown")
        assertEquals("Othertown", at(10.05))
        assertEquals(4, asked.size)
    }

    @Test fun `a place without a name is not asked for again and again`() {
        answer = PlaceAnswer.Nothing
        assertNull(at(10.0)); assertNull(at(10.0))
        assertEquals(1, asked.size)
    }

    @Test fun `nothing is asked before the new terms are read`() {
        assertNull(at(10.0, mayAsk = false))
        assertEquals(0, asked.size)
        assertEquals("Exampletown", at(10.0))
    }

    @Test fun `turned off nothing stays`() {
        at(10.0); town.clear()
        assertNull(town.name.value)
    }

    @Test fun `the nearest town of a trip within 1 km`() {
        val names = mapOf("10.0050,20.0000" to "Exampletown, Example Street", "10.0020,20.0000" to "Main Street", "10.0080,20.0000" to "Othertown, Road 1", "10.0300,20.0000" to "Faraway, Road 2", "x" to "Broken, Key")
        assertEquals("a name without a comma may be a street", "Exampletown", Places.townNear(names, 10.0, 20.0))
        assertNull(Places.townNear(names, 10.05, 20.0))
        assertNull(Places.townNear(emptyMap<String, Any>(), 10.0, 20.0))
    }

    @Test fun `only the town, never a street`() {
        fun parse(address: String) = Places.parseTown("""{"address":{$address}}""")
        assertEquals("Exampletown", parse(""""road":"Example Street","suburb":"North","city":"Exampletown""""))
        assertEquals("Examplevillage", parse(""""hamlet":"Farm","village":"Examplevillage","county":"Example County""""))
        assertNull(parse(""""road":"Example Street","county":"Example County""""))
        assertNull(Places.parseTown("no json"))
    }
}
