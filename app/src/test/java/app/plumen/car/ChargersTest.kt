package app.plumen.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargersTest {
    @Test fun openServerFirstUnlessItJustFailed() {
        val (open, main) = Chargers.SERVERS
        assertTrue(open.contains("private.coffee"))
        Chargers.failedAt.clear()
        assertEquals(listOf(open, main), Chargers.order(1_000_000))
        Chargers.failedAt[open] = 1_000_000
        assertEquals(listOf(main, open), Chargers.order(1_060_000))
        assertEquals(listOf(open, main), Chargers.order(1_600_000))
        Chargers.failedAt[main] = 1_050_000
        assertEquals(listOf(open, main), Chargers.order(1_060_000))
        Chargers.failedAt.clear()
    }

    @Test fun preferredNetworks() {
        assertTrue(Chargers.matches("EnBW mobility+ EnBW", setOf("EnBW")))
        assertTrue(Chargers.matches("Aral", setOf("Aral pulse")))
        assertTrue(Chargers.matches("E.ON Drive", setOf("E.ON")))
        assertTrue(Chargers.matches("IONITY GmbH", setOf("Ionity")))
        assertFalse(Chargers.matches("Stadtwerke Weißenburg", setOf("E.ON", "EnBW")))
        assertFalse(Chargers.matches("", setOf("Tesla")))
        assertFalse(Chargers.matches("Tesla", emptySet()))
    }

    @Test fun networksAreNotFoundInsideOtherNames() {
        val eon = setOf("E.ON"); val mer = setOf("Mer"); val aral = setOf("Aral pulse")
        listOf("E.ON", "E.ON Drive", "E-ON", "EON Drive GmbH", "Drive by E.ON").forEach { assertTrue(it, Chargers.matches(it, eon)) }
        listOf("ChargeOne", "Charge-ON GmbH", "Eonix").forEach { assertFalse(it, Chargers.matches(it, eon)) }
        listOf("Mer", "Mer Germany", "MER GmbH").forEach { assertTrue(it, Chargers.matches(it, mer)) }
        listOf("Mercedes-Benz", "EMERGY", "Stadtwerke Merseburg", "Sommer").forEach { assertFalse(it, Chargers.matches(it, mer)) }
        assertTrue(Chargers.matches("Aral AG", aral))
        assertFalse(Chargers.matches("IONITY Baralle", aral))
        assertTrue(Chargers.matches("Total Energies", setOf("TotalEnergies")))
        assertTrue(Chargers.matches("Shell", setOf("Shell Recharge")))
        assertTrue(Chargers.matches("EWE Go GmbH", setOf("EWE Go")))
        assertTrue(Chargers.matches("Filderstadtwerke", setOf("Stadtwerke")))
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

    @Test fun filtersByPowerAndPlug() {
        val fast = Charger("A", 0.0, 0.0, 1.0, 2, 150.0, ccs = true, type2 = false)
        val slow = Charger("B", 0.0, 0.0, 1.0, 2, 22.0, ccs = false, type2 = true)
        val unknown = Charger("C", 0.0, 0.0, 1.0, null, null, ccs = false, type2 = false)
        val all = listOf(fast, slow, unknown)
        assertEquals(all, Chargers.filter(all, 0, app.plumen.data.PlugFilter.ANY))
        assertEquals(listOf(fast), Chargers.filter(all, 50, app.plumen.data.PlugFilter.ANY))
        assertEquals(listOf(slow), Chargers.filter(all, 0, app.plumen.data.PlugFilter.TYPE2))
        assertEquals(listOf(fast), Chargers.filter(all, 0, app.plumen.data.PlugFilter.CCS))
        // Only the chosen networks.
        val a = fast.copy(operator = "Ionity"); val b = slow.copy(operator = "Other")
        assertEquals(listOf(a), Chargers.filter(listOf(a, b), 0, app.plumen.data.PlugFilter.ANY, setOf("Ionity")))
        assertEquals(listOf(a, b), Chargers.filter(listOf(a, b), 0, app.plumen.data.PlugFilter.ANY, emptySet()))
    }

    @Test fun savedStationsNearby() {
        val c = Charger("A", 49.0, 11.0, 0.0, 2, 150.0, ccs = true, type2 = false, operator = "EnBW")
        val saved = SavedChargers(49.0, 11.0, 1_000, listOf(c, c.copy(name = "B", lat = 49.01, operator = "")))
        val l = saved.near(49.01, 11.0, emptySet(), 2_000)!!
        assertEquals(listOf("B", "A"), l.map { it.name })
        assertEquals(1.1, l[1].distanceKm, 0.1)
        assertEquals("A", saved.near(49.01, 11.0, setOf("EnBW"), 2_000)!!.first().name)
        assertEquals(null, saved.near(49.1, 11.0, emptySet(), 2_000))
        assertEquals(null, saved.near(49.0, 11.0, emptySet(), 1_000 + SavedChargers.KEEP_SEC + 1))
    }
}
