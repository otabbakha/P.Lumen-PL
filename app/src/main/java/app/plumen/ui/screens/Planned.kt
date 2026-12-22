package app.plumen.ui.screens

import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RoutePlanner
import app.plumen.route.TripPlan
import app.plumen.ui.Found

/** The charging stations along a route: not needed, still loading, loaded, or no server answered. */
internal enum class Stations { NOT_NEEDED, LOADING, LOADED, FAILED }

/**
 * Everything one planning run produced: the plan, all stations near the route (for other choices)
 * and the destination. The route comes first and can be used at once; the stations follow.
 */
internal data class Planned(
    val plan: TripPlan, val candidates: List<Candidate>, val input: PlanInput, val dest: Found,
    val stations: Stations, val chosen: Map<Int, Candidate> = emptyMap(),
    /** Tells this planning run from any other, also from one to the same destination. */
    val run: Any = Any(),
) {
    /** The stations have arrived: only the stops are planned, on the same road. */
    fun withStations(found: List<Candidate>) =
        copy(plan = RoutePlanner.plan(plan.road, found, input), candidates = found, stations = Stations.LOADED, chosen = emptyMap())

    companion object {
        /** The route alone. Stations are only looked for when the battery does not last to the destination. */
        fun start(road: Road, input: PlanInput, dest: Found, electric: Boolean): Planned {
            val plan = if (electric) RoutePlanner.direct(road, input) else TripPlan(road, emptyList(), road.km, road.minutes, road.minutes, input.startSoc, true)
            return Planned(plan, emptyList(), input, dest, if (plan.reachable) Stations.NOT_NEEDED else Stations.LOADING)
        }
    }
}

/** [next], unless the route was closed or another one was planned in the meantime. */
internal fun Planned?.replacedBy(next: Planned): Planned? = if (this?.run === next.run) next else this
