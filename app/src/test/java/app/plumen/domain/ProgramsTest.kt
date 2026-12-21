package app.plumen.domain

import app.plumen.weather.Sky
import app.plumen.weather.WeatherClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgramsTest {
    @Test
    fun emptyOrMissingJsonGivesFourEmptySlots() {
        val list = Programs.parse(null)
        assertEquals(4, list.size)
        assertTrue(list.all { it.empty })
        assertEquals((1..4).toList(), list.map { it.slot })
    }

    @Test
    fun roundTripKeepsProgramsAndEmptySlots() {
        val list = Programs.parse(null).map {
            if (it.slot == 2) it.copy(hour = 7, minute = 15, on = true, days = listOf(true, true, true, true, true, false, false)) else it
        }
        val json = Programs.toJson(list)
        val back = Programs.parse(json)
        assertEquals(list, back)
        assertTrue(json.contains("\"program1\""))
        assertTrue(json.contains("\"hour\":34"))
    }

    @Test
    fun programWithoutDaysIsSentAsOff() {
        val list = listOf(ClimateProgram(1, List(7) { false }, 6, 30, true))
        assertFalse(Programs.parse(Programs.toJson(list))[0].on)
    }

    @Test
    fun weatherCodesMapToIcons() {
        assertEquals(Sky.CLEAR, WeatherClient.skyOf(0))
        assertEquals(Sky.PARTLY, WeatherClient.skyOf(2))
        assertEquals(Sky.FOG, WeatherClient.skyOf(45))
        assertEquals(Sky.RAIN, WeatherClient.skyOf(81))
        assertEquals(Sky.SNOW, WeatherClient.skyOf(73))
        assertEquals(Sky.THUNDER, WeatherClient.skyOf(95))
        assertEquals("5 °C", WeatherClient.format(4.6, false))
        assertEquals("41 °F", WeatherClient.format(5.0, true))
        assertEquals("49.10", WeatherClient.round2(49.0987))
    }
}
