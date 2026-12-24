package app.plumen.ui.screens

import app.plumen.route.Candidate
import app.plumen.route.Influence
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RoutePlanner
import app.plumen.route.TripPlan
import app.plumen.ui.Found
import kotlin.math.roundToInt

/** The charging stations along a route: not needed, still loading, loaded, or no server answered. */
internal enum class Stations { NOT_NEEDED, LOADING, LOADED, FAILED }

/** Hills and weather in a plan: asked for without an answer, or counted in with this [Influence]. */
internal sealed interface Conditions {
    data object Missing : Conditions
    data class Counted(val influence: Influence) : Conditions
}

/** The line below the arrival level: by how much and why, or null when it makes less than 2 % of the battery. */
internal data class ConditionsLine(val percent: Int, val more: Boolean, val ofUse: Boolean, val reasons: List<Influence.Reason>, val tempC: Double)

/**
 * Everything one planning run produced: the plan, all stations near the route (for other choices)
 * and the destination. The route comes first and can be used at once; the stations follow.
 */
internal data class Planned(
    val plan: TripPlan, val candidates: List<Candidate>, val input: PlanInput, val dest: Found,
    val stations: Stations, val chosen: Map<Int, Candidate> = emptyMap(),
    val conditions: Conditions? = null,
    /** Tells this planning run from any other, also from one to the same destination. */
    val run: Any = Any(),
) {
    /** The stations have arrived: only the stops are planned, on the same road. */
    fun withStations(found: List<Candidate>) =
        copy(plan = RoutePlanner.plan(plan.road, found, input), candidates = found, stations = Stations.LOADED, chosen = emptyMap())

    /**
     * Without a stop: how much more or less is in the battery on arrival. With stops the level on arrival
     * depends on the charging, so there it is how much more or less the car uses.
     */
    val conditionsLine: ConditionsLine? get() {
        val i = (conditions as? Conditions.Counted)?.influence ?: return null
        val points = i.extra / input.capacityKwh.coerceAtLeast(10.0) * 100
        if (kotlin.math.abs(points) < 2 || i.reasons.isEmpty()) return null
        val stops = plan.stops.isNotEmpty()
        val percent = kotlin.math.abs(if (stops) i.extra / i.base * 100 else points).roundToInt()
        return ConditionsLine(percent, more = if (stops) i.extra > 0 else i.extra < 0, ofUse = stops, i.reasons, i.tempC)
    }

    companion object {
        /** The route alone. Stations are only looked for when the battery does not last to the destination. */
        fun start(road: Road, input: PlanInput, dest: Found, electric: Boolean, conditions: Conditions? = null): Planned {
            val plan = if (electric) RoutePlanner.direct(road, input) else TripPlan(road, emptyList(), road.km, road.minutes, road.minutes, input.startSoc, true)
            return Planned(plan, emptyList(), input, dest, if (plan.reachable) Stations.NOT_NEEDED else Stations.LOADING, conditions = conditions)
        }
    }
}

/** [next], unless the route was closed or another one was planned in the meantime. */
internal fun Planned?.replacedBy(next: Planned): Planned? = if (this?.run === next.run) next else this
