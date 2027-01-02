package app.plumen.navi

import android.content.Context
import android.os.SystemClock
import app.plumen.PLumenApp
import app.plumen.car.Chargers
import app.plumen.api.Http
import app.plumen.domain.Pricing
import app.plumen.domain.StopsDone
import app.plumen.domain.VehicleStatus
import app.plumen.route.Routing
import app.plumen.ui.screens.Planned
import app.plumen.ui.screens.RouteStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where to, with the charging stops still ahead. [cost]: what the whole trip costs, roughly. */
internal data class Goal(val name: String, val lat: Double, val lon: Double, val stops: List<NaviStop> = emptyList(), val cost: Double? = null)

/** Everything the map and the car display show. */
internal data class NaviState(
    val goal: Goal? = null,
    val route: NaviRoute? = null,
    /** The last position, on the road when the car is on it. */
    val spot: Spot? = null,
    val fix: Fix? = null,
    val progress: Progress? = null,
    /** No position for a while: a tunnel, or no GPS at all. The last one stays where it was. */
    val noGps: Boolean = true,
    /** A route is being looked for. */
    val asking: Boolean = false,
    val failed: Boolean = false,
    val arrived: Boolean = false,
    /** The drive is only played. */
    val played: Boolean = false,
    /** What the car said last: level (%) and range (km). */
    val level: Double? = null, val rangeKm: Double? = null, val charging: Boolean = false,
    /** Levels (%) on arrival at the next charging stop, or at the destination when there is none before it. */
    val arrival: Double? = null,
    /** The speed limit here (km/h), only where it is certain. */
    val limit: Int? = null,
) {
    val driving get() = goal != null && route != null && !arrived
}

/**
 * The navigation itself, one for the whole app: the car display and the phone show the same. All of it happens on the main thread;
 * only the route comes from the service, which gets the start, the charging stops and the destination.
 */
internal class Navigator private constructor(private val app: PLumenApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(NaviState())
    val state: StateFlow<NaviState> = _state.asStateFlow()

    private val position = PhonePosition(app, ::onFix)
    private var following: Following? = null
    private var limits = Limits()
    private var limitJob: Job? = null
    private var limitAt = 0L
    private var again = Again()
    private var job: Job? = null
    private var play: Job? = null
    private var users = 0
    private var per100: Double? = null
    private var packKwh: Double? = null
    /** Where the car was when it said its level. */
    private var levelKm = 0.0
    private var stopsDone = 0
    /** The car has stopped at the next charging stop and is still there. */
    private var stood = false

    init {
        scope.launch { app.repository.status.collect { s -> if (s != null) onCar(s) } }
        scope.launch {
            while (true) {
                delay(1000)
                val s = _state.value
                val old = s.fix?.let { now() - it.at > SILENT_MS } ?: true
                if (old != s.noGps && play == null) _state.value = s.copy(noGps = old)
            }
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    /** Somebody shows the map: the position is needed. */
    fun show() { users++; locate() }
    fun hide() { users--; locate() }

    /** Also after the permission was given. */
    fun locate() { if (play == null && (users > 0 || _state.value.driving)) position.start() else position.stop() }

    private suspend fun onCar(s: VehicleStatus) {
        val use = withContext(Dispatchers.IO) { runCatching { app.repository.evaluation().use(s.outsideTemp, System.currentTimeMillis() / 1000) }.getOrNull() }
        per100 = use?.per100
        packKwh = use?.packKwh ?: app.repository.capacityKwh
        val range = withContext(Dispatchers.IO) { runCatching { app.repository.rangeKm(s) }.getOrNull() }
        val n = _state.value
        // The same level again says nothing new about the way since then.
        if (s.soc != n.level) levelKm = n.spot?.km ?: levelKm
        _state.value = n.copy(level = s.soc, rangeKm = range, charging = s.charging).let { it.copy(arrival = arrival(it)) }
    }

    private fun arrival(s: NaviState): Double? {
        val p = s.progress ?: return null
        val km = s.spot?.km ?: return null
        return levelAt(s.level, minOf(levelKm, km), km + p.goalKm, packKwh, per100)
    }

    /** To [goal] from where the phone is. [played]: nobody drives, the way is only shown as if, from [from] on. */
    fun start(goal: Goal, played: Pair<Double, Double>? = null) {
        end()
        again = Again()
        stopsDone = 0; stood = false
        _state.value = _state.value.copy(goal = goal, route = null, progress = null, asking = true, failed = false, arrived = false, played = played != null)
        job = scope.launch {
            // At the start the GPS may still be looking.
            var tries = 0
            while (played == null && _state.value.fix == null && tries++ < WAIT_SEC) delay(1000)
            val at = played ?: _state.value.fix?.let { it.lat to it.lon }
            if (at == null) { _state.value = _state.value.copy(asking = false, failed = true); return@launch }
            ask(goal, at, null)
            if (played != null) _state.value.route?.let { play(it) }
        }
        locate()
    }

    private suspend fun ask(goal: Goal, from: Pair<Double, Double>, toward: Double?) {
        again.asked(now())
        _state.value = _state.value.copy(asking = true)
        val stops = goal.stops.drop(stopsDone)
        val body = Routing.turns(listOf(from) + stops.map { it.lat to it.lon } + (goal.lat to goal.lon), toward)
        val route = withContext(Dispatchers.Default) { body?.let { NaviRoute.parse(it, stops, goal.name, goal.lat, goal.lon) } }
        // Ended, or another destination in the meantime.
        if (_state.value.goal !== goal) return
        if (route == null) { _state.value = _state.value.copy(asking = false, failed = true); return }
        following = Following(route.points)
        limits = Limits()
        levelKm = 0.0
        // The stops of the new route are only the open ones.
        val price = Pricing.typical(app.repository.settings.value)
        val open = goal.copy(stops = route.stops, cost = goal.cost ?: per100?.takeIf { goal.stops.isEmpty() && price > 0 }?.let { route.km * it / 100 * price })
        stopsDone = 0
        _state.value = _state.value.copy(goal = open, route = route, asking = false, failed = false, progress = route.progress(0.0, 0))
        _state.value.fix?.let(::onFix)
    }

    private fun onFix(f: Fix) {
        val s = _state.value
        val route = s.route
        val road = following
        if (route == null || road == null || s.goal == null) {
            // Nothing came at the start, for example without a network: once more after a while.
            if (s.goal != null && s.failed && job?.isActive != true && again.may(now())) job = scope.launch { ask(s.goal, f.lat to f.lon, null) }
            val toward = f.toward?.takeIf { (f.speed ?: 0.0) > 1.5 } ?: s.spot?.toward ?: 0.0
            _state.value = s.copy(fix = f, spot = Spot(f.lat, f.lon, toward, null), noGps = false)
            return
        }
        val spot = road.next(f)
        val km = spot.km
        // A charging stop lies beside the road: who has stood there and drives on is done with it, also when not back on the road yet.
        val stop = route.stops.getOrNull(stopsDone)
        val off = stop?.let { Chargers.distanceKm(f.lat, f.lon, it.lat, it.lon) }
        if (off != null && off < STOP_KM && ((f.speed ?: 0.0) < 1 || s.charging)) stood = true
        if (stood && (off == null || off > STOP_KM)) { stood = false; if (off != null) stopsDone++ }
        // Or passed by without one.
        if (km != null) while (stopsDone < route.stops.size && km > route.stops[stopsDone].km + GONE_KM) stopsDone++
        val p = if (km != null) route.progress(km, stopsDone) else s.progress
        val there = p?.arrived == true
        _state.value = s.copy(fix = f, spot = spot, noGps = false, progress = p, arrived = s.arrived || there, limit = km?.takeIf { !spot.lost }?.let { limits.at(route, it, java.time.LocalTime.now()) }).let { it.copy(arrival = arrival(it)) }
        if (there) { locate(); return }
        if (km != null) askLimits(route, km)
        val goal = s.goal
        if (spot.lost && !stood && !s.arrived && job?.isActive != true && play == null && again.may(now())) job = scope.launch { ask(goal, f.lat to f.lon, f.toward) }
    }

    /** The speed limits of the next kilometres, a piece at a time. */
    private fun askLimits(route: NaviRoute, km: Double) {
        if (limitJob?.isActive == true || now() < limitAt) return
        val of = limits
        val nodes = of.missing(route, km).ifEmpty { return }
        limitAt = now() + LIMIT_MS
        limitJob = scope.launch {
            val body = withContext(Dispatchers.IO) { runCatching { Chargers(Http.client, app.repository.chargerFiles).query(Limits.question(nodes)) }.onFailure { android.util.Log.i("navi", "limits: $it") }.getOrNull() }
            android.util.Log.i("navi", "limits: ${nodes.size} points, ${body?.length} characters")
            if (body == null || !of.add(route, nodes, body)) limitAt = now() + 4 * LIMIT_MS
        }
    }

    private fun play(route: NaviRoute) {
        position.stop()
        play = scope.launch {
            val r = Replay(route.points, { km -> speed(route, km) })
            var t = 0L
            while (!r.over) {
                val f = r.next()
                t++
                if (f != null) onFix(f.copy(at = now()))
                delay(1000)
            }
        }
    }

    /** As fast as the service thinks (m/s). */
    private fun speed(route: NaviRoute, km: Double): Double {
        val min = route.minutes(km, km + 0.05)
        return if (min <= 0) 8.0 else (0.05 / min * 1000 / 60).coerceIn(3.0, 36.0)
    }

    fun end() {
        job?.cancel(); job = null
        play?.cancel(); play = null
        following = null
        _state.value = _state.value.let { it.copy(goal = null, route = null, progress = null, asking = false, failed = false, arrived = false, played = false, arrival = null, limit = null, spot = it.spot?.copy(km = null, lost = false)) }
        locate()
    }

    /** The route planned on the phone with the stops that are still ahead; null without one. */
    suspend fun planned(): Goal? = withContext(Dispatchers.IO) {
        runCatching {
            val p = RouteStore(app).load(app.repository.vehicleId, System.currentTimeMillis() / 1000)?.planned ?: return@runCatching null
            p.goal((app.repository.stopsDone()?.takeIf { it.at == p.at } ?: StopsDone(p.at)).done)
        }.getOrNull()
    }

    companion object {
        /** So long without a position (ms) it counts as lost. */
        private const val SILENT_MS = 4_000L
        private const val WAIT_SEC = 20
        /** The speed limits are asked for at most this often. */
        private const val LIMIT_MS = 15_000L
        /** So far behind a charging stop (km) the car has gone on. */
        private const val GONE_KM = 0.15
        /** This close to a charging stop (km) the car is there. */
        private const val STOP_KM = 0.15

        @Volatile private var one: Navigator? = null
        /** On the main thread. */
        fun of(ctx: Context): Navigator = one ?: Navigator(ctx.applicationContext as PLumenApp).also { one = it }
    }
}

internal fun Planned.goal(done: Set<Int>) = Goal(dest.name, dest.lat, dest.lon, plan.stops.filterIndexed { i, _ -> i !in done }.map { NaviStop(it.at.charger.name, it.at.charger.lat, it.at.charger.lon, it.departSoc, it.chargeMin) }, cost?.total)
