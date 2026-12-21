package app.plumen.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargersTest {
    @Test fun preferredNetworks() {
        assertTrue(Chargers.matches("EnBW mobility+ EnBW", setOf("EnBW")))
        assertTrue(Chargers.matches("Aral", setOf("Aral pulse")))
        assertTrue(Chargers.matches("E.ON Drive", setOf("E.ON")))
        assertTrue(Chargers.matches("IONITY GmbH", setOf("Ionity")))
        assertFalse(Chargers.matches("Stadtwerke Weißenburg", setOf("E.ON", "EnBW")))
        assertFalse(Chargers.matches("", setOf("Tesla")))
    }

    @Test fun parsesOverpass() {
        val json = """{"elements":[{"type":"node","lat":49.0,"lon":11.0,"tags":{"amenity":"charging_station","operator":"EnBW","capacity":"4","socket:type2_combo":"4","socket:type2_combo:output":"150 kW"}}]}"""
        val c = Chargers.parse(json, 49.0, 11.1).single()
        assertEquals("EnBW", c.name)
        assertEquals(4, c.points)
        assertEquals(150.0, c.maxKw!!, 0.01)
        assertTrue(c.ccs)
        assertEquals(7.3, c.distanceKm, 0.3)
    }
}
