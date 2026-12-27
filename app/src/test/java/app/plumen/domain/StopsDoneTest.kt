package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.db.Charge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class StopsDoneTest {
    private val planned = 1_000_000L
    /** Three stops on a straight road to the north, about 111 km apart. */
    private val stops = List(3) { StopsDone.Place(10.0 + it, 20.0, 111.0 * (it + 1), departSoc = 80.0) }
    private val none = StopsDone(planned)

    private fun charge(lat: Double, soc: Double? = 80.0, odo: Double? = 5000.0, start: Long = planned + 3600) =
        Charge(vehicleId = "v", startTs = start, socStart = 15.0, socEnd = soc, odometerKm = odo, latitude = lat, longitude = 20.0)

    private fun StopsDone.after(c: Charge?, odo: Double? = 5003.0, driven: Double? = null) = follow(stops, listOfNotNull(c), odo, driven)

    @Test fun `done once the car charged there and has gone on`() {
        assertSame(none, none.after(charge(10.005), odo = 5001.0))
        val left = none.after(charge(10.005))
        assertEquals(setOf(0), left.done)
        assertEquals(1, left.firstOpen(3))
        assertEquals(0.0, left.short, 0.0)
        assertEquals("the same news changes nothing", left, left.after(charge(10.005)))
    }

    @Test fun `left early is told by how much`() = assertEquals(18.0, none.after(charge(10.0, soc = 62.0)).short, 0.0)

    @Test fun `left with more than planned does not promise more`() = assertEquals(0.0, none.after(charge(10.0, soc = 88.0)).short, 0.0)

    @Test fun `a later stop takes the ones before it along`() = assertEquals(setOf(0, 1), none.after(charge(11.0)).done)

    @Test fun `another station counts only once the stop is passed`() {
        assertSame(none, none.after(charge(10.2)))
        assertSame(none, none.after(charge(10.2), driven = 111.5))
        assertEquals(setOf(0), none.after(charge(10.2), driven = 133.0).done)
    }

    @Test fun `driven past without charging there says nothing about the level`() {
        assertEquals(true, none.after(null, driven = 114.0).unknown)
        assertEquals("charged elsewhere", true, none.after(charge(10.2), driven = 133.0).unknown)
        assertEquals("charged there, the mileage comes later", 18.0 to false, none.after(charge(10.0, soc = 62.0, odo = null), driven = 114.0).let { it.short to it.unknown })
        assertEquals("the level at the end is missing", true, none.after(charge(10.0, soc = null)).unknown)
        val on = none.after(null, driven = 114.0).after(charge(11.0, soc = 70.0))
        assertEquals("charged at the next one", 10.0 to false, on.short to on.unknown)
        assertEquals(false, none.after(null, driven = 114.0).without(0).unknown)
    }

    @Test fun `without a place, a mileage or a charge since planning nothing is done`() {
        assertSame(none, none.after(null))
        assertSame(none, none.after(charge(10.0).copy(latitude = null)))
        assertSame(none, none.after(charge(10.0), odo = null))
        assertSame(none, none.after(charge(10.0, odo = null)))
        assertSame(none, none.after(charge(10.0, start = planned - 60)))
    }

    @Test fun `taken back by hand stays open`() {
        val back = none.after(charge(10.0)).copy(seen = setOf(0)).without(0)
        assertEquals(emptySet<Int>(), back.done)
        assertEquals(emptySet<Int>(), back.seen)
        assertSame(back, back.after(charge(10.0), driven = 200.0))
        assertEquals("the next one does not take it along", setOf(1), back.after(charge(11.0)).done)
        assertEquals("by hand it can be done again", setOf(0), back.with(0).done)
    }

    @Test fun `the next place to open jumps to the first open stop until one is opened`() {
        assertEquals(1, none.next(1, 3))
        val done = none.with(1)
        assertEquals(2, done.next(1, 3))
        assertEquals(2, done.copy(moved = false).next(1, 3))
        assertEquals("sent ahead by the user", 3, done.copy(moved = false).next(3, 3))
        assertEquals("the destination is left", 3, done.with(2).next(2, 3))
    }

    @Test fun `another station for a stop starts afresh from there`() {
        val done = none.with(1).copy(seen = setOf(0, 1)).before(1)
        assertEquals(setOf(0), done.done)
        assertEquals(setOf(0), done.seen)
    }

    @Test fun `survives a restart`() {
        val done = none.with(1, 4.0).without(0)
        assertEquals(done, AppJson.decodeFromString(StopsDone.serializer(), AppJson.encodeToString(StopsDone.serializer(), done)))
    }
}
