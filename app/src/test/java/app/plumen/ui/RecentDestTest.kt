package app.plumen.ui

import app.plumen.domain.MyPlace
import app.plumen.domain.PlaceKind
import app.plumen.ui.screens.RecentDest
import app.plumen.ui.screens.RecentStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecentDestTest {
    @get:Rule val tmp = TemporaryFolder()

    /** One thousandth of a degree north is about 111 m. */
    private fun at(name: String, lat: Double) = Found(name, "Town", lat, 10.0)
    private fun place(lat: Double) = MyPlace("w", PlaceKind.WORK, lat = lat, lon = 10.0)
    private fun plan(vararg to: Found, places: List<MyPlace> = emptyList()) = to.fold(emptyList<Found>()) { l, f -> RecentDest.add(l, f, places) }

    @Test fun newestFirstAndAtMostFive() {
        val all = (1..6).map { at("P$it", it.toDouble()) }
        assertEquals(listOf("P6", "P5", "P4", "P3", "P2"), plan(*all.toTypedArray()).map { it.name })
    }

    @Test fun theSameDestinationMovesUp() {
        // 33 m away: the same one under a new name. 111 m: another one.
        assertEquals(listOf("A2", "B"), plan(at("A", 1.0), at("B", 2.0), at("A2", 1.0003)).map { it.name })
        assertEquals(listOf("C", "A"), plan(at("A", 1.0), at("C", 1.001)).map { it.name })
    }

    @Test fun myPlacesAreLeftOut() {
        val office = place(1.0)
        assertEquals(listOf("Lunch"), plan(at("Office", 1.0002), at("Lunch", 1.001), places = listOf(office)).map { it.name })
        // Saved as a place only later.
        val before = plan(at("Office", 1.0), at("B", 2.0))
        assertEquals(listOf("B"), RecentDest.shown(before, listOf(office)).map { it.name })
        // It does not take the room of another one either.
        val six = (1..5).map { at("P$it", it.toDouble()) }.toTypedArray()
        assertEquals(listOf("N", "P5", "P4", "P3", "P2"), RecentDest.add(plan(*six), at("N", 9.0), listOf(office)).map { it.name })
    }

    @Test fun keptInAFileOfItsOwn() {
        val file = tmp.root.resolve("recent.json")
        assertTrue(RecentStore(file).load().isEmpty())
        val list = plan(at("A", 1.0), at("B", 2.0))
        RecentStore(file).save(list)
        assertEquals(list, RecentStore(file).load())
        RecentStore(file).save(emptyList())
        assertFalse(file.exists())
        file.writeText("[{")
        assertTrue(RecentStore(file).load().isEmpty())
        assertTrue(tmp.root.list()!!.isEmpty())
    }
}
