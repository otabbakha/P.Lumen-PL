package app.plumen.ui.screens

import app.plumen.route.Candidate
import app.plumen.route.Detours
import app.plumen.route.Influence
import app.plumen.route.PlanInput
import app.plumen.route.Road
import app.plumen.route.RoutePlanner
import app.plumen.route.TripPlan
import app.plumen.ui.Found
import kotlin.math.roundToInt

/** The charging stations along a route: not needed, still loading, loaded, or no server answered. */
@kotlinx.serialization.Serializable
internal enum class Stations { NOT_NEEDED, LOADING, LOADED, FAILED }

/** Hills and weather in a plan: asked for without an answer, or counted in with this [Influence]. */
@kotlinx.serialization.Serializable
internal sealed interface Conditions {
    @kotlinx.serialization.Serializable
    data object Missing : Conditions
    @kotlinx.serialization.Serializable
    data class Counted(val influence: Influence) : Conditions
}

/** The line below the arrival level: by how much and why, or null when it makes less than 2 % of the battery. */
internal data class ConditionsLine(val percent: Int, val more: Boolean, val ofUse: Boolean, val reasons: List<Influence.Reason>, val tempC: Double)

/**
 * What the trip costs, roughly: charging on the way at the DC price of the settings plus what is taken out
 * of the battery at the price at home. Full units from 10 on; the parts always add up to [total].
 */
internal data class RouteCost(val total: Double, val stops: Double, val battery: Double) {
    val digits: Int get() = if (total >= 10) 0 else 2

    companion object {
        fun of(stops: Double, battery: Double): RouteCost {
            val sum = stops + battery.coerceAtLeast(0.0)
            // Decided on the rounded sum, so 9.996 is "10", not "10.00".
            val unit = if (Math.round(sum * 100) >= 1000) 1.0 else 100.0
            val total = Math.round(sum * unit)
            val part = Math.round(stops * unit)
            return RouteCost(total / unit, part / unit, (total - part) / unit)
        }
    }
}

/**
 * Everything one planning run produced: the plan, all stations near the route (for other choices)
 * and the destination. The route comes first and can be used at once; the stations follow.
 */
@kotlinx.serialization.Serializable
internal data class Planned(
    val plan: TripPlan, val candidates: List<Candidate>, val input: PlanInput, val dest: Found,
    val stations: Stations, val chosen: Map<Int, Candidate> = emptyMap(),
    val conditions: Conditions? = null,
    /** The place to open next in a navigation app that takes one at a time: a stop, or their number for the destination. */
    val next: Int = 0,
    /** When it was planned. */
    val at: Long = System.currentTimeMillis() / 1000,
    /** The meals (see [mealAt]) nobody has to be asked about any more. */
    val mealsSeen: Set<Long> = emptySet(),
    /** Set right after a station with something to eat was taken. */
    @kotlinx.serialization.Transient val undo: Undo? = null,
    /** Tells this planning run from any other, also from one to the same destination. */
    @kotlinx.serialization.Transient val run: Any = Any(),
) {
    /** The stations have arrived: only the stops are planned, on the same road. */
    fun withStations(found: List<Candidate>) =
        copy(plan = RoutePlanner.plan(plan.road, found, input), candidates = found, stations = Stations.LOADED, chosen = emptyMap())

    /** [pick] for the stop [index]: the stops before it stay as they are shown, the rest is planned again. */
    fun withStop(index: Int, pick: Candidate): Planned {
        val chosen = plan.stops.take(index).mapIndexed { i, s -> i to s.at }.toMap() + (index to pick)
        return copy(plan = RoutePlanner.plan(plan.road, candidates, input, chosen), chosen = chosen, next = minOf(next, index), undo = null)
    }

    /**
     * The plan with the real extra way to its stops instead of the one worked out from the distance to the road.
     * [ask] is asked for the stops and what could take their place. When that leads to other stops, those are
     * asked for as well, [CHECKS] times at most. Without an answer the plan stays as it is.
     */
    suspend fun checked(ask: suspend (Road, List<Candidate>) -> List<Candidate>?): Planned {
        var p = this
        repeat(CHECKS) {
            if (p.plan.stops.all { it.at.roadMin != null }) return p
            val open = RoutePlanner.toAsk(p.plan.road, p.candidates, input, p.chosen, Detours.MOST)
            val real = (ask(p.plan.road, open) ?: return p).associateBy { it.charger }
            fun known(c: Candidate) = if (c.roadMin == null) real[c.charger] ?: c else c
            val stations = p.candidates.map(::known)
            val chosen = p.chosen.mapValues { known(it.value) }
            p = p.copy(plan = RoutePlanner.plan(p.plan.road, stations, input, chosen), candidates = stations, chosen = chosen)
        }
        return p
    }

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

    /**
     * How far along the route the last stop at a preferred network is, when after it there are only others (km).
     * Null when all stops are of one kind, or when the preferred ones come back after another.
     */
    val ownNetworksKm: Double? get() {
        val own = plan.stops.takeWhile { it.at.charger.preferred }
        val rest = plan.stops.drop(own.size)
        return own.lastOrNull()?.at?.alongKm?.takeIf { rest.isNotEmpty() && rest.none { it.at.charger.preferred } }
    }

    /** The charging stops as [app.plumen.domain.StopsDone] needs them. */
    fun places() = plan.stops.zip(targets()) { s, t -> app.plumen.domain.StopsDone.Place(t.lat, t.lon, s.at.alongKm, s.departSoc, t.enough) }

    /** The charging stops with the level to go on with. When the plan does not get to the destination, the last level is not enough. */
    fun targets() = plan.stops.mapIndexed { i, s ->
        val last = i == plan.stops.lastIndex
        app.plumen.domain.ChargeTarget.PlannedStop(s.at.charger.lat, s.at.charger.lon, s.departSoc, last, enough = !last || plan.reachable)
    }

    /** Null while the stations are missing or when the destination is out of reach: never half a price. */
    val cost: RouteCost? get() {
        val home = input.homePrice ?: return null
        if (stations == Stations.LOADING || stations == Stations.FAILED || !plan.reachable) return null
        return RouteCost.of(plan.stops.sumOf { it.cost }, (input.startSoc - plan.arriveSoc) / 100 * input.capacityKwh.coerceAtLeast(10.0) * home)
    }

    companion object {
        /** So often the way to the stops is asked for after planning them. */
        private const val CHECKS = 3

        /** The route alone. Stations are only looked for when the battery does not last to the destination. */
        fun start(road: Road, input: PlanInput, dest: Found, electric: Boolean, conditions: Conditions? = null): Planned {
            val plan = if (electric) RoutePlanner.direct(road, input) else TripPlan(road, emptyList(), road.km, road.minutes, road.minutes, input.startSoc, true)
            return Planned(plan, emptyList(), input, dest, if (plan.reachable) Stations.NOT_NEEDED else Stations.LOADING, conditions = conditions)
        }
    }
}

/** [next], unless the route was closed or another one was planned in the meantime. */
internal fun Planned?.replacedBy(next: Planned): Planned? = if (this?.run === next.run) next else this

/** The planned route on this phone, to come back to after charging even when Android has closed the app. */
@kotlinx.serialization.Serializable
internal data class SavedRoute(val at: Long, val vehicleId: String, val planned: Planned) {
    companion object {
        const val KEEP_SEC = 86_400L
    }
}

/** One file outside of backups, kept for a day. Too long for the database, where a row has a size limit. */
internal class RouteStore(private val file: java.io.File) {
    constructor(ctx: android.content.Context) : this(java.io.File(ctx.noBackupFilesDir, "route.json"))

    /** The saved route of this car, or null; an old or unreadable one is deleted. */
    fun load(vehicleId: String, now: Long): SavedRoute? {
        if (!file.exists()) return null
        val saved = runCatching { app.plumen.core.AppJson.decodeFromString(SavedRoute.serializer(), file.readText()) }.getOrNull()
        if (saved == null || now - saved.at !in 0..SavedRoute.KEEP_SEC) { clear(); return null }
        return saved.takeIf { it.vehicleId == vehicleId }?.let { it.copy(planned = it.planned.copy(at = it.at)) }
    }

    @Synchronized fun save(route: SavedRoute) {
        val part = java.io.File(file.path + ".part")
        part.writeText(app.plumen.core.AppJson.encodeToString(SavedRoute.serializer(), route))
        // The day counts from the planning, also after a stop was opened.
        part.setLastModified(route.at * 1000)
        if (!part.renameTo(file)) part.delete()
    }

    @Synchronized fun clear() { file.delete(); java.io.File(file.path + ".part").delete() }

    /** Also when the map is not opened again. */
    fun expire(nowMs: Long) { if (file.exists() && nowMs - file.lastModified() > SavedRoute.KEEP_SEC * 1000) clear() }
}
