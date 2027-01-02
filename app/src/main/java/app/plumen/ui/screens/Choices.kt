package app.plumen.ui.screens

import app.plumen.car.Nearby
import app.plumen.route.Candidate
import app.plumen.route.Detours
import app.plumen.route.Road
import app.plumen.route.RoutePlanner
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Another station for a stop, with the whole rest of the trip planned anew ([planned]). [minutes]: so much longer the
 * trip takes, as the two times on the screen differ, less than 0 when it is quicker; null when there is nothing to compare with.
 */
internal data class Choice(val at: Candidate, val minutes: Int?, val planned: Planned)

/** A stop at a time to eat with nothing there, and the [choice] that has something. [key]: which lunch or dinner it is. */
internal data class Meal(val stop: Int, val key: Long, val choice: Choice)

/** What to go back to after another station was taken for something to eat. */
internal data class Undo(val stop: Int, val key: Long, val before: Planned)

private const val MOST_CHOICES = 3
/** So much longer a trip may take for something to eat (minutes). */
private const val MEAL_MIN = 10
/** The real way to the stations is asked for at most so often. */
private const val ASKS = 3
/** When people eat (minutes of the day): lunch and dinner. */
private val LUNCH = 11 * 60 + 30..14 * 60
private val DINNER = 17 * 60 + 30..20 * 60 + 30

/** The time of the whole trip as the screen shows it, in minutes. */
internal val Planned.shownMin: Int get() = ((plan.totalMin * 60).toLong() / 60.0).roundToInt()

private fun Candidate.has(vararg what: Nearby) = charger.nearby().any { it in what }

/** When the car gets to the stop [index] (seconds), as planned. */
internal fun Planned.arrivesAt(index: Int): Long {
    val stop = plan.stops[index].at
    val drive = plan.road.minutes * stop.alongKm / plan.road.km.coerceAtLeast(1.0) + stop.detourMin / 2
    return at + ((drive + plan.stops.take(index).sumOf { it.at.detourMin + it.chargeMin }) * 60).toLong()
}

/** Which meal it is at [sec], a number for each lunch and each dinner; null at any other time. */
internal fun mealAt(sec: Long, zone: ZoneId): Long? {
    val t = Instant.ofEpochSecond(sec).atZone(zone)
    val part = when (t.hour * 60 + t.minute) { in LUNCH -> 0; in DINNER -> 1; else -> return null }
    return t.toLocalDate().toEpochDay() * 2 + part
}

/** All of [stations] at the stop [index], each planned to the end, the quickest first; those that do not get there are left out. */
private suspend fun Planned.tried(index: Int, stations: List<Candidate>): List<Choice> = coroutineScope {
    stations.map { c -> async { withStop(index, c).let { Choice(c, if (plan.reachable && it.plan.reachable) it.shownMin - shownMin else null, it) } } }.awaitAll()
        .filter { it.planned.plan.stops.getOrNull(index)?.at == it.at && (it.minutes != null || !plan.reachable) }
        .sortedBy { it.minutes ?: 0 }
}

/**
 * At most three other stations for the stop [index]: up to two with something to eat, the preferred networks first,
 * and the quickest of the others whatever its network. In the list the preferred ones stand first, then the quicker ones.
 */
internal suspend fun Planned.choicesFor(index: Int): List<Choice> {
    val all = tried(index, RoutePlanner.instead(plan.road, candidates, input, plan.stops.take(index), plan.stops[index].at)).sortedBy { !it.at.charger.preferred }
    val food = all.filter { it.at.has(Nearby.FOOD, Nearby.CAFE) }.take(MOST_CHOICES - 1)
    val some = food + (all - food.toSet()).take(MOST_CHOICES - 1 - food.size)
    val quickest = (all - some.toSet()).minByOrNull { it.minutes ?: 0 }
    return all.filter { it in some || it == quickest }
}

/**
 * The first stop at a time to eat where there is nothing, and the quickest station with food instead: a fast one, at most
 * [MEAL_MIN] longer for the whole trip, without another stop more and never away from the preferred networks. Nothing for a
 * meal in [Planned.mealsSeen], for one that another stop has food for, or for stops that are [done].
 */
internal suspend fun Planned.findMeal(done: Set<Int>, zone: ZoneId): Meal? {
    if (stations != Stations.LOADED || !plan.reachable) return null
    fun foreign(p: Planned) = if (input.preferred.isEmpty()) 0 else p.plan.stops.count { !it.at.charger.preferred }
    val meals = plan.stops.indices.groupBy { mealAt(arrivesAt(it), zone) }
    for ((key, stops) in meals) {
        if (key == null || key in mealsSeen || stops.any { plan.stops[it].at.has(Nearby.FOOD, Nearby.CAFE) }) continue
        for (i in stops) {
            if (i in done) continue
            val now = plan.stops[i].at
            val fits = RoutePlanner.instead(plan.road, candidates, input, plan.stops.take(i), now)
                .filter { it.has(Nearby.FOOD) && (it.charger.maxKw ?: 0.0) >= RoutePlanner.FAST_KW && (it.charger.preferred || !now.charger.preferred) }
            val best = tried(i, fits).firstOrNull { it.minutes!! <= MEAL_MIN && it.planned.plan.stops.size <= plan.stops.size && foreign(it.planned) <= foreign(this) } ?: continue
            return Meal(i, key, best)
        }
    }
    return null
}

/**
 * What [find] finds, with the real extra way to every stop that would be shown: asked for with [ask] and found again
 * until it is known, a few times at most. Also this plan with the stations as they are known now. Without an answer it stays with the estimate.
 */
internal suspend fun <T> Planned.known(ask: suspend (Road, List<Candidate>) -> List<Candidate>?, find: suspend Planned.() -> T, shown: (T) -> List<Choice>): Pair<Planned, T> {
    var p = this
    var found = p.find()
    // The stops of this plan stay as they are.
    val own = plan.stops.map { it.at.charger }.toSet()
    repeat(ASKS) {
        val open = shown(found).flatMap { c -> c.planned.plan.stops.map { it.at } }.filter { it.roadMin == null && it.charger !in own }.distinct().take(Detours.MOST)
        if (open.isEmpty()) return p to found
        val real = (ask(plan.road, open) ?: return p to found).associateBy { it.charger }
        if (real.isEmpty()) return p to found
        p = p.copy(candidates = p.candidates.map { c -> if (c.roadMin == null && c.charger !in own) real[c.charger] ?: c else c })
        found = p.find()
    }
    return p to found
}
