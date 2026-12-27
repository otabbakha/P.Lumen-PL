package app.plumen.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherHereTest {
    private val w = WeatherNow(10.0, 2, true, fetchedAt = 1000, lat = 10.0, lon = 20.0)

    @Test fun `asked again after 15 minutes or 10 km`() {
        assertTrue(w.holdsAt(10.05, 20.0, 1800))
        assertFalse(w.holdsAt(10.0, 20.0, 1900))
        assertFalse(w.holdsAt(10.1, 20.0, 1010))
        assertFalse(w.copy(lat = null).holdsAt(10.0, 20.0, 1010))
    }

    @Test fun `only about a kilometre is kept`() {
        assertEquals(10.12, PhonePlace.round(10.12345), 0.0)
        assertEquals(-20.99, PhonePlace.round(-20.98765), 0.0)
    }
}
