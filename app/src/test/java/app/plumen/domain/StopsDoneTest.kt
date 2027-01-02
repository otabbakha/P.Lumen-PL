package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.db.Charge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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

    @Test fun `left with more than planned is told as well`() = assertEquals(-8.0, none.after(charge(10.0, soc = 88.0)).short, 0.0)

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

    // ---- where the car is, and the planned level reached

    private val now = planned + 7200
    /** Parked at the first stop, seen there after planning. */
    private fun car(lat: Double = 10.005, soc: Double? = 50.0, odo: Double = 5000.0, moving: Boolean = false, seen: Long = now - 60) =
        VehicleStatus(fetchedAt = now, updatedAt = now, soc = soc, odometerKm = odo, odometerAt = now - 60, latitude = lat, longitude = 20.0, positionAt = seen, moving = moving)
    private val charging = none.copy(hold = StopsDone.Hold(soc = 15.0, stop = 0, running = true))
    private val charged = none.copy(hold = StopsDone.Hold(soc = 15.0, stop = 0), from = StopsDone.From(km = 111.0, odoKm = 5000.0, soc = 80.0, stop = 0))
    private fun StopsDone.marks(s: VehicleStatus?, opened: Int = 0, driving: Boolean = false) = marks(opened, stops, s, now, driving).let { it.here to it.next }

    @Test fun `the stop the car charges at is here, the one after it is next`() {
        assertEquals(0 to 1, charging.marks(car()))
        assertEquals("charged, not driven on", 0 to 1, charged.marks(car()))
        assertEquals("the one after was opened already", 0 to 1, charging.marks(car(), opened = 2))
        assertEquals("after the last one the destination", 2 to 3, none.copy(hold = StopsDone.Hold(stop = 2, running = true)).marks(car(12.0), opened = 2))
        for (i in 0..2) for (opened in 0..3) none.copy(hold = StopsDone.Hold(stop = i, running = true)).marks(car(), opened).let { assertEquals(i, it.first); assertTrue(it.second > i) }
    }

    @Test fun `nothing is here on the way`() {
        assertEquals(null to 0, charged.marks(car(moving = true)))
        assertEquals("a drive is under way", null to 0, charged.marks(car(), driving = true))
        assertEquals("the mileage went on", null to 0, charged.marks(car(odo = 5001.0)))
        assertEquals("without the car", null to 0, charged.marks(null))
    }

    @Test fun `parked at a stop before charging needs a new position`() {
        assertEquals(0 to 1, none.marks(car()))
        assertEquals("from before planning", null to 0, none.marks(car(seen = planned - 60)))
        assertEquals("older than the mileage", null to 0, none.marks(car(seen = now - 900)))
        assertEquals("an old report", null to 0, none.marks(car().copy(fetchedAt = now - 3600)))
        assertEquals("the ignition is on", null to 0, none.marks(car().copy(ignitionOn = true)))
        assertEquals("somewhere else", null to 0, none.marks(car(10.3)))
        val two = listOf(stops[0], stops[0].copy(lat = 10.008, km = 112.0), stops[2])
        assertEquals("the nearest open one", 1, none.with(0).marks(0, two, car(10.002), now).here)
    }

    @Test fun `with the planned level a stop leaves the lists after some minutes`() {
        assertSame(charging, charging.charging(stops, 79.0, now))
        assertSame("no level", charging, charging.charging(stops, null, now))
        val full = charging.charging(stops, 79.6, now)
        assertSame("time to unplug", full, full.shown(now + 60))
        val later = full.shown(now + StopsDone.REACHED_SEC)
        assertEquals(setOf(0), later.done)
        assertEquals("not done yet: the arrival waits for the level at departure", emptySet<Int>(), full.done)
        assertEquals("no green any more, although it stands there", null to 1, later.marks(car()))
        assertEquals("survives a restart", full, AppJson.decodeFromString(StopsDone.serializer(), AppJson.encodeToString(StopsDone.serializer(), full)))
    }

    @Test fun `charging on does not bring it back`() {
        val full = charging.charging(stops, 80.0, now)
        assertSame(full, full.charging(stops, 92.0, now + 900))
        assertSame("nor less later", full, full.charging(stops, 78.0, now + 900))
        assertEquals(setOf(0), full.charging(stops, 92.0, now + 900).shown(now + 900).done)
    }

    @Test fun `left early it goes once the car has driven on`() {
        val early = charging.charging(stops, 62.0, now)
        assertEquals(emptySet<Int>(), early.shown(now + 3600).done)
        val left = early.after(charge(10.0, soc = 62.0))
        assertEquals(setOf(0) to 18.0, left.done to left.short)
    }

    @Test fun `left with the planned level the real one counts`() {
        val full = charging.charging(stops, 80.0, now).copy(seen = setOf(0))
        val left = full.after(charge(10.0, soc = 88.0))
        assertEquals(setOf(0) to -8.0, left.done to left.short)
        assertEquals("not shown leaving again", setOf(0), left.seen)
    }

    @Test fun `brought back by hand it stays`() {
        val back = charging.charging(stops, 80.0, now).copy(seen = setOf(0)).without(0)
        assertEquals(emptySet<Int>(), back.shown(now + 3600).done)
        assertSame(back, back.charging(stops, 81.0, now + 3600))
        assertEquals("next as the first open one", null to 0, back.copy(hold = null).marks(null, opened = 2))
        assertEquals("not where the car is", 0 to 1, back.marks(car(), opened = 2))
    }

    @Test fun `the last stop stays when its level does not reach the destination`() {
        val short = stops.dropLast(1) + stops.last().copy(enough = false)
        val last = none.with(1).copy(hold = StopsDone.Hold(stop = 2, running = true))
        assertSame(last, last.charging(short, 95.0, now))
        assertEquals(setOf(0, 1, 2), last.charging(stops, 95.0, now).shown(now + 600).done)
    }

    @Test fun `a stop left out goes with the one that has charged enough`() {
        val second = StopsDone.Hold(soc = 15.0, stop = 1, running = true)
        val out = none.copy(hold = second).charging(stops, 80.0, now).shown(now + 600)
        assertEquals(setOf(0, 1), out.done)
        assertEquals("not back to the one left out", 2, out.marks(car(lat = 11.0)).second)
        val back = none.without(0).copy(hold = second).charging(stops, 80.0, now).shown(now + 600)
        assertEquals("brought back by hand it stays open", setOf(1), back.done)
    }

    @Test fun `another station for a stop forgets its level`() = assertEquals(emptyMap<Int, Long>(), charging.charging(stops, 80.0, now).before(0).reached)
}
