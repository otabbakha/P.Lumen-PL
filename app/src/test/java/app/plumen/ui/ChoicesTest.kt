package app.plumen.ui

import app.plumen.car.Charger
import app.plumen.car.Nearby
import app.plumen.domain.StopsDone
import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RoutePoint
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.ahead
import app.plumen.ui.screens.arrivesAt
import app.plumen.ui.screens.choicesFor
import app.plumen.ui.screens.findMeal
import app.plumen.ui.screens.known
import app.plumen.ui.screens.mealAt
import app.plumen.ui.screens.shownMin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class ChoicesTest {
    private val utc = ZoneOffset.UTC
    private val food = 1 shl Nearby.FOOD.ordinal
    private val cafe = 1 shl Nearby.CAFE.ordinal
    // 100 km/h; 50 kWh and 20 kWh/100 km: 1 % = 2.5 km
    private fun road(km: Double) = Road(listOf(RoutePoint(0.0, 0.0, 0.0), RoutePoint(0.0, 1.0, km)), km, km / 100 * 60)
    private val input = PlanInput(startSoc = 80.0, minArriveSoc = 15, maxChargeSoc = 80, capacityKwh = 50.0, consumption = 20.0, dcPrice = 0.5)
    private val liking = input.copy(preferred = setOf("Ionity"))
    private fun at(name: String, km: Double, near: Int = 0, kw: Double = 150.0, op: String = name, min: Double = 0.0) =
        Candidate(Charger(name, 0.0, 0.0, 0.0, 8, kw, true, false, op, preferred = op == "Ionity", near = near), km, 1.0, min)
    private fun time(h: Int, m: Int = 0) = LocalDateTime.of(2030, 5, 6, h, m).toEpochSecond(utc)
    private fun plan(km: Double, hour: Int, stations: List<Candidate>, with: PlanInput = input) =
        Planned.start(road(km), with, Found("Destination", "", 0.0, 1.0), true).copy(at = time(hour)).withStations(stations)
    private fun names(p: Planned) = p.plan.stops.map { it.at.charger.name }

    @Test fun theDifferenceIsThatOfTheTwoTimesShown() = runBlocking {
        val p = plan(300.0, 8, listOf(at("Now", 150.0)) + (1..5).map { at("S$it", 150.0 - it * 6, min = it * 2.4) })
        assertEquals(listOf("Now"), names(p))
        val list = p.choicesFor(0)
        assertEquals(3, list.size)
        for (c in list) {
            val after = p.withStop(0, c.at)
            assertEquals(after.shownMin - p.shownMin, c.minutes)
            assertEquals(after.plan, c.planned.plan)
        }
        assertEquals(list.map { it.minutes }, list.map { it.minutes!! }.sorted())
    }

    @Test fun twoWithFoodAndTheQuickest() = runBlocking {
        val p = plan(300.0, 8, listOf(at("Now", 150.0), at("Same", 149.0), at("Close", 148.0, min = 1.0), at("Eat A", 145.0, food, min = 6.0), at("Eat B", 146.0, cafe, min = 7.0), at("Eat C", 144.0, food, min = 9.0)))
        assertEquals(listOf("Same", "Eat A", "Eat B"), p.choicesFor(0).map { it.at.charger.name })
    }

    @Test fun preferredOnesStandFirstAndAQuickerOtherIsStillThere() = runBlocking {
        val p = plan(300.0, 8, listOf(at("Own", 150.0, op = "Ionity", min = 8.0), at("Own 2", 140.0, op = "Ionity", min = 12.0), at("Own 3", 142.0, op = "Ionity", min = 14.0), at("Other", 150.0)), liking)
        assertEquals(listOf("Own"), names(p))
        val list = p.choicesFor(0)
        assertEquals(listOf("Own 2", "Own 3", "Other"), list.map { it.at.charger.name })
        assertTrue(list.last().minutes!! < 0)
    }

    @Test fun mealTimes() {
        assertNull(mealAt(time(11, 29), utc)); assertNotNull(mealAt(time(11, 30), utc)); assertNotNull(mealAt(time(14), utc)); assertNull(mealAt(time(14, 1), utc))
        assertNull(mealAt(time(17, 29), utc)); assertNotNull(mealAt(time(20, 30), utc))
        assertEquals(mealAt(time(12), utc), mealAt(time(13), utc)); assertFalse(mealAt(time(12), utc) == mealAt(time(19), utc))
    }

    private val lunch = listOf(at("Now", 150.0), at("Eat", 146.0, food, min = 5.0))

    @Test fun offersFoodAtLunch() = runBlocking {
        // 150 km: an hour and a half.
        val p = plan(300.0, 11, lunch)
        assertEquals(time(12, 30), p.arrivesAt(0))
        val m = p.findMeal(emptySet(), utc)!!
        assertEquals(0, m.stop); assertEquals("Eat", m.choice.at.charger.name)
        assertEquals(p.withStop(0, m.choice.at).shownMin - p.shownMin, m.choice.minutes)
        // Not at another time, not twice, not at a stop that is done.
        assertNull(plan(300.0, 8, lunch).findMeal(emptySet(), utc))
        assertNull(p.copy(mealsSeen = setOf(m.key)).findMeal(emptySet(), utc))
        assertNull(p.findMeal(setOf(0), utc))
    }

    @Test fun noOfferThatIsNotWorthIt() = runBlocking {
        fun offer(vararg s: Candidate, with: PlanInput = input) = runBlocking { plan(300.0, 11, s.toList(), with).findMeal(emptySet(), utc) }
        // There is something already, the way is too long, only a café or a slow station, nothing known.
        assertNull(offer(at("Now", 150.0, food), at("Eat", 146.0, food, min = 2.0)))
        assertNull(offer(at("Now", 150.0, cafe), at("Eat", 146.0, food, min = 2.0)))
        assertNull(offer(at("Now", 150.0), at("Eat", 146.0, food, min = 12.0)))
        assertNull(offer(at("Now", 150.0), at("Café", 146.0, cafe, min = 5.0)))
        assertNull(offer(at("Now", 150.0), at("Slow", 146.0, food, kw = 50.0)))
        assertNull(offer(at("Now", 150.0), at("Other", 146.0)))
        // Never away from the preferred networks.
        assertNull(offer(at("Own", 150.0, op = "Ionity"), at("Eat", 146.0, food, min = 5.0), with = liking))
        assertEquals("Own 2", offer(at("Own", 150.0, op = "Ionity"), at("Own 2", 146.0, food, op = "Ionity", min = 5.0), with = liking)!!.choice.at.charger.name)
    }

    /** At the first stop the car charges while the second falls into lunch, by the clock and not by the plan. */
    @Test fun whileChargingTheRealTimeCounts() = runBlocking {
        val stations = listOf(at("First", 150.0), at("Now", 300.0), at("Eat", 298.0, food, min = 3.0))
        val p = plan(440.0, 6, stations).let { q -> q.withStop(1, stations[1]) }
        assertEquals(listOf("First", "Now"), names(p))
        val first = p.plan.stops[0]; val end = p.arrivesAt(0) + first.chargeMin * 60
        fun hold(running: Boolean = true) = StopsDone(p.at, hold = StopsDone.Hold(20.0, 0, running))
        // As planned it goes on when it is full enough; half full at that time it is late.
        assertEquals(setOf(0) to 0L, p.ahead(hold(), first.departSoc, end))
        val (done, late) = p.ahead(hold(), (first.arriveSoc + first.departSoc) / 2, end)
        assertEquals(setOf(0), done); assertTrue("$late", late in 60..first.chargeMin * 60L)
        assertEquals(-600L, p.ahead(hold(), 100.0, end - 600).second)
        // Not charging, or not at a stop of the plan: the times of the plan.
        assertEquals(emptySet<Int>() to 0L, p.ahead(hold(running = false), 50.0, end + 9999))
        assertEquals(emptySet<Int>() to 0L, p.ahead(StopsDone(p.at, hold = StopsDone.Hold(20.0, null, true)), 50.0, end + 9999))
        // Planned for the morning, no meal; three hours late it is one.
        assertNull(p.findMeal(setOf(0), utc))
        val (d, l) = p.ahead(hold(), first.departSoc, end + 3 * 3600)
        val m = p.findMeal(d, utc, l)!!
        assertEquals(1, m.stop); assertEquals("Eat", m.choice.at.charger.name)
        assertNull("that lunch was asked about", p.copy(mealsSeen = setOf(m.key)).findMeal(d, utc, l))
    }

    @Test fun undoIsExactlyThePlanFromBefore() = runBlocking {
        val p = plan(440.0, 11, lunch + listOf(at("C", 300.0), at("D", 290.0))).let { it.withStop(1, it.candidates.last()) }
        val m = p.findMeal(emptySet(), utc)!!
        val changed = p.withStop(m.stop, m.choice.at).copy(undo = app.plumen.ui.screens.Undo(m.stop, m.key, p))
        assertEquals("Eat", names(changed).first())
        assertNull(changed.findMeal(emptySet(), utc))
        val back = changed.undo!!.before
        assertEquals(p.plan, back.plan); assertEquals(p.chosen, back.chosen); assertEquals("D", names(back)[1])
        // Another change by hand is no longer undone.
        assertNull(changed.withStop(0, p.plan.stops[0].at).undo)
    }

    @Test fun dinnerIsOfferedAfterLunchWasChanged() = runBlocking {
        // Lunch after 150 km at 12:30, dinner at about 18:00.
        val km = listOf(300.0, 450.0, 600.0)
        val p = plan(740.0, 11, lunch + km.map { at("S$it", it) } + at("Dinner", 598.0, food, min = 4.0))
        val m = p.findMeal(emptySet(), utc)!!
        assertEquals(0, m.stop)
        val changed = p.withStop(0, m.choice.at).copy(undo = app.plumen.ui.screens.Undo(0, m.key, p))
        val dinner = changed.findMeal(setOf(0), utc)!!
        assertTrue(dinner.key != m.key)
        assertEquals("Dinner", dinner.choice.at.charger.name)
        assertTrue(dinner.stop > 0)
    }

    @Test fun theRealWayIsAskedForBeforeMinutesAreShown() = runBlocking {
        val unknown = at("Eat", 146.0, food).copy(roadMin = null)
        val p = plan(300.0, 11, listOf(at("Now", 150.0), unknown))
        var asked = 0
        val (after, found) = p.known({ _, l -> asked++; l.map { it.copy(roadMin = 4.0, detourKm = 2.0) } }, { choicesFor(0) }) { it }
        assertEquals(1, asked)
        assertEquals(4.0, found.single().at.roadMin!!, 0.0)
        assertEquals(found.single().minutes, after.withStop(0, found.single().at).shownMin - p.shownMin)
        assertEquals(p.plan, after.plan)
        // Too far after all: no offer. Without an answer the estimate stays.
        assertNull(p.known({ _, l -> l.map { it.copy(roadMin = 30.0) } }, { findMeal(emptySet(), utc) }) { listOfNotNull(it?.choice) }.second)
        assertNotNull(p.known({ _, _ -> null }, { findMeal(emptySet(), utc) }) { listOfNotNull(it?.choice) }.second)
    }

    @Test fun aRouteSavedBeforeStillLoads() {
        val p = plan(300.0, 11, lunch).copy(mealsSeen = setOf(5L))
        val json = app.plumen.core.AppJson.encodeToString(Planned.serializer(), p)
        assertEquals(setOf(5L), app.plumen.core.AppJson.decodeFromString(Planned.serializer(), json).mealsSeen)
        val old = json.replace(Regex(",?\"mealsSeen\":\\[[^]]*]"), "")
        assertFalse("mealsSeen" in old)
        assertEquals(emptySet<Long>(), app.plumen.core.AppJson.decodeFromString(Planned.serializer(), old).mealsSeen)
    }
}
