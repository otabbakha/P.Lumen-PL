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

    private fun charger(name: String, lat: Double, points: Int? = null, kw: Double? = 300.0, near: Int = 0) = Charger(name, lat, 10.0, 0.0, points, kw, true, false, name, near = near)

    @Test fun powerOutOfTheNameWhenNoneIsEntered() {
        assertEquals(300.0, Chargers.power(null, "Ladepark 8x300 kW")!!, 0.0)
        assertEquals(22.5, Chargers.power(null, "Markt 22,5kW")!!, 0.0)
        assertEquals(50.0, Chargers.power(50.0, "Hub 300 kW")!!, 0.0)
        listOf("Hub 77", "Speicher 500 kWh", "", "Halle 1 kW").forEach { assertEquals(it, null, Chargers.power(null, it)) }
    }

    @Test fun nonsenseIsNoNumberOfChargePoints() {
        assertEquals(8, Chargers.count(8, 300.0))
        listOf(150 to 150.0, 360 to null, 61 to 300.0, 0 to 50.0, null to 50.0).forEach { (n, kw) -> assertEquals(null, Chargers.count(n, kw)) }
    }

    @Test fun chargersOfOneOperatorAreOnePlace() {
        // 0.001 degrees are about 110 m.
        val all = listOf(charger("Volt", 50.0, 2, 150.0, near = 1), charger("Volt GmbH · Hub 2", 50.001, 4, near = 2), charger("Volt", 50.0005), charger("Ampere", 50.0, 2), charger("Volt", 50.01, 2), charger("", 50.0, 1), charger("", 50.0, 1))
        val p = Chargers.places(all)
        val hub = p.single { it.name == "Volt GmbH · Hub 2" }
        assertEquals(7, hub.points); assertEquals(300.0, hub.maxKw!!, 0.0); assertEquals(3, hub.near)
        // Another operator, one further away, and those without a name stay.
        assertEquals(5, p.size)
    }

    @Test fun bothSidesOfTheRoadStayApart() {
        val all = listOf(charger("Volt", 50.0, 4), charger("Volt", 50.001, 4))
        assertEquals(2, Chargers.places(all) { if (it.lat > 50.0005) 1 else -1 }.size)
        assertEquals(8, Chargers.places(all).single().points)
    }

    @Test fun fastAndSlowPointsInOneSpotAreOneStation() {
        val fast = Charger("Volt · Hub", 50.0, 11.0, 1.0, 4, 300.0, ccs = true, type2 = false, operator = "Volt", near = 1)
        val slow = fast.copy(name = "Volt", points = 2, maxKw = 22.0, ccs = false, type2 = true, near = 2)
        val other = slow.copy(name = "Ampere", operator = "Ampere")
        val c = Chargers.spots(listOf(slow, other, fast))
        assertEquals(listOf("Ampere", "Volt · Hub"), c.map { it.name })
        // As many as there are with that power, never all of them.
        assertEquals(4, c[1].points); assertEquals(300.0, c[1].maxKw!!, 0.0); assertEquals(Slower(2, 22.0), c[1].slower)
        assertTrue(c[1].ccs && c[1].type2); assertEquals(3, c[1].near); assertEquals(null, c[0].slower)
        // Filtered first: what is not wanted is not in it.
        assertEquals(listOf(fast), Chargers.spots(Chargers.filter(listOf(slow, other, fast), 50, app.plumen.data.PlugFilter.ANY)))
        // The two strongest, equal ones together.
        assertEquals(Slower(3, 50.0), Chargers.spots(listOf(slow, fast, slow.copy(maxKw = 50.0, points = 1), slow.copy(maxKw = 50.0))).single().slower)
        // What nobody has entered stays unknown.
        assertEquals(Slower(null, 22.0), Chargers.spots(listOf(fast, slow, slow.copy(points = null))).single().slower)
        assertEquals(null, Chargers.spots(listOf(fast, slow.copy(maxKw = null))).single().slower)
        assertEquals(2, Chargers.spots(listOf(fast.copy(maxKw = null), slow)).size)
        // Without an operator, or a few steps away, nobody knows whether they belong together.
        assertEquals(2, Chargers.spots(listOf(fast.copy(name = ""), slow.copy(name = ""))).size)
        assertEquals(2, Chargers.spots(listOf(fast, slow.copy(lat = 50.0001))).size)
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

    @Test fun networksUnderTheirNamesInTheDutchRegister() {
        fun networks(operator: String) = Chargers.NETWORKS.filter { Chargers.matches(operator, setOf(it)) }
        assertEquals(listOf("E.ON"), networks("Essent | E.ON Drive Public"))
        assertEquals(listOf("Shell Recharge"), networks("Ubitricity Shell Recharge"))
        assertEquals(listOf("TotalEnergies"), networks("TotalEnergies"))
        assertEquals(listOf("Ionity"), networks("IONITY"))
        listOf("Vattenfall InCharge", "Qwello Benelux BV", "E-Flux by Road", "Eneco", "Heijmans", "Velian").forEach { assertEquals(it, emptyList<String>(), networks(it)) }
    }
}
