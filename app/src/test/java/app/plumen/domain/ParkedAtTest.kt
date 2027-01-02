package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** A car park with made-up shops, written as a tile of the map. One unit is about 0.6 m at the equator. */
class ParkedAtTest {
    private class Out { val o = ByteArrayOutputStream()
        fun int(v: Long) { var n = v; while (n and -128L != 0L) { o.write((n and 127 or 128).toInt()); n = n ushr 7 }; o.write(n.toInt()) }
        fun num(tag: Int, v: Long) { int(tag * 8L); int(v) }
        fun part(tag: Int, b: ByteArray) { int(tag * 8L + 2); int(b.size.toLong()); o.write(b) }
    }
    private fun out(f: Out.() -> Unit) = Out().apply(f).o.toByteArray()
    private class F(val tags: Map<String, String>, val at: List<Pair<Int, Int>>, val id: Long = 0)

    private fun layer(name: String, fs: List<F>) = out {
        val keys = fs.flatMap { it.tags.keys }.distinct(); val values = fs.flatMap { it.tags.values }.distinct()
        part(1, name.toByteArray())
        fs.forEach { f ->
            part(2, out {
                if (f.id > 0) num(1, f.id)
                part(2, out { f.tags.forEach { (k, v) -> int(keys.indexOf(k).toLong()); int(values.indexOf(v).toLong()) } })
                num(3, if (f.at.size > 1) 2 else 1)
                part(4, out {
                    var x = 0; var y = 0
                    f.at.forEachIndexed { i, (px, py) ->
                        if (i == 0) int(9) else if (i == 1) int((f.at.size - 1) * 8L + 2)
                        listOf(px - x, py - y).forEach { d -> int(((d shl 1) xor (d shr 31)).toLong()) }
                        x = px; y = py
                    }
                })
            })
        }
        keys.forEach { part(3, it.toByteArray()) }
        values.forEach { v -> part(4, out { part(1, v.toByteArray()) }) }
        num(5, 4096); num(15, 2)
    }

    private fun tile(lines: List<F>, pois: List<F>) = out { part(3, layer("water", emptyList())); part(3, layer("transportation", lines)); part(3, layer("poi", pois)) }

    private val lat = 0.011; private val lon = 0.011
    private val here = ParkedAt.tiles(lat, lon).single()
    /** So many metres east and south of the car. */
    private fun m(x: Number, y: Number): Pair<Int, Int> {
        val (cx, cy) = ParkedAt.at(lat, lon); val unit = 4096 / 2446.0
        return ((cx - here.x) * 4096 + x.toDouble() * unit).toInt() to ((cy - here.y) * 4096 + y.toDouble() * unit).toInt()
    }
    private fun aisle(y: Int) = F(mapOf("class" to "service", "service" to "parking_aisle"), listOf(m(-30, y), m(30, y)))
    private fun street(y: Int) = F(mapOf("class" to "minor"), listOf(m(-200, y), m(200, y)))
    private fun shop(name: String, x: Int, y: Int, sub: String = "supermarket", cls: String = "grocery") =
        F(mapOf("class" to cls, "subclass" to sub, "name" to name), listOf(m(x, y)), 1230L + x)
    private fun at(vararg lines: F, pois: List<F>) = ParkedAt.shop(lat, lon, mapOf(here to tile(lines.toList(), pois)))

    @Test fun theShopOfTheCarPark() {
        val s = at(aisle(4), street(60), pois = listOf(shop("Example Market", 30, 30), shop("Far Market", 150, 0)))!!
        assertEquals("Example Market", s.name); assertEquals("supermarket", s.sub); assertEquals(1260L, s.id)
        assertEquals(lon + 30 / 111_320.0, s.lon, 0.00002); assertEquals(lat - 30 / 111_320.0, s.lat, 0.00002)
    }

    @Test fun noNameRatherThanAWrongOne() {
        val one = listOf(shop("Example Market", 30, 0))
        assertNull("no car park", at(street(60), pois = one))
        assertNull("the aisle is too far away", at(aisle(20), street(60), pois = one))
        assertNull("at the kerb, the car park is beside it", at(aisle(8), street(3), pois = one))
        assertNull("close to the street", at(aisle(1), street(10), pois = one))
        assertNull("a hardware store only speaks against a name", at(aisle(4), pois = one + shop("Example Tools", 20, 0, "doityourself", "shop")))
        assertNull("the shop is too far away", at(aisle(4), pois = listOf(shop("Example Market", 90, 0))))
        assertNull("two about as near", at(aisle(4), pois = one + shop("Other Market", -40, 0)))
        assertEquals("twice on the map is one", "Example Market", at(aisle(4), pois = one + shop("Example Market", -40, 0))?.name)
        assertEquals("the second clearly farther away", "Example Market", at(aisle(4), pois = one + shop("Other Market", -50, 0))?.name)
        assertNull("no doctors, clinics, churches, bakeries", at(aisle(4), pois = listOf(shop("A", 9, 0, "doctors"), shop("B", 9, 0, "clinic"), shop("C", 9, 0, "place_of_worship"), shop("D", 9, 0, "bakery"))))
        assertNull(at(aisle(4), pois = listOf(shop(" ", 9, 0))))
    }

    @Test fun nearTheEdgeTheNextTileCountsToo() {
        val edge = 360.0 / 16384
        assertEquals(4, ParkedAt.tiles(0.00001, edge).size)
        assertEquals(1, ParkedAt.tiles(0.011, 0.011).size)
        assertEquals(2, ParkedAt.tiles(0.011, 0.00001).size)
        assertTrue(ParkedAt.tiles(85.0, 180.0).all { it.x in 0..16383 && it.y in 0..16383 })
        // The aisle in the one, the shop in the other tile.
        val (west, east) = ParkedAt.tiles(0.011, edge)
        val y = ((ParkedAt.at(0.011, edge).second - west.y) * 4096).toInt()
        val found = ParkedAt.shop(0.011, edge, mapOf(
            west to tile(listOf(F(mapOf("service" to "parking_aisle"), listOf(4050 to y, 4096 to y))), emptyList()),
            east to tile(emptyList(), listOf(F(mapOf("subclass" to "museum", "name" to "Example Museum"), listOf(50 to y)))),
        ))
        assertEquals("Example Museum", found?.name)
    }

    @Test fun aBrokenTileIsNoShopAndNoCrash() {
        val good = tile(listOf(aisle(4), street(60)), listOf(shop("Example Market", 30, 0)))
        fun read(b: ByteArray) = ParkedAt.shop(lat, lon, mapOf(here to b))
        assertEquals("Example Market", read(good)?.name)
        assertNull(read(ByteArray(0))); assertNull(read("<html>Not found</html>".toByteArray())); assertNull(read(ByteArray(300_000) { -1 }))
        good.indices.forEach { read(good.copyOf(it)) }
        val dice = Random(7)
        repeat(20_000) { read(good.copyOf().also { b -> repeat(1 + dice.nextInt(4)) { b[dice.nextInt(b.size)] = dice.nextInt().toByte() } }) }
        // A count far beyond what follows, and a length far beyond the end.
        listOf(0x7FFFFFFAL, 0x7FFFFFFFL, 0x7FFFFFF9L).forEach { n -> read(out { part(3, out { part(1, "poi".toByteArray()); part(2, out { part(4, out { int(9); int(2); int(2); int(n) }) }) }) }) }
        assertNull(read(out { int(26); int(Long.MAX_VALUE); o.write(1) }))
    }

    @Test fun theNameStandsInPlaceOfTheStreet() {
        assertEquals("Town, Example Market", DayPlan.withShop("Town, Road 1", "Example Market"))
        assertEquals("Example Market", DayPlan.withShop("Town", "Example Market"))
        assertEquals(listOf("Road 2", "Example Market"), DayPlan.shortNames(listOf("Town, Road 2", DayPlan.withShop("Town, Road 1", "Example Market"))))
    }
}
