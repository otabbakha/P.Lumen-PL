package app.plumen.ui.screens

import androidx.compose.foundation.relocation.bringIntoViewRequester
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.Http
import app.plumen.car.Charger
import app.plumen.car.Chargers
import app.plumen.car.NavApps
import app.plumen.car.NetworkApps
import app.plumen.car.SavedChargers
import app.plumen.core.AppJson
import app.plumen.domain.StopsDone
import app.plumen.domain.MyPlace
import app.plumen.domain.PlaceKind
import app.plumen.domain.Powertrain
import app.plumen.domain.Stats
import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.Influence
import app.plumen.route.RouteWeather
import app.plumen.route.Routing
import app.plumen.route.startsToward
import app.plumen.ui.BottomBarHeight
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.DotSpinner
import app.plumen.ui.Fmt
import app.plumen.ui.Found
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.MapFree
import app.plumen.ui.MapPin
import app.plumen.ui.MapPoint
import app.plumen.ui.P
import app.plumen.ui.label
import app.plumen.ui.PButton
import app.plumen.ui.PSwitch
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SharedIn
import app.plumen.ui.SheetLine
import app.plumen.ui.Stat
import app.plumen.ui.StatRow
import app.plumen.ui.StepSlider
import app.plumen.ui.Txt
import app.plumen.ui.VectorMap
import app.plumen.ui.carMark
import app.plumen.ui.first
import app.plumen.ui.mapBitmap
import app.plumen.ui.mapGround
import app.plumen.ui.rememberMapState
import app.plumen.ui.wayLines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Map tab: OpenStreetMap over the whole screen with the car, fast chargers nearby and a route
 * planner with charging stops. Routes come from the OSRM car router of openstreetmap.de, chargers
 * from OpenStreetMap (Overpass), place search from Photon. No Google, no key.
 */
@Composable
fun MapScreen(vm: MainViewModel, active: Boolean, again: kotlinx.coroutines.flow.Flow<*>) {
    val p = P.c
    val ctx = LocalContext.current
    val unnamed = stringResource(R.string.charger_unnamed)
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = status
    val lat = s?.latitude
    val lon = s?.longitude
    /** The car may have driven on from where the map shows it. */
    val unsureCar by vm.unsureCar.collectAsStateWithLifecycle()
    /** The trip whose note was tapped away. */
    var noteSeen by rememberSaveable { mutableStateOf<Long?>(null) }
    val drive = settings.priceDrive ?: s?.powertrain ?: Powertrain.ELECTRIC
    val electric = drive == Powertrain.ELECTRIC
    val pluggable = drive != Powertrain.COMBUSTION

    var nearby by remember { mutableStateOf<List<Charger>?>(null) }
    var nearbyFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    // Searched again once the car stands more than 2 km from the last search.
    var searchedAt by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    LaunchedEffect(active, lat, lon, pluggable, retry, settings.preferredNetworks) {
        if (!active || lat == null || lon == null || !pluggable) return@LaunchedEffect
        val saved = vm.repo.kv(SavedChargers.KEY)?.let { runCatching { AppJson.decodeFromString(SavedChargers.serializer(), it) }.getOrNull() }
        val known = saved?.near(lat, lon, settings.preferredNetworks, System.currentTimeMillis() / 1000)
        val here = searchedAt?.let { (a, b) -> Chargers.distanceKm(a, b, lat, lon) < 2 } == true
        if (here && known != null) { nearby = known; nearbyFailed = false; return@LaunchedEffect }
        nearby = known
        nearbyFailed = false
        // The public servers are often busy: try again by itself a few times before giving up.
        for (wait in listOf(0L, 15L, 45L, 120L)) {
            delay(wait * 1000)
            val r = runCatching { Chargers(Http.client, vm.repo.chargerFiles).near(lat, lon, settings.preferredNetworks, radiusKm = 15, limit = 100, enough = 25, withFast = true) }
            r.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            val list = r.getOrNull()
            if (list != null) {
                nearby = list; nearbyFailed = false; searchedAt = lat to lon
                vm.repo.putKv(SavedChargers.KEY, AppJson.encodeToString(SavedChargers.serializer(), SavedChargers(lat, lon, System.currentTimeMillis() / 1000, list)))
                return@LaunchedEffect
            }
            // Never shown as "no chargers nearby"; saved stations stay on the map.
            if (known == null) nearbyFailed = true
        }
    }

    var planOpen by rememberSaveable { mutableStateOf(false) }
    var planned by remember { mutableStateOf<Planned?>(null) }
    // Kept for a day, so the next stop is still there after charging. Closing the route deletes it.
    val routeStore = remember { RouteStore(ctx.applicationContext) }
    var savedRead by remember { mutableStateOf(false) }
    var navStops by rememberSaveable { mutableStateOf(false) }
    var navAsk by remember { mutableStateOf(false) }
    val behind by vm.repo.stopsDoneNow.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.repo.stopsDone() }
    /** What is done of the shown route. */
    fun doneOf(route: Planned) = behind?.takeIf { it.at == route.at } ?: StopsDone(route.at)
    // A stop leaves the lists some minutes after the planned level, also without news from the car.
    var clock by remember { mutableStateOf(System.currentTimeMillis() / 1000) }
    var driving by remember { mutableStateOf(false) }
    LaunchedEffect(active, behind, s, planned?.at) {
        while (active && planned != null) {
            clock = System.currentTimeMillis() / 1000
            driving = vm.repo.liveTrip()?.running(clock) == true
            delay(20_000)
        }
    }
    /** The same for the lists, with the stops that have charged enough, see [StopsDone.shown]. */
    fun shownOf(route: Planned) = doneOf(route).shown(clock)
    fun marksOf(route: Planned) = shownOf(route).marks(route.next, route.places(), s, clock, driving)
    /** The levels on arrival, with how the drive went so far. */
    fun arriveOf(route: Planned) = route.arrivals(doneOf(route), s)
    LaunchedEffect(Unit) {
        val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { routeStore.load(settings.selectedVehicleId, System.currentTimeMillis() / 1000) }
        if (planned == null && saved != null) planned = saved.planned
        savedRead = true
    }
    LaunchedEffect(planned, savedRead) {
        if (!savedRead) return@LaunchedEffect
        val route = planned
        if (route == null) { navStops = false; navAsk = false }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { if (route == null) routeStore.clear() else routeStore.save(SavedRoute(route.at, settings.selectedVehicleId, route)) }
        }
    }
    // The last destinations, below the empty search field of the planner. The demo neither shows nor keeps any.
    val myPlaces by vm.places.collectAsStateWithLifecycle()
    val recentStore = remember { RecentStore(ctx.applicationContext) }
    var recent by remember { mutableStateOf<List<Found>?>(null) }
    LaunchedEffect(Unit) {
        val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { recentStore.load() }
        // A route planned while the file was read comes on top of it.
        recent = recent.orEmpty().asReversed().fold(saved) { l, f -> RecentDest.add(l, f, myPlaces) }
    }
    LaunchedEffect(recent) {
        val list = recent ?: return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { recentStore.save(list) } }
    }
    fun show(route: Planned) {
        planned = route
        if (!settings.demo) recent = RecentDest.add(recent.orEmpty(), route.dest, myPlaces)
    }
    // A place chip: the place being planned, and destination/error to open the planner with.
    var quickBusy by remember { mutableStateOf<String?>(null) }
    var quickDest by remember { mutableStateOf<Found?>(null) }
    var quickFailed by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val evaluation by vm.evaluation.collectAsStateWithLifecycle()
    val own = remember(evaluation, s?.outsideTemp) { evaluation.use(s?.outsideTemp, System.currentTimeMillis() / 1000) }
    var stopOpen by remember { mutableStateOf<Int?>(null) }
    var changing by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Where one could eat while charging; looked for once the stops are known, and only shown with the plan it belongs to.
    var meal by remember { mutableStateOf<Pair<app.plumen.route.TripPlan, Meal>?>(null) }
    // The plan it was looked for with, also when nothing was found.
    var mealFor by remember { mutableStateOf<app.plumen.route.TripPlan?>(null) }
    val (doneNow, late) = planned?.ahead(doneOf(planned!!), s?.soc, System.currentTimeMillis() / 1000) ?: (emptySet<Int>() to 0L)
    LaunchedEffect(planned?.plan, planned?.stations, planned?.mealsSeen, doneNow, late / 600) {
        val route = planned?.takeIf { it.stations == Stations.LOADED } ?: return@LaunchedEffect
        val zone = java.time.ZoneId.systemDefault()
        val (known, found) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { route.known(Routing::detours, { findMeal(doneNow, zone, late) }) { m -> listOfNotNull(m?.choice) } }
        planned = planned?.let { if (it.plan === route.plan) it.copy(candidates = known.candidates) else it }
        meal = found?.let { route.plan to it }
        mealFor = route.plan
    }
    BackHandler(enabled = active && planned != null) { planned = null }
    // The route is shown at once; the stations along it follow. Closing the route or planning another one ends this.
    LaunchedEffect(planned?.run, planned?.stations == Stations.LOADING) {
        val route = planned?.takeIf { it.stations == Stations.LOADING } ?: return@LaunchedEffect
        val next = try { stationsAlong(route, vm.repo.chargerFiles).let { found -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { route.withStations(found).checked(Routing::detours) } } } catch (e: CancellationException) { throw e } catch (e: Exception) { route.copy(stations = Stations.FAILED) }
        planned = planned.replacedBy(next)
    }

    /** Takes [pick] for the stop [index]; the rest of the trip is planned again. A long route takes a moment: only the last choice counts, and none once the route is closed. */
    fun change(route: Planned, index: Int, pick: Candidate, undo: Undo? = null) {
        changing?.cancel()
        changing = scope.launch {
            val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { route.withStop(index, pick).copy(undo = undo) }
            vm.repo.changeStops(route.at) { it.before(index) }
            planned = planned.replacedBy(next)
            // Shown at once; the real way to a stop that is new follows.
            val real = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { next.checked(Routing::detours) }
            planned = planned.replacedBy(real.copy(next = planned?.next ?: real.next))
        }
    }

    // "Change stop" in the notification does what the button on the card does.
    val openReq by vm.openRequest.collectAsStateWithLifecycle()
    LaunchedEffect(openReq, savedRead, planned?.plan, mealFor) {
        if (openReq != app.plumen.sync.Live.EAT_TAB || !savedRead) return@LaunchedEffect
        val route = planned
        if (route != null && route.stations == Stations.LOADED && mealFor !== route.plan) return@LaunchedEffect
        vm.consumeOpen()
        meal?.takeIf { it.first === route?.plan }?.second?.let { m -> change(route!!, m.stop, m.choice.at, Undo(m.stop, m.key, route)) }
    }

    // Hills and weather are only for cars that run on electricity alone; asked once, before the first route.
    val pure = s?.powertrain == app.plumen.domain.Powertrain.ELECTRIC
    var conditionsAsk by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    fun withConditions(go: (Boolean) -> Unit) {
        val now = vm.settings.value
        if (pure && !now.routeWeatherAsked) conditionsAsk = go else go(pure && now.routeWeather)
    }
    conditionsAsk?.let { go ->
        ConditionsQuestion { yes ->
            vm.update { it.copy(routeWeather = yes, routeWeatherAsked = true) }
            conditionsAsk = null
            go(yes)
        }
    }

    /**
     * The route to [d] (saved places, dropped pin): an electric car first asks for the levels, in the planner with
     * the destination already in it. Others go at once; on failure the planner opens with it and the error.
     */
    fun quickPlan(id: String, d: Found) {
        if (quickBusy != null) return
        if (electric || lat == null || lon == null) { quickDest = d; quickFailed = null; planOpen = true; return }
        withConditions { on ->
            quickBusy = id
            scope.launch {
                val result = planTrip(lat, lon, d, planInput(vm, settings, s, settings.routeMinArrive, settings.routeMaxCharge, own), electric, vm.useAt(on, own))
                quickBusy = null
                result.onSuccess(::show).onFailure {
                    quickDest = d
                    quickFailed = R.string.route_failed
                    planOpen = true
                }
            }
        }
    }

    // A pin dropped by a long press, or a place shared from another app.
    var dropped by remember { mutableStateOf<DroppedPin?>(null) }
    var saving by remember { mutableStateOf<app.plumen.domain.MyPlace?>(null) }
    var shareFailed by remember { mutableStateOf(false) }
    var shareQuery by remember { mutableStateOf<String?>(null) }
    // A Google Maps short link waiting for the user's OK, and the running lookup once given.
    var asking by remember { mutableStateOf<SharedIn.Ask?>(null) }
    var resolving by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val shared by vm.shared.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        when (val sh = shared) {
            null -> Unit
            is SharedIn.Point -> { dropped = DroppedPin(sh.point.lat, sh.point.lon, sh.point.label, shared = true); shareFailed = false; planned = null; vm.consumeShared() }
            is SharedIn.Ask -> { resolving?.cancel(); resolving = null; asking = sh; shareFailed = false; dropped = null; planned = null; vm.consumeShared() }
            is SharedIn.Search -> { shareQuery = sh.text; shareFailed = false; dropped = null; planned = null; quickDest = null; quickFailed = null; planOpen = true; vm.consumeShared() }
            SharedIn.NoLocation -> { shareFailed = true; dropped = null; vm.consumeShared() }
        }
    }
    LaunchedEffect(shareFailed) { if (shareFailed) { delay(10_000); shareFailed = false } }
    val tipPrefs = remember { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    val noPlace by vm.noPlace.collectAsStateWithLifecycle()
    var noPlaceSeen by remember { mutableStateOf(tipPrefs.getBoolean("no_place", false)) }
    // It comes back should the location go away again.
    LaunchedEffect(lat != null) { if (lat != null && noPlaceSeen) { noPlaceSeen = false; tipPrefs.edit().remove("no_place").apply() } }
    var showTip by remember { mutableStateOf(!tipPrefs.getBoolean("tip_drop_pin", false)) }

    val navName = remember(settings.navApp, active) { NavApps.label(ctx, settings.navApp) }
    fun restore(route: Planned, index: Int) { scope.launch { vm.repo.changeStops(route.at) { it.without(index) } } }
    fun seen(route: Planned, gone: Set<Int>) { scope.launch { vm.repo.changeStops(route.at) { it.copy(seen = it.seen + gone) } } }
    /** Hands over all stops at once; false when the app takes one at a time or did not open. */
    fun openAll(route: Planned): Boolean {
        val link = NavApps.routeLink(settings.navApp, route.plan.stops.filterIndexed { i, _ -> i !in doneOf(route).done }.map { it.at.charger.lat to it.at.charger.lon }, route.dest.lat to route.dest.lon) ?: return false
        return NavApps.openRoute(ctx, settings.navApp, link)
    }
    val navigate: (Double, Double, String) -> Unit = { la, lo, name -> openNav(ctx, la, lo, name, settings.navApp) }

    // A tap on a charger picks it, on the map and in the list; a second tap hands it to the navigation app.
    var picked by remember { mutableStateOf<Charger?>(null) }
    LaunchedEffect(nearby, planned != null) { if (planned != null || nearby.orEmpty().none { it == picked }) picked = null }
    // A shop, museum and so on that was tapped on the map.
    var tapped by remember { mutableStateOf<app.plumen.ui.MapPlace?>(null) }
    var toCar by remember { mutableStateOf(0) }
    // Back from the tilted view the whole route is shown again.
    var overview by remember { mutableStateOf(0) }
    // Only one list is open at a time.
    var open by rememberSaveable { mutableStateOf<MapList?>(null) }
    // The station picked in the list comes into view above it.
    var toPicked by remember { mutableStateOf(0) }
    BackHandler(enabled = active && open != null && planned == null) { open = null }
    val map = rememberMapState()
    val still = app.plumen.ui.rememberAnimationsOff()
    /** Tilts the map: to the car when it is in view, along the planned route or the way it last drove. */
    fun tilt(animate: Boolean) {
        val at = if (lat != null && lon != null) MapPoint(lat, lon).takeIf { map.shows(it) } else null
        val middle = map.center
        if (at != null) map.look(at, planned?.plan?.road?.startsToward() ?: s?.heading, if (planned == null) LOW else ABOVE_PANEL, animate = animate)
        else if (middle != null) map.look(middle, null, 0.5f, maxOf(map.zoom, 15.5), animate)
    }

    // A new route begins with its whole plan.
    val step = remember(planned?.run, still) { PanelStep(scope, still) }

    // What lies over the map, in pixels: the search field at the top, and at the bottom everything from the panel of the route down.
    var frame by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var topBar by remember { mutableIntStateOf(0) }
    var covered by remember(planned == null) { mutableIntStateOf(0) }
    // The height of the credit, which stands above the panel.
    var credit by remember { mutableIntStateOf(0) }

    Box(Modifier.fillMaxSize().background(p.background).onGloballyPositioned { frame = it }) {
        CarMap(
            map = map,
            again = again,
            car = if (lat != null && lon != null) MapPoint(lat, lon) else null,
            chargers = if (planned == null) nearby.orEmpty() else emptyList(),
            planned = planned,
            done = planned?.let { doneOf(it).done }.orEmpty(),
            picked = picked,
            onCharger = { c -> if (picked == c) navigate(c.lat, c.lon, c.name.ifEmpty { unnamed }) else picked = c },
            onTap = { picked = null; open = null; if (planned != null) step.to(small = true) },
            toCar = toCar,
            toPicked = toPicked,
            overview = overview,
            topBar = topBar,
            covered = covered, credit = credit,
            mark = { bearing, tilt, moving -> carMark(vm, s?.heading, bearing, tilt, moving) },
            deep = settings.map3d, houses = settings.ownHouses,
            toward = planned?.plan?.road?.startsToward() ?: s?.heading,
            onStop = { i -> stopOpen = i },
            tapped = tapped, onPlace = { tapped = it; picked = null; open = null },
            dropped = dropped?.let { MapPoint(it.lat, it.lon) },
            onLongPress = { g ->
                dropped = DroppedPin(g.lat, g.lon, null, shared = false); shareFailed = false
                if (showTip) { showTip = false; tipPrefs.edit().putBoolean("tip_drop_pin", true).apply() }
            },
            modifier = Modifier.fillMaxSize(),
        )

        val places = myPlaces
        val names = places.associate { it.id to placeName(it) }
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            // Search field floating at the top: opens the route planner.
            Row(
                Modifier.onSizeChanged { topBar = it.height }.padding(12.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp)).background(p.card).border(1.5.dp, p.border, RoundedCornerShape(24.dp))
                    .clickable { planOpen = true }.padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ic.search, null, tint = p.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Txt(planned?.dest?.name ?: stringResource(R.string.map_where_to), size = 15, color = if (planned != null) p.text else p.muted, maxLines = 1, modifier = Modifier.weight(1f))
                if (planned != null) {
                    Icon(Ic.close, null, tint = p.muted, modifier = Modifier.size(20.dp).clip(CircleShape).clickable { planned = null })
                }
            }
            val note = unsureCar?.id?.takeIf { it != noteSeen && planned == null }
            if (note != null) Row(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp).clip(RoundedCornerShape(12.dp))
                    .background(p.card.copy(alpha = 0.9f)).clickable { noteSeen = note }
                    .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DrivenOnNote(Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Icon(Ic.close, null, tint = p.muted, modifier = Modifier.size(14.dp))
            }
            // Shown until the first pin is dropped or the tip is tapped away.
            if (showTip && planned == null && note == null) {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp).clip(RoundedCornerShape(12.dp))
                        .background(p.card.copy(alpha = 0.9f))
                        .clickable { showTip = false; tipPrefs.edit().putBoolean("tip_drop_pin", true).apply() }
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Txt(stringResource(R.string.map_drop_tip), size = 12, color = p.muted, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    Icon(Ic.close, null, tint = p.muted, modifier = Modifier.size(14.dp))
                }
            }
            Compass(map, Modifier.align(Alignment.End).padding(end = 12.dp)) { map.north(animate = !still) }
        }

        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = BottomBarHeight + 10.dp, start = 12.dp, end = 12.dp)) {
            val maxPanel = maxHeight * 0.62f
            val maxList = minOf(300.dp, maxHeight * 0.45f)
            val pl = planned
            Column(horizontalAlignment = Alignment.End) {
                if (pl == null) {
                    StepsBack(open == MapList.CHARGERS) {
                        PlacesButton(
                            places, open == MapList.PLACES, places.any { it.id == quickBusy }, maxList,
                            onOpen = { open = if (it) MapList.PLACES else null }, onAdd = { open = null; vm.requestOpen("places") },
                        ) { place -> open = null; quickPlan(place.id, Found(names.getValue(place.id), place.address, place.lat, place.lon)) }
                    }
                    if (pluggable && lat != null && lon != null) {
                        // Room for the bolt.
                        Spacer(Modifier.height(14.dp))
                        StepsBack(open == MapList.PLACES) {
                            ChargerButton(
                                nearby, nearbyFailed, picked, open == MapList.CHARGERS, maxList, settings.chargersFast, { on -> vm.update { it.copy(chargersFast = on) } },
                                onOpen = { open = if (it) MapList.CHARGERS else null }, onRetry = { retry++ },
                            ) { c -> if (picked == c) navigate(c.lat, c.lon, c.name.ifEmpty { unnamed }) else { picked = c; toPicked++ } }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
                    // Required for the map data.
                    Box(Modifier.weight(1f).padding(end = 12.dp)) { app.plumen.ui.MapCredit(Modifier.onSizeChanged { credit = it.height }, faint = if (map.deep) 0.85f else 0.55f) }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // An open list needs its room.
                        if (open == null || pl != null) DepthButton(map.deep) {
                            val deep = !map.deep
                            vm.update { it.copy(map3d = deep) }
                            if (deep) tilt(animate = !still) else { map.flat(animate = !still); if (planned != null) overview++ }
                        }
                        if (lat != null && lon != null) Box(
                            Modifier.size(48.dp).clip(CircleShape).background(p.card).border(1.5.dp, p.border, CircleShape).clickable(role = Role.Button) { toCar++; noteSeen = null },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Ic.car, stringResource(R.string.map_to_car), tint = p.text, modifier = Modifier.size(22.dp)) }
                    }
                }
                if (shareFailed || pl != null || lat == null || lon == null) Spacer(Modifier.height(10.dp))
                if (shareFailed) {
                    Card(padding = 14.dp, modifier = Modifier.clickable { shareFailed = false }) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Ic.info, null, tint = p.muted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Txt(stringResource(R.string.share_no_location), size = 14, color = p.muted, modifier = Modifier.weight(1f))
                        }
                    }
                } else if (pl != null) {
                    val eating = Eating(
                        meal?.takeIf { it.first === pl.plan }?.second,
                        onChange = { m -> change(pl, m.stop, m.choice.at, Undo(m.stop, m.key, pl)) },
                        onSeen = { m -> planned = planned?.takeIf { it.run === pl.run }?.let { it.copy(mealsSeen = it.mealsSeen + m.key) } ?: planned },
                        // Exactly the plan from before, and no second question.
                        onUndo = { u -> changing?.cancel(); planned = u.before.copy(mealsSeen = pl.mealsSeen + u.key) },
                    )
                    val onNavigate: () -> Unit = {
                        when {
                            doneOf(pl).firstOpen(pl.plan.stops.size) == pl.plan.stops.size -> navigate(pl.dest.lat, pl.dest.lon, pl.dest.name)
                            navName == null -> navStops = true
                            NavApps.takes(settings.navApp) == NavApps.Takes.ALL_ASK -> navAsk = true
                            else -> navStops = !openAll(pl)
                        }
                    }
                    val notes = pl.notes(eating.meal)
                    var seenNotes by remember(pl.run) { mutableStateOf(notes) }
                    LaunchedEffect(notes, step.whole) { if (step.whole) seenNotes = notes }
                    RoutePanel(
                        step, news = (notes - seenNotes).isNotEmpty(),
                        Modifier.heightIn(max = maxPanel).onGloballyPositioned { panel ->
                            // Not on the way: the map moves once the panel stands still.
                            frame?.takeIf { it.isAttached && step.resting }?.let { covered = it.size.height - it.localPositionOf(panel, Offset.Zero).y.toInt() }
                        },
                        small = { SmallPlan(pl, electric, navName, arriveOf(pl), onNavigate) },
                    ) {
                        ResultPanel(pl, electric, settings.fahrenheit, navName, onStop = { stopOpen = it }, done = shownOf(pl), marks = marksOf(pl), onRestore = { restore(pl, it) }, arrive = arriveOf(pl), play = active && step.whole && !navStops && stopOpen == null, onGone = { seen(pl, it) }, onRetry = { planned = pl.copy(stations = Stations.LOADING) }, eat = eating, onNavigate = onNavigate)
                    }
                } else if (lat == null || lon == null) {
                    if (!noPlace) Card(padding = 14.dp) { Txt(stringResource(R.string.map_no_position), size = 14, color = p.muted) }
                    else if (!noPlaceSeen) app.plumen.ui.Dismissible("no place", true, { noPlaceSeen = true; tipPrefs.edit().putBoolean("no_place", true).apply() }) { close -> Card(padding = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Ic.pin, null, tint = p.active, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Txt(stringResource(R.string.no_place_title), size = 15, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(10.dp))
                            app.plumen.ui.CloseButton(close)
                        }
                        Txt(stringResource(R.string.no_place_text), size = 13, color = p.muted, modifier = Modifier.padding(top = 6.dp))
                    } }
                }
            }
        }
    }

    tapped?.let { t ->
        app.plumen.ui.MapPlaceSheet(
            t, busy = quickBusy == DROP_ID, onDismiss = { tapped = null }, onRoute = { f -> tapped = null; quickPlan(DROP_ID, f) },
            onSave = { f -> tapped = null; saving = app.plumen.domain.MyPlace(java.util.UUID.randomUUID().toString(), app.plumen.domain.PlaceKind.CUSTOM, address = f.name, detail = f.detail, lat = f.lat, lon = f.lon) },
        )
    }
    dropped?.let { d ->
        DropSheet(
            d, car = if (lat != null && lon != null) lat to lon else null, busy = quickBusy == DROP_ID,
            onDismiss = { dropped = null },
            onRoute = { f -> dropped = null; quickPlan(DROP_ID, f) },
            onSave = { f ->
                dropped = null
                saving = app.plumen.domain.MyPlace(java.util.UUID.randomUUID().toString(), app.plumen.domain.PlaceKind.CUSTOM, address = f.name, detail = f.detail, lat = f.lat, lon = f.lon)
            },
        )
    }
    saving?.let { pl -> PlaceSheet(vm, pl, isNew = true) { saving = null } }

    asking?.let { ask ->
        val searchText = { text: String -> shareQuery = text; quickDest = null; quickFailed = null; planOpen = true }
        GoogleAskSheet(
            ask, busy = resolving != null,
            onDismiss = { resolving?.cancel(); resolving = null; asking = null },
            onSearch = { asking = null; ask.text?.let(searchText) },
            onOpen = {
                resolving = scope.launch {
                    val r = runCatching { app.plumen.api.ShortLinks.resolve(ask.link) }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                        .getOrDefault(app.plumen.api.ShortLinks.Result.Nothing)
                    resolving = null; asking = null
                    when (r) {
                        is app.plumen.api.ShortLinks.Result.Point -> {
                            val label = r.point.label ?: ask.text?.takeIf { it.length <= 80 }
                            dropped = DroppedPin(r.point.lat, r.point.lon, label, shared = true)
                        }
                        is app.plumen.api.ShortLinks.Result.Text -> searchText(ask.text ?: r.text)
                        app.plumen.api.ShortLinks.Result.Nothing -> ask.text?.let(searchText) ?: run { shareFailed = true }
                    }
                }
            },
        )
    }

    if (planOpen) {
        PlanSheet(
            vm, electric, pure, ::withConditions, quickDest, quickFailed, shareQuery,
            recent = if (settings.demo) emptyList() else RecentDest.shown(recent.orEmpty(), myPlaces), onRecent = { recent = it },
            onDismiss = { planOpen = false; quickDest = null; quickFailed = null; shareQuery = null },
        ) { result ->
            planOpen = false; quickDest = null; quickFailed = null; shareQuery = null
            show(result)
        }
    }
    val pl = planned
    val idx = stopOpen
    if (pl != null && navAsk) androidx.compose.ui.window.Dialog({ navAsk = false }) {
        NavAskCard(navName.orEmpty(), onCancel = { navAsk = false }) { navAsk = false; navStops = !openAll(pl) }
    }
    if (pl != null && navStops && pl.plan.stops.isNotEmpty()) {
        val done = shownOf(pl)
        val gone = done.done.filter { it in done.seen && it in pl.plan.stops.indices }.sorted()
        var history by rememberSaveable(pl.at) { mutableStateOf(false) }
        Sheet(
            navName?.let { stringResource(R.string.route_open_in, it) } ?: stringResource(R.string.route_open_nav), { navStops = false },
            action = if (gone.isEmpty()) null else ({ HistoryButton(history) { history = !history } }),
        ) {
            History(history, gone.map { it to pl.plan.stops[it].at.charger.label() }, onRestore = { restore(pl, it) }, Modifier.padding(horizontal = 12.dp))
            NavStops(navName, pl, marksOf(pl), done, onGone = { seen(pl, it) }, onClose = { navStops = false }) { i ->
                val at = pl.plan.stops.getOrNull(i)?.at?.charger
                if (at != null) navigate(at.lat, at.lon, at.name.ifEmpty { unnamed }) else navigate(pl.dest.lat, pl.dest.lon, pl.dest.name)
                planned = pl.copy(next = minOf(i + 1, pl.plan.stops.size))
                scope.launch { vm.repo.changeStops(pl.at) { it.copy(moved = false) } }
            }
        }
    }
    if (pl != null && idx != null && idx < pl.plan.stops.size) {
        // Every one of them is planned to the end, which takes a moment.
        var choices by remember(pl.plan, idx) { mutableStateOf<List<Choice>?>(null) }
        LaunchedEffect(pl.plan, idx) {
            if (idx in shownOf(pl).done) return@LaunchedEffect
            val (known, found) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { pl.known(Routing::detours, { choicesFor(idx) }) { it } }
            planned = planned?.let { if (it.plan === pl.plan) it.copy(candidates = known.candidates) else it }
            choices = found
        }
        StopSheet(
            pl, idx, onDismiss = { stopOpen = null }, done = idx in shownOf(pl).done, arrive = arriveOf(pl)[idx],
            onDone = { yes -> stopOpen = null; scope.launch { vm.repo.changeStops(pl.at) { if (yes) it.with(idx) else it.without(idx) } } },
            choices = choices,
        ) { pick -> stopOpen = null; change(pl, idx, pick) }
    }
}

private const val DROP_ID = "drop"

/** A point on the map the user picked: by long press, or shared from another app (with its name, if any). */
private data class DroppedPin(val lat: Double, val lon: Double, val label: String?, val shared: Boolean)

/** Sheet for a dropped or shared pin: name (or coordinates), distance from the car, Route here and Save place. */
@Composable
private fun DropSheet(d: DroppedPin, car: Pair<Double, Double>?, busy: Boolean, onDismiss: () -> Unit, onRoute: (Found) -> Unit, onSave: (Found) -> Unit) {
    val p = P.c
    val place by app.plumen.ui.rememberPlace(d.lat, d.lon)
    val coords = Fmt.coords(d.lat, d.lon)
    val title = d.label ?: place?.let { stringResource(R.string.map_near, it) } ?: coords
    val sub = coords + (car?.let { (la, lo) -> " · " + stringResource(R.string.map_from_car, Fmt.km(app.plumen.domain.MyPlaces.distanceM(la, lo, d.lat, d.lon) / 1000.0, 1)) } ?: "")
    Sheet(title, onDismiss) {
        if (d.shared) Row(Modifier.padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.link, null, tint = p.gold, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Txt(stringResource(R.string.share_from_app), size = 13, color = p.gold)
        }
        Txt(sub, size = 13, color = p.muted, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(16.dp))
        // Name for route and place: the shared name, else street and town, else the coordinates.
        val f = Found(d.label ?: place ?: coords, if (d.label != null) place.orEmpty() else "", d.lat, d.lon)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.map_route_here), Modifier.weight(1f), icon = Ic.flag, selected = true, busy = busy) { onRoute(f) }
            PButton(stringResource(R.string.map_save_place), Modifier.weight(1f), icon = Ic.bookmark) { onSave(f) }
        }
    }
}

/** Asks before a shared Google Maps short link is opened at Google; shows the lookup while it runs. */
@Composable
private fun GoogleAskSheet(ask: SharedIn.Ask, busy: Boolean, onDismiss: () -> Unit, onSearch: () -> Unit, onOpen: () -> Unit) {
    val p = P.c
    Sheet(stringResource(R.string.share_google_title), onDismiss) {
        Row(Modifier.padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.link, null, tint = p.gold, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Txt(stringResource(R.string.share_from_app), size = 13, color = p.gold)
        }
        if (busy) {
            Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                DotSpinner(22.dp, p.gold)
                Spacer(Modifier.width(12.dp))
                Txt(stringResource(R.string.share_google_loading), size = 14, color = p.muted)
            }
            PButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onDismiss)
            return@Sheet
        }
        Txt(stringResource(R.string.share_google_body), size = 14, color = p.muted, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(10.dp))
        ask.text?.let { Txt("\u201C$it\u201D", size = 12, color = p.dim, maxLines = 2, modifier = Modifier.padding(start = 4.dp)) }
        Txt(ask.link.substringAfter("://").let { if (it.length > 32) it.take(31) + "\u2026" else it }, size = 12, color = p.dim, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(16.dp))
        PButton(stringResource(R.string.share_google_open), Modifier.fillMaxWidth(), icon = Ic.link, selected = true, onClick = onOpen)
        Spacer(Modifier.height(8.dp))
        if (ask.text != null) PButton(stringResource(R.string.share_google_search), Modifier.fillMaxWidth(), icon = Ic.search, onClick = onSearch)
        else PButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

/** The lists that open on the map. */
private enum class MapList { CHARGERS, PLACES }

/** Without stations the plan is the way alone: no charging time in it, and the level at the destination without a stop. */
private val Planned.alone get() = stations == Stations.LOADING || stations == Stations.FAILED

/** What of the plan should not be missed: somewhere to eat, and what went wrong. */
private fun Planned.notes(meal: Meal?): Set<Any> = setOfNotNull(meal?.key, "failed".takeIf { stations == Stations.FAILED }, "far".takeIf { !alone && !plan.reachable })

/** The panel swiped down: only the numbers and the way to the navigation app. */
@Composable
private fun SmallPlan(pl: Planned, electric: Boolean, navApp: String?, arrive: List<Arrival>, onNavigate: () -> Unit) = Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
    RouteStats(pl, electric, arrive)
    // With a large font the numbers alone take its room.
    if (!app.plumen.ui.largeFont) { Spacer(Modifier.height(12.dp)); NavButton(navApp, onNavigate) }
}

@Composable
private fun NavButton(navApp: String?, onNavigate: () -> Unit) =
    PButton(navApp?.let { stringResource(R.string.route_open_in, it) } ?: stringResource(R.string.route_open_nav), Modifier.fillMaxWidth(), icon = Ic.route, main = true, onClick = onNavigate)

/** Distance, time and the level on arrival. */
@Composable
private fun RouteStats(pl: Planned, electric: Boolean, arrive: List<Arrival>) {
    val p = P.c
    val plan = pl.plan
    val alone = pl.alone
    val end = arrive.last()
    val arrives = if (alone) (end.soc ?: -1.0) >= 0 else plan.reachable
    // Only a plan that arrives knows how long all of its charging takes.
    val charging = !alone && plan.reachable && plan.stops.isNotEmpty()
    val distance = Stat(stringResource(R.string.route_distance), Fmt.km(if (alone || plan.reachable) plan.distanceKm else plan.road.km))
    if (electric) StatRow(
        distance,
        Stat(stringResource(if (charging) R.string.route_incl_charging else R.string.route_drive_time), Fmt.durationShort(((if (charging) plan.totalMin else plan.driveMin) * 60).toLong())),
        Stat(
            stringResource(R.string.route_on_arrival), end.text(arrives),
            if (plan.reachable && !end.low) null else p.yellow,
        ),
    ) else StatRow(distance, Stat(stringResource(R.string.route_drive_time), Fmt.durationShort((plan.driveMin * 60).toLong())))
}

/** Route summary: three tiles, the costs, the charging stops, button to the navigation app, note. */
@Composable
internal fun ResultPanel(pl: Planned, electric: Boolean, fahrenheit: Boolean, navApp: String?, onStop: (Int) -> Unit, onRetry: () -> Unit, done: StopsDone = StopsDone(pl.at), marks: StopsDone.Marks = StopsDone.Marks(null, 0), onRestore: (Int) -> Unit = {}, arrive: List<Arrival> = pl.arrivals(done, null), play: Boolean = true, onGone: (Set<Int>) -> Unit = {}, eat: Eating? = null, onNavigate: () -> Unit) {
    val p = P.c
    val plan = pl.plan
    val alone = pl.alone
    Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            RouteStats(pl, electric, arrive)
            if (electric) pl.cost?.let { CostTile(it, plan.stops.isNotEmpty()) }
            if (pl.conditions == Conditions.Missing) Txt(stringResource(R.string.route_air_missing), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            pl.conditionsLine?.let { l ->
                Row(Modifier.padding(top = 8.dp, start = 4.dp)) {
                    Icon(Ic.info, null, tint = p.muted, modifier = Modifier.padding(top = 3.dp).size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Txt(conditionsText(l, fahrenheit), size = 13, color = p.muted)
                }
            }
            if (electric) {
                Spacer(Modifier.height(10.dp))
                var history by rememberSaveable(pl.at) { mutableStateOf(false) }
                if (done.done.any { it in done.seen && it in plan.stops.indices }) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionLabel(stringResource(R.string.route_stops)) }
                    HistoryButton(history) { history = !history }
                } else SectionLabel(stringResource(R.string.route_stops))
                if (plan.stops.isEmpty() && plan.reachable) Txt(stringResource(R.string.route_no_stop), size = 14, color = p.muted, modifier = Modifier.padding(4.dp))
                pl.ownNetworksKm?.let { km ->
                    Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp)) {
                        Icon(Ic.star, null, tint = p.active, modifier = Modifier.padding(top = 3.dp).size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Txt(stringResource(R.string.route_own_first, Fmt.km(km)), size = 13, color = p.muted)
                    }
                }
                if (app.plumen.tmpPage.startsWith("nah_cmp") || app.plumen.tmpPage.startsWith("nah_same")) TmpCompare(app.plumen.tmpPage.startsWith("nah_same"))
                StopList(pl, done, marks, arrive, play, onGone, history, onRestore, eat, onStop)
                if (pl.stations == Stations.LOADING) Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    DotSpinner(20.dp, p.gold)
                    Spacer(Modifier.width(12.dp))
                    Txt(stringResource(R.string.route_stops_loading), size = 14, color = p.muted)
                }
                if (pl.stations == Stations.FAILED) {
                    ListRow(Ic.refresh, stringResource(R.string.route_stops_missing), sub = stringResource(R.string.map_nearby_retry), chevron = false, onClick = onRetry)
                    Txt(stringResource(R.string.route_stops_missing_note), size = 12, color = p.yellow, modifier = Modifier.padding(start = 4.dp))
                }
                if (!alone && !plan.reachable) {
                    Txt(stringResource(R.string.route_unreachable), size = 12, color = p.yellow, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            NavButton(navApp, onNavigate)
            navApp?.let { Txt(stringResource(R.string.route_open_in_note, it), size = 12, color = p.muted, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) }
            Txt(stringResource(R.string.route_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        }
    }
}

/** One number for the whole trip on the left, what it is made of on the right. */
@Composable
private fun CostTile(cost: RouteCost, stops: Boolean) {
    val p = P.c
    fun money(v: Double) = Fmt.money(v, cost.digits).replace(' ', '\u00a0')
    val total: @Composable () -> Unit = {
        Txt(stringResource(R.string.route_cost), size = 12, color = p.muted, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        // The number stands out; "about" and the currency stay small, wherever the language puts them.
        val text = stringResource(R.string.route_about, money(cost.total))
        val number = Fmt.n(cost.total, cost.digits)
        val at = text.indexOf(number)
        androidx.compose.material3.Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(text)
                if (at >= 0) addStyle(androidx.compose.ui.text.SpanStyle(color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Medium), at, at + number.length)
            },
            color = p.muted, fontSize = 13.sp, maxLines = 1,
        )
    }
    val parts: @Composable () -> Unit = {
        if (!stops) Txt(stringResource(R.string.route_cost_home), size = 13, color = p.muted)
        else {
            Txt(stringResource(R.string.route_cost_stops, money(cost.stops)), size = 13, color = p.muted)
            if (cost.battery > 0) Txt(stringResource(R.string.route_cost_battery, money(cost.battery)), size = 13, color = p.muted)
        }
    }
    val tile = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).padding(12.dp)
    // With a large font there is no room for two columns.
    if (app.plumen.ui.largeFont) Column(tile) { total(); Spacer(Modifier.height(6.dp)); parts() }
    else Row(tile.height(androidx.compose.foundation.layout.IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Column { total() }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.width(1.dp).fillMaxHeight().background(p.border))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { parts() }
    }
}

/** For navigation apps that take one place at a time: every open stop and the destination to tap, with where the car is and what comes next. */
@Composable
internal fun NavStops(app: String?, pl: Planned, marks: StopsDone.Marks, done: StopsDone, onGone: (Set<Int>) -> Unit = {}, onClose: () -> Unit, onOpen: (Int) -> Unit) {
    val p = P.c
    Row(Modifier.padding(horizontal = 4.dp)) {
        Icon(Ic.info, null, tint = p.muted, modifier = Modifier.padding(top = 3.dp).size(16.dp))
        Spacer(Modifier.width(8.dp))
        Txt(app?.let { stringResource(R.string.route_one_stop, it) } ?: stringResource(R.string.route_one_stop_any), size = 14, color = p.muted)
    }
    Spacer(Modifier.height(12.dp))
    val stops = pl.plan.stops
    val leaving = done.done.filterTo(mutableSetOf()) { it !in done.seen && it < stops.size }
    val shape = RoundedCornerShape(14.dp)
    // The list keeps its height while the others move up: the title and the buttons stand still.
    val held = rememberHeld()
    val t = rememberLeaving(leaving, true, held::hold, onGone)
    val row: @Composable (Int, String, Modifier) -> Unit = { i, name, modifier ->
        val now = i == marks.next
        val tint = marks.color(i)
        Row(
            modifier.fillMaxWidth().clip(shape).border(1.5.dp, if (now || i == marks.here) tint else p.border, shape)
                .clickable(enabled = i !in leaving, role = Role.Button) { onOpen(i) }.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(stopMark()).clip(CircleShape).border(1.5.dp, tint, CircleShape), contentAlignment = Alignment.Center) {
                if (i < stops.size) StopNumber(i + 1, tint)
                else Icon(Ic.pin, null, tint = p.active, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                StopName(i, name, marks, color = if (i < marks.next && i != marks.here) p.muted else p.text)
                val st = stops.getOrNull(i)
                Txt(
                    if (st == null) stringResource(R.string.route_destination) else listOfNotNull(
                        stringResource(R.string.route_leg, Fmt.km(st.at.alongKm - (stops.getOrNull(i - 1)?.at?.alongKm ?: 0.0))), st.at.charger.maxKw?.let { Fmt.n(it) + " kW" },
                    ).joinToString(" · "),
                    size = 12, color = p.muted,
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(Ic.send, null, tint = if (now) p.active else p.muted, modifier = Modifier.size(18.dp))
        }
    }
    Column(held.modifier()) {
        (stops.map { it.at.charger.label() } + pl.dest.name).forEachIndexed { i, name ->
            if (i in leaving) LeavingRow(t, shape, spaceBelow(t)) { row(i, name, Modifier) }
            else if (i !in done.done) row(i, name, Modifier.padding(bottom = 8.dp))
        }
    }
    Spacer(Modifier.height(4.dp))
    PButton(stringResource(R.string.close), Modifier.fillMaxWidth(), onClick = onClose)
}

/** Every time before stops and destination go to Google Maps. */
@Composable
internal fun NavAskCard(app: String, onCancel: () -> Unit, onOpen: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border, shape).verticalScroll(rememberScrollState()).padding(18.dp)) {
        Icon(Ic.send, null, tint = p.active, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(R.string.route_ask_title, app), size = 18, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Txt(stringResource(R.string.route_ask_text, app), size = 14, color = p.muted)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f), onClick = onCancel)
            PButton(stringResource(R.string.route_open), Modifier.weight(1f), main = true, onClick = onOpen)
        }
    }
}

/** Without extra line height, so it stands in the middle of its circle. */
@Composable
internal fun StopNumber(n: Int, color: Color = P.c.active) = androidx.compose.material3.Text(n.toString(), color = color, fontSize = 13.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)

/** The circle around the number of a stop; it grows with a large font, so the number stays whole. */
@Composable
internal fun stopMark() = with(androidx.compose.ui.platform.LocalDensity.current) { maxOf(26.dp, 13.sp.toDp() * 1.8f) }

/** [shown]: false for a level that says nothing, like the one at a destination out of reach. */
private fun Arrival.text(shown: Boolean = true) = Fmt.approx(about && shown && soc != null, Fmt.pct(soc?.takeIf { shown }))

@Composable
internal fun StopRow(i: Int, st: app.plumen.route.Stop, arrive: Arrival, marks: StopsDone.Marks, onClick: () -> Unit) {
    val p = P.c
    val c = st.at.charger
    val lines = if (app.plumen.ui.largeFont) 2 else 1
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(stopMark()).clip(CircleShape).border(1.5.dp, marks.color(i), CircleShape), contentAlignment = Alignment.Center) {
            StopNumber(i + 1, marks.color(i))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            StopName(i, c.label(), marks, c.preferred)
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow {
                Txt(
                    listOf(c.maxKw?.let { Fmt.n(it) + " kW" } ?: stringResource(R.string.route_kw_unknown), "${arrive.text()} → ${Fmt.pct(st.departSoc)}").joinToString(" · "),
                    size = 12, color = if (arrive.low) p.yellow else p.muted, maxLines = lines, modifier = Modifier.padding(end = 12.dp).align(Alignment.CenterVertically),
                )
                app.plumen.ui.NearbyLine(c.nearby(), Modifier.align(Alignment.CenterVertically))
            }
            Txt(Fmt.duration(st.chargeMin * 60L) + " · " + stringResource(R.string.route_about, Fmt.money(st.cost)), size = 12, color = p.dim, maxLines = lines)
            if (st.more) Txt(stringResource(R.string.route_stop_more), size = 12, color = p.muted)
        }
        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
    }
}

/** Destination search, start, battery, reserve and charge level, then plan. */
@Composable
private fun PlanSheet(
    vm: MainViewModel, electric: Boolean, pure: Boolean, withConditions: ((Boolean) -> Unit) -> Unit, initial: Found? = null, initialFailed: Int? = null, initialQuery: String? = null,
    recent: List<Found>, onRecent: (List<Found>) -> Unit, onDismiss: () -> Unit, onPlanned: (Planned) -> Unit,
) {
    val p = P.c
    val scope = rememberCoroutineScope()
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val evaluation by vm.evaluation.collectAsStateWithLifecycle()
    val s = status
    var query by rememberSaveable { mutableStateOf(initial?.name ?: initialQuery ?: "") }
    var dest by remember { mutableStateOf(initial) }
    var minArrive by rememberSaveable { mutableStateOf(settings.routeMinArrive.coerceIn(ARRIVE.first(), ARRIVE.last())) }
    var maxCharge by rememberSaveable { mutableStateOf(settings.routeMaxCharge.coerceIn(CHARGE.first(), CHARGE.last())) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(initialFailed) }
    val now = System.currentTimeMillis() / 1000
    val own = remember(evaluation, s?.outsideTemp) { evaluation.use(s?.outsideTemp, now) }
    var networks by rememberSaveable { mutableStateOf(false) }
    val consumption = own?.per100 ?: DEFAULT_CONSUMPTION

    Sheet(stringResource(R.string.route_plan_title), onDismiss) {
        SectionLabel(stringResource(R.string.route_destination))
        AddressSearch(
            query, { query = it; dest = null; failed = null }, picked = dest != null,
            near = s?.latitude?.let { la -> s.longitude?.let { lo -> la to lo } },
            shareHint = initialQuery != null && query == initialQuery,
        ) { f -> dest = f; query = f.name; failed = null }
        if (query.isEmpty() && recent.isNotEmpty()) RecentList(
            recent, onPick = { f -> dest = f; query = f.name; failed = null }, onRemove = { f -> onRecent(recent - f) }, onClear = { onRecent(emptyList()) },
        )
        Spacer(Modifier.height(14.dp))
        SheetCard {
            row { SheetLine(stringResource(R.string.route_start), stringResource(R.string.route_current_location), icon = Ic.pin) }
            if (electric) row { SheetLine(stringResource(R.string.route_battery_now), Fmt.pct(s?.soc) + " · " + stringResource(R.string.route_live), icon = Ic.battery) }
        }
        if (electric) {
            Spacer(Modifier.height(14.dp))
            NetworkRow(settings.preferredNetworks) { networks = true }
            Spacer(Modifier.height(14.dp))
            var few by remember { mutableStateOf(app.plumen.tmpPage.contains("few")) }
            Txt(stringResource(R.string.route_stops), size = 13, color = p.muted, modifier = Modifier.padding(bottom = 6.dp))
            app.plumen.ui.Segmented(listOf(false to tt("Fastest", "Schnellste", "Le plus rapide"), true to tt("Fewer stops", "Weniger Stopps", "Moins d'arrêts")), few) { few = it }
            Spacer(Modifier.height(14.dp))
            StepSlider(stringResource(R.string.route_arrive_min), minArrive, ARRIVE, { "$it %" }) { minArrive = it }
            Spacer(Modifier.height(6.dp))
            if (few) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Txt(stringResource(R.string.route_charge_max), size = 13, color = p.muted, modifier = Modifier.weight(1f))
                    Txt(tt("as needed", "nach Bedarf", "selon le besoin"), size = 18, color = p.muted)
                }
                Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)).background(if (p.dark) p.surface else Color(0xFFD5D9DF))) }
            } else StepSlider(stringResource(R.string.route_charge_max), maxCharge, CHARGE, { "$it %" }) { maxCharge = it }
            if (!few && settings.preferredNetworks.isNotEmpty() && maxCharge < app.plumen.route.RoutePlanner.MORE_SOC)
                Txt(stringResource(R.string.route_charge_more_sub), size = 12, color = p.dim, modifier = Modifier.padding(start = 4.dp, end = 4.dp))
            Row(Modifier.padding(top = 6.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.thermo, null, tint = p.dim, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                val per100 = Fmt.use(consumption) + " " + app.plumen.data.Units.distance.useLong
                Txt(
                    if (own != null && s?.outsideTemp != null) stringResource(R.string.route_consumption, Fmt.n(s?.outsideTemp, 0) + " °C", per100)
                    else stringResource(R.string.route_consumption_default, per100),
                    size = 12, color = p.dim,
                )
            }
        }
        if (pure) {
            Spacer(Modifier.height(14.dp))
            ConditionsSwitch(settings.routeWeather) { on -> vm.update { it.copy(routeWeather = on, routeWeatherAsked = true) } }
        }
        failed?.let { f -> Txt(stringResource(f), size = 12, color = p.yellow, modifier = Modifier.padding(top = 10.dp, start = 4.dp)) }
        Spacer(Modifier.height(16.dp))
        val from = s?.latitude?.let { la -> s.longitude?.let { lo -> la to lo } }
        PButton(stringResource(R.string.route_plan), Modifier.fillMaxWidth(), icon = Ic.route, enabled = dest != null && from != null && !busy, busy = busy) {
            val d = dest ?: return@PButton
            val (la, lo) = from ?: return@PButton
            // The next route starts with the same levels.
            if (electric) vm.update { it.copy(routeMinArrive = minArrive, routeMaxCharge = maxCharge) }
            withConditions { on ->
                busy = true; failed = null
                scope.launch {
                    val result = planTrip(la, lo, d, planInput(vm, settings, s, minArrive, maxCharge, own), electric, vm.useAt(on, own))
                    busy = false
                    result.onSuccess(onPlanned).onFailure { failed = R.string.route_failed }
                }
            }
        }
    }
    if (networks) NetworkSheet(settings.preferredNetworks, { v -> vm.update { it.copy(preferredNetworks = v) } }) { networks = false }
}

/** The preferred charging networks in one line, to be changed in their own sheet: the destination stays. */
@Composable
internal fun NetworkRow(chosen: Set<String>, onChange: () -> Unit) {
    val p = P.c
    // In the order of the sheet, where they are chosen.
    val all = Chargers.NETWORKS.filter { it in chosen }
    val names = if (all.isEmpty()) stringResource(R.string.route_networks_none) else all.take(2).joinToString(", ") + if (all.size > 2) " +${all.size - 2}" else ""
    SheetCard {
        row {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.star, null, tint = p.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(stringResource(R.string.pref_networks), size = 13, color = p.muted)
                    Txt(names, size = 15, color = if (all.isEmpty()) p.dim else p.text)
                }
                Spacer(Modifier.width(8.dp))
                app.plumen.ui.Chip(stringResource(R.string.route_networks_change), false, onClick = onChange)
            }
        }
    }
}

/** The preferred charging networks, the same sheet in Settings and in the route planner. */
@Composable
internal fun NetworkSheet(chosen: Set<String>, onChosen: (Set<String>) -> Unit, onDismiss: () -> Unit) = Sheet(stringResource(R.string.pref_networks), onDismiss) {
    app.plumen.ui.ChipFlow {
        Chargers.NETWORKS.forEach { n ->
            val on = n in chosen
            app.plumen.ui.Chip(n, on) { onChosen(if (on) chosen - n else chosen + n) }
        }
    }
    Txt(stringResource(R.string.route_first_sub), size = 12, color = P.c.dim, modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp))
}

/** The levels to choose from (%): on arrival, and when charging. */
private val ARRIVE = (5..40 step 5).toList()
private val CHARGE = (50..100 step 5).toList()

private suspend fun planInput(vm: MainViewModel, settings: app.plumen.data.AppSettings, s: app.plumen.domain.VehicleStatus?, minArrive: Int, maxCharge: Int, own: Stats.OwnUse?) = PlanInput(
    startSoc = s?.soc ?: 50.0, minArriveSoc = minArrive, maxChargeSoc = maxCharge,
    capacityKwh = own?.packKwh ?: vm.repo.capacityKwh ?: 50.0, consumption = own?.per100 ?: DEFAULT_CONSUMPTION,
    dcPrice = settings.dcPrice, preferred = settings.preferredNetworks, homePrice = app.plumen.domain.Pricing.typical(settings),
    startOdo = s?.odometerKm?.takeIf { s.soc != null },
    // Only needed when some networks are preferred.
    prices = if (settings.preferredNetworks.isEmpty()) emptyList() else vm.repo.networkPrices(),
    otherPrice = app.plumen.route.NetworkPrices.foreign(settings.dcPrice, settings.currency),
)

/** Name shown for a saved place: Home and Work from the app texts, own places as typed. */
@Composable
internal fun placeName(p: MyPlace): String = when (p.kind) {
    PlaceKind.HOME -> stringResource(R.string.place_home)
    PlaceKind.WORK -> stringResource(R.string.place_work)
    PlaceKind.CUSTOM -> p.name
}

internal fun placeIcon(k: PlaceKind) = when (k) { PlaceKind.HOME -> Ic.home; PlaceKind.WORK -> Ic.work; PlaceKind.CUSTOM -> Ic.pin }

/** kWh/100 km when there are not enough own trips yet. */
private const val DEFAULT_CONSUMPTION = 18.0

/** The own consumption at another temperature, or null when hills and weather are off. */
private fun MainViewModel.useAt(on: Boolean, own: Stats.OwnUse?): ((Double) -> Double?)? {
    if (!on) return null
    if (own == null) return { null }
    val all = evaluation.value; val now = System.currentTimeMillis() / 1000
    val known = HashMap<Int, Double?>()
    return { t -> known.getOrPut(t.roundToInt()) { all.use(t, now)?.per100 } }
}

@Composable
private fun conditionsText(l: ConditionsLine, fahrenheit: Boolean): String {
    val why = l.reasons.map { r ->
        when (r) {
            Influence.Reason.HEADWIND -> stringResource(R.string.route_air_headwind)
            Influence.Reason.TAILWIND -> stringResource(R.string.route_air_tailwind)
            Influence.Reason.UPHILL -> stringResource(R.string.route_air_uphill)
            Influence.Reason.DOWNHILL -> stringResource(R.string.route_air_downhill)
            Influence.Reason.TEMPERATURE -> stringResource(R.string.route_air_temp, app.plumen.weather.WeatherClient.format(l.tempC, fahrenheit).replace(' ', '\u00a0'))
        }
    }.joinToString(", ")
    val text = if (l.ofUse) (if (l.more) R.string.route_air_uses_more else R.string.route_air_uses_less) else if (l.more) R.string.route_air_more else R.string.route_air_less
    return stringResource(text, l.percent, why)
}

@Composable
internal fun ConditionsSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!on) }.padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(stringResource(R.string.route_air), size = 15)
            Txt(stringResource(R.string.route_air_sub), size = 12, color = P.c.muted)
        }
        Spacer(Modifier.width(12.dp))
        PSwitch(on, onChange = onChange)
    }
}

/** Asked once, before the first route: may points along the way go to Open-Meteo? Closing it means no. */
@Composable
internal fun ConditionsQuestion(onAnswer: (Boolean) -> Unit) = androidx.compose.ui.window.Dialog({ onAnswer(false) }) { ConditionsCard(onAnswer) }

@Composable
internal fun ConditionsCard(onAnswer: (Boolean) -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border, shape).verticalScroll(rememberScrollState()).padding(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Ic.map, null, tint = p.active, modifier = Modifier.size(22.dp))
            Icon(Ic.cloudSun, null, tint = p.active, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(R.string.route_air_ask), size = 18, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Txt(stringResource(R.string.route_air_ask_text), size = 14, color = p.muted)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.st_notes_no), Modifier.weight(1f)) { onAnswer(false) }
            PButton(stringResource(R.string.route_air_use), Modifier.weight(1f), main = true) { onAnswer(true) }
        }
    }
}

/** The route to [dest], ready to use. The stations along it are loaded afterwards, see [stationsAlong]. */
private suspend fun planTrip(lat: Double, lon: Double, dest: Found, input: PlanInput, electric: Boolean, useAt: ((Double) -> Double?)?): Result<Planned> = runCatching {
    val road = Routing.road(lat, lon, dest.lat, dest.lon) ?: throw java.io.IOException("no route")
    if (useAt == null || road.km < RouteWeather.MIN_KM) return@runCatching Planned.start(road, input, dest, electric)
    // Waited for before anything is shown, so the level never jumps afterwards.
    val found = RouteWeather.load(Http.client, road, System.currentTimeMillis() / 1000)
        ?: return@runCatching Planned.start(road, input, dest, electric, Conditions.Missing)
    val (energy, influence) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { RouteWeather.energy(road, input.consumption, found, useAt) }
    Planned.start(road, input.copy(energy = energy), dest, electric, Conditions.Counted(influence))
}.onFailure { if (it is CancellationException) throw it }

/** The fast chargers along the route; throws when no server answered, so that is never "none found". */
private suspend fun stationsAlong(pl: Planned, files: app.plumen.car.ChargerFiles): List<Candidate> {
    val road = pl.plan.road
    val found = Chargers(Http.client, files).alongRoute(road.points)
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val fine = Routing.sample(road.points, 0.5)
        // Along the road first: which side a station is on matters, the other one can be a long way.
        val at = found.associateWith { Routing.project(fine, it.lat, it.lon) }
        Chargers.places(found) { c -> Routing.side(road.points, at.getValue(c).first, c.lat, c.lon) }.map { c ->
            val liked = Chargers.matches(c.operator, pl.input.preferred)
            val (along, off) = Routing.project(fine, c.lat, c.lon)
            // Way there and back, roads are about a third longer than the straight line.
            Candidate(c.copy(preferred = liked), along, off * 2 * 1.3)
        }
    }
}

/** One stop: the chosen station and the alternatives; another choice plans the rest again. */
@Composable
private fun StopSheet(pl: Planned, index: Int, onDismiss: () -> Unit, done: Boolean, arrive: Arrival, onDone: (Boolean) -> Unit, choices: List<Choice>?, onPick: (Candidate) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val st = pl.plan.stops[index]
    Sheet(stringResource(R.string.route_stop_title, index + 1), onDismiss) {
        Txt(
            st.at.charger.label() + " · " + arrive.text() + " → " + Fmt.pct(st.departSoc) + " · " + Fmt.duration(st.chargeMin * 60L) +
                " · " + stringResource(R.string.route_about, Fmt.money(st.cost)),
            size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (done) {
            Spacer(Modifier.height(14.dp))
            PButton(stringResource(R.string.route_restore), Modifier.fillMaxWidth(), icon = Ic.refresh) { onDone(false) }
            return@Sheet
        }
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.route_alternatives))
        SheetCard {
            (listOf(st.at to null) + choices.orEmpty().map { it.at to it.minutes }).forEach { (c, minutes) ->
                row {
                    val selected = c == st.at
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = !selected) { onPick(c) }.padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(c.charger.label(), size = 15, maxLines = 1)
                            Txt(
                                listOfNotNull(
                                    c.charger.maxKw?.let { Fmt.n(it) + " kW" } ?: stringResource(R.string.route_kw_unknown),
                                    minutes?.let { if (it == 0) stringResource(R.string.route_same_time) else (if (it > 0) "+" else "\u2212") + Fmt.durationShort(kotlin.math.abs(it) * 60L) },
                                    if (c.charger.preferred) stringResource(R.string.route_preferred) else null,
                                ).joinToString(" · "),
                                size = 12, color = p.muted, maxLines = 1,
                            )
                            app.plumen.ui.NearbyLine(c.charger.nearby(), Modifier.padding(top = 5.dp), words = selected)
                        }
                        if (selected) Txt(stringResource(R.string.selected), size = 13, color = p.active, weight = FontWeight.SemiBold)
                    }
                }
            }
            if (choices == null) row { Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { DotSpinner(20.dp, p.gold) } }
        }
        if ((listOf(st.at) + choices.orEmpty().map { it.at }).any { it.charger.near != 0 }) Txt(stringResource(R.string.near_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        Txt(stringResource(R.string.route_replan_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        Spacer(Modifier.height(14.dp))
        val app = remember(st.at) { NetworkApps.installed(ctx, st.at.charger) }
        if (app != null) {
            PButton(stringResource(R.string.route_open_app, app), Modifier.fillMaxWidth(), icon = Ic.link) { NetworkApps.open(ctx, app) }
            Spacer(Modifier.height(8.dp))
        }
        PButton(stringResource(R.string.route_done_mark), Modifier.fillMaxWidth(), icon = Ic.check) { onDone(true) }
    }
}

/** Where the car lies on the tilted map, as a fraction of its height: low, but above the panel of a planned route. */
private const val LOW = 0.68f
private const val ABOVE_PANEL = 0.34f

/** Switches between the map from above and the tilted one; it names the view it leads to. */
@Composable
private fun DepthButton(deep: Boolean, onClick: () -> Unit) {
    val p = P.c
    val says = stringResource(if (deep) R.string.map_to_2d else R.string.map_to_3d)
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(p.card).border(1.5.dp, if (deep) p.active else p.border, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // Has to fit into the circle, whatever the text size of the phone.
        val size = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toSp() }
        androidx.compose.material3.Text(if (deep) "2D" else "3D", Modifier.clearAndSetSemantics { contentDescription = says }, fontSize = size, fontWeight = FontWeight.Bold, color = if (deep) p.active else p.text, maxLines = 1)
    }
}

/** Points north while the map is turned away from it; a tap turns the map back. */
@Composable
private fun Compass(map: app.plumen.ui.MapState, modifier: Modifier, onClick: () -> Unit) {
    val p = P.c
    if (!map.turned) return
    Box(
        modifier.size(48.dp).clip(CircleShape).background(p.card).border(1.5.dp, p.border, CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val says = stringResource(R.string.map_north)
        androidx.compose.foundation.Canvas(Modifier.size(22.dp).graphicsLayer { rotationZ = -map.bearing.toFloat() }.semantics { contentDescription = says }) {
            val w = size.width / 24; val m = size.width / 2
            fun half(tip: Float, color: Color) = drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(m, m + tip * w); lineTo(m + 4 * w, m); lineTo(m - 4 * w, m); close() }, color)
            half(-10f, Color(0xFFE5534B)); half(10f, p.muted)
        }
    }
}

/** The map with car, chargers, route, numbered stops and destination. */
@Composable
private fun CarMap(
    map: app.plumen.ui.MapState, again: kotlinx.coroutines.flow.Flow<*>, car: MapPoint?, chargers: List<Charger>, planned: Planned?, done: Set<Int>,
    picked: Charger?, onCharger: (Charger) -> Unit, onTap: () -> Unit, toCar: Int, toPicked: Int, overview: Int, topBar: Int, covered: Int, credit: Int, mark: @Composable (bearing: Double, tilt: Double, moving: Boolean) -> Pair<String, Bitmap>, deep: Boolean, houses: Boolean, toward: Double?, onStop: (Int) -> Unit,
    tapped: app.plumen.ui.MapPlace?, onPlace: (app.plumen.ui.MapPlace) -> Unit, dropped: MapPoint?, onLongPress: (MapPoint) -> Unit, modifier: Modifier,
) {
    val p = P.c
    val ctx = LocalContext.current
    // Centre on the car once it is known; fit the whole route into what the panel leaves free.
    var centred by remember { mutableStateOf(false) }
    LaunchedEffect(car, centred, map.ready) { if (map.ready && car != null && !centred) { map.show(car, 12.0); if (deep) map.look(car, toward, LOW); centred = true } }
    // Map tab tapped again: back to the car, a planned route stays.
    val carNow = androidx.compose.runtime.rememberUpdatedState(car)
    val towardNow = androidx.compose.runtime.rememberUpdatedState(toward)
    val still = app.plumen.ui.rememberAnimationsOff()
    LaunchedEffect(again, still, planned == null) {
        again.collect { carNow.value?.let { if (map.deep) map.look(it, towardNow.value, if (planned == null) LOW else ABOVE_PANEL, animate = !still) else map.show(it, animate = !still) } }
    }
    // Its round button also comes close again.
    LaunchedEffect(toCar) { if (toCar > 0) carNow.value?.let { if (map.deep) map.look(it, towardNow.value, if (planned == null) LOW else ABOVE_PANEL, animate = !still) else map.show(it, 14.0, animate = !still) } }
    LaunchedEffect(toPicked) { if (toPicked > 0) picked?.let { map.bring(MapPoint(it.lat, it.lon), 0.28f, animate = !still) } }
    // Once for each planning run and each way back from the tilted view. The panel grows when the stops arrive: then again, unless somebody has moved the map since.
    var fitFor by remember { mutableStateOf<Pair<Any, Int>?>(null) }
    LaunchedEffect(planned?.run, map.ready, overview, topBar, covered, credit) {
        val route = planned?.takeIf { map.ready && covered > 0 } ?: return@LaunchedEffect
        val now = route.run to overview
        if (fitFor == now) {
            // The panel may still be growing.
            delay(200)
            if (!map.fitted) return@LaunchedEffect
        }
        fitFor = now
        map.fit(route.plan.road.points.map { MapPoint(it.lat, it.lon) }, MapFree.of(map.size, map.density, topBar, covered, credit), animate = !still)
    }
    // Above its sheet.
    LaunchedEffect(tapped) { tapped?.let { map.bring(MapPoint(it.lat, it.lon), 0.28f, animate = !still) } }
    // A long press anywhere drops a pin; the map moves so that it is in view.
    LaunchedEffect(dropped, map.ready) { if (map.ready) dropped?.let { map.show(it, animate = !still) } }
    val ring = p.active.toArgb(); val gold = p.gold.toArgb(); val dim = p.dim.toArgb()
    val paper = p.card.toArgb(); val ink = p.text.toArgb()
    val pinDark = Color(0xFF121418).toArgb()
    val plan = planned?.plan
    val ground = mapGround(p.dark)
    val green = if (p.dark) 0xFF4ADE80.toInt() else 0xFF3FBF6F.toInt()
    // A new route draws itself once.
    var part by remember(planned?.run) { mutableStateOf(if (planned == null || still) 1f else 0f) }
    LaunchedEffect(planned?.run) { if (part < 1f) animate(0f, 1f, animationSpec = tween(1000, delayMillis = 200)) { v, _ -> part = v } }
    val way = remember(plan) { plan?.road?.points.orEmpty().map { MapPoint(it.lat, it.lon) } }
    val lines = remember(way, part, ring, ground) { if (way.size < 2) emptyList() else wayLines(way.first(part), ring, ground) }
    // The picked station springs up to twice its size, the last one goes back at once.
    val grown = remember(picked) { Animatable(if (still || picked == null) 1f else 0.5f) }
    LaunchedEffect(picked) { grown.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 400f)) }
    // Later ones lie on top. The colours are part of the names: another theme needs new pictures.
    val stop = androidx.compose.runtime.rememberUpdatedState(onStop)
    val charger = androidx.compose.runtime.rememberUpdatedState(onCharger)
    val others = remember(plan, done, chargers, picked, grown.value, ring, gold, paper, ink, ground) {
        val look = "$ring.$gold.$paper.$ink.$ground"
        val pictures = mutableMapOf<String, Bitmap>()
        fun pin(at: MapPoint, name: String, y: Float = 0.5f, size: Float = 1f, onClick: (() -> Unit)? = null, draw: () -> Bitmap) =
            MapPin(at, "$name.$look", pictures.getOrPut(name, draw), y = y, size = size, onClick = onClick)
        buildList {
            plan?.stops?.forEachIndexed { i, st ->
                val color = if (i in done) dim else ring
                add(pin(MapPoint(st.at.charger.lat, st.at.charger.lon), "stop${i + 1}.$color", onClick = { stop.value(i) }) { pin(ctx, paper, color, color, null, "${i + 1}") })
            }
            plan?.road?.points?.lastOrNull()?.let { add(pin(MapPoint(it.lat, it.lon), "end") { spot(ctx, 13f, ring, ground, ground, FLAG) }) }
            // Preferred networks have an edge in the active colour.
            chargers.filter { it != picked }.sortedBy { it.preferred }.forEach { c ->
                add(pin(MapPoint(c.lat, c.lon), if (c.preferred) "preferred" else "charger", onClick = { charger.value(c) }) { spot(ctx, 10f, green, if (c.preferred) ring else ground, ground, BOLT) })
            }
            picked?.takeIf { it in chargers }?.let { c ->
                val at = MapPoint(c.lat, c.lon)
                add(pin(at, "picked", size = grown.value, onClick = { charger.value(c) }) { spot(ctx, 20f, ring, ground, ground, BOLT) })
                c.maxKw?.let { kw -> Fmt.n(kw) + " kW" }?.let { text -> add(pin(at, "kw.$text", y = 2.3f) { label(ctx, text, ring, ground) }) }
            }
        }
    }
    val drop = remember(dropped, gold) { dropped?.let { MapPin(it, "dropped.$gold", dropPin(ctx, gold, pinDark), y = DROP_TIP) } }
    // The car looks the way it stands while the map turns below it. A new picture for each step, so apart from the others.
    val step by remember(map) { androidx.compose.runtime.derivedStateOf { Math.round(map.bearing) to Math.round(map.tilt) } }
    val sign = mark(step.first.toDouble(), step.second.toDouble(), map.moving)
    val large = remember(tapped, p.dark) { tapped?.let { t -> t.sort?.icon?.let { MapPin(MapPoint(t.lat, t.lon), "large.${it.key}.$ground", app.plumen.ui.placePicture(ctx, it, p.dark, 16f)) } } }
    val pins = remember(others, car, sign, drop, large) { others + listOfNotNull(car?.let { MapPin(it, sign.first, sign.second) }, large, drop) }
    val pictures = remember(p.dark) { app.plumen.ui.placePictures(ctx, p.dark) }
    VectorMap(map, lines, pins, modifier, deep = true, houses = houses, places = pictures, onPlace = onPlace, onLongPress = onLongPress, onTap = onTap)
}

internal const val BOLT = "M13 2L4 14h7l-1 8 9-12h-7z"

/** Where the tip of the drop pin is, as a fraction of its height (path y 14.5 of 24, drawn from y 2.5). */
internal const val DROP_TIP = 12f / 13f

/** Gold teardrop pin with a dark dot, as in the map tab icon. */
internal fun dropPin(ctx: Context, gold: Int, dot: Int): Bitmap = mapBitmap(ctx, 30f, 30f * 13f / 9f) { c ->
    // Path box: x 7.8..16.2, y 3.5..14.5; drawn into x 7.5..16.5, y 2.5..15.5 (with stroke room).
    val sc = c.width / 9f
    c.scale(sc, sc); c.translate(-7.5f, -2.5f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val pth = androidx.core.graphics.PathParser.createPathFromPathData(Ic.DROP_PIN)
    paint.color = gold; c.drawPath(pth, paint)
    paint.style = Paint.Style.STROKE; paint.strokeWidth = 0.6f; paint.color = dot; paint.strokeJoin = Paint.Join.ROUND
    c.drawPath(pth, paint)
    paint.style = Paint.Style.FILL; c.drawCircle(12f, 7.6f, 1.6f, paint)
}
private const val FLAG = "M5 21V4M5 4h11l-2 4 2 4H5"

/** Round pin: [fill] inside, [ringColor] border, and either a line icon ([path], 24-unit) or a number in [glyph] colour. */
private fun pin(ctx: Context, fill: Int, ringColor: Int, glyph: Int, path: String?, text: String?): Bitmap = mapBitmap(ctx, 30f, 30f) { c ->
    val d = ctx.resources.displayMetrics.density
    val r = c.width / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = fill; c.drawCircle(r, r, r - d, paint)
    paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d; paint.color = ringColor
    c.drawCircle(r, r, r - 1.5f * d, paint)
    if (path != null) {
        val pth = androidx.core.graphics.PathParser.createPathFromPathData(path)
        val scale = 16 * d / 24f
        c.save(); c.translate(r - 12 * scale, r - 12 * scale); c.scale(scale, scale)
        paint.strokeWidth = 2.2f; paint.strokeJoin = Paint.Join.ROUND; paint.strokeCap = Paint.Cap.ROUND; paint.color = glyph
        c.drawPath(pth, paint)
        c.restore()
    }
    if (text != null) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = glyph; textSize = 13 * d; textAlign = Paint.Align.CENTER; isFakeBoldText = true
        }
        c.drawText(text, r, r - (tp.descent() + tp.ascent()) / 2, tp)
    }
}

/** A filled circle with a line icon ([path], 24-unit); [radius] in dp without its edge. */
private fun spot(ctx: Context, radius: Float, fill: Int, edge: Int, glyph: Int, path: String): Bitmap = mapBitmap(ctx, 2 * radius + 5f, 2 * radius + 5f) { c ->
    val d = ctx.resources.displayMetrics.density
    val r = c.width / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = edge; c.drawCircle(r, r, r, paint)
    paint.color = fill; c.drawCircle(r, r, radius * d, paint)
    val scale = radius * 1.15f * d / 24f
    c.translate(r - 12 * scale, r - 12 * scale); c.scale(scale, scale)
    paint.color = glyph; paint.style = Paint.Style.FILL_AND_STROKE; paint.strokeWidth = 2f; paint.strokeJoin = Paint.Join.ROUND; paint.strokeCap = Paint.Cap.ROUND
    c.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(path), paint)
}

/** Short text with an edge around its letters. */
private fun label(ctx: Context, text: String, ink: Int, edge: Int): Bitmap {
    val d = ctx.resources.displayMetrics.density
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * d * ctx.resources.configuration.fontScale; textAlign = Paint.Align.CENTER; isFakeBoldText = true; strokeJoin = Paint.Join.ROUND; strokeWidth = 4 * d }
    return mapBitmap(ctx, paint.measureText(text) / d + 6f, (paint.descent() - paint.ascent()) / d + 2f) { c ->
        val y = c.height / 2f - (paint.descent() + paint.ascent()) / 2
        paint.style = Paint.Style.STROKE; paint.color = edge; c.drawText(text, c.width / 2f, y, paint)
        paint.style = Paint.Style.FILL; paint.color = ink; c.drawText(text, c.width / 2f, y, paint)
    }
}

/** Hands a place to the navigation app chosen in the settings, else to any app that opens "geo:" links. */
private fun openNav(ctx: Context, lat: Double, lon: Double, name: String, pkg: String) {
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(name)})")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    val chosen = pkg.isNotEmpty() && runCatching { ctx.startActivity(Intent(intent).setPackage(pkg)) }.isSuccess
    if (!chosen) runCatching { ctx.startActivity(intent) }
}

@Composable internal fun tt(en: String, de: String, fr: String) = when (androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language) { "de" -> de; "fr" -> fr; else -> en }
private const val N = "\u00a0"

@Composable internal fun TmpCompare(same: Boolean) {
    val back = app.plumen.tmpPage.contains("back")
    val p = P.c; val shape = RoundedCornerShape(14.dp)
    if (same) Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 6.dp)) {
        Icon(Ic.check, null, tint = p.muted, modifier = Modifier.padding(top = 3.dp).size(15.dp)); Spacer(Modifier.width(6.dp))
        Txt(tt("Fewer stops makes no difference here.", "Weniger Stopps bringt hier nichts.", "Moins d'arrêts ne change rien ici."), size = 13, color = p.muted)
    } else Row(Modifier.padding(top = 2.dp, bottom = 6.dp).fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.border, shape).clickable {}.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt(if (back) tt("Fastest: 4 instead of 3 stops", "Schnellste: 4 statt 3 Stopps", "Le plus rapide$N: 4 arrêts au lieu de 3") else tt("Fewer stops: 3 instead of 4", "Weniger Stopps: 3 statt 4", "Moins d'arrêts$N: 3 au lieu de 4"), size = 14, weight = FontWeight.SemiBold)
            Txt(if (back) tt("≈${N}17${N}min shorter", "≈${N}17${N}min kürzer", "≈${N}17${N}min de moins") else tt("≈${N}17${N}min longer", "≈${N}17${N}min länger", "≈${N}17${N}min de plus"), size = 13, color = p.muted)
        }
        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable internal fun TmpHint() {
    val page = app.plumen.tmpPage; val p = P.c; val shape = RoundedCornerShape(14.dp)
    if (page.startsWith("nah_undo")) Column(Modifier.padding(bottom = 10.dp)) {
        Txt(tt("Changed: nearer station, ≈${N}6${N}min longer.", "Umgeplant: nähere Station, ≈${N}6${N}min länger.", "Modifié$N: borne plus proche, ≈${N}6${N}min de plus."), size = 13, color = p.muted)
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.undo), Modifier.fillMaxWidth(), compact = true) {}
    }
    val none = page.startsWith("nah_none")
    val view = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(800); view.bringIntoView() }
    if (page.startsWith("nah_card") || none) Column(Modifier.bringIntoViewRequester(view).padding(bottom = 10.dp).fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.border, shape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(tt("Battery gets low before your next stop", "Akku wird knapp vor deinem nächsten Stopp", "Batterie faible avant votre prochain arrêt"), size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp)); app.plumen.ui.CloseButton {}
        }
        Spacer(Modifier.height(4.dp))
        if (none) Txt(tt("≈${N}7${N}% at Ladepark Nord. No nearer station on your route. Drive a little slower.", "≈${N}7${N}% bei Ladepark Nord. Keine nähere Station auf deiner Route. Fahr etwas langsamer.", "≈${N}7${N}% à Ladepark Nord. Aucune borne plus proche sur votre itinéraire. Roulez un peu moins vite."), size = 13, color = p.muted)
        else {
            Txt(tt("≈${N}7${N}% at Ladepark Nord. This one is nearer:", "≈${N}7${N}% bei Ladepark Nord. Diese ist näher:", "≈${N}7${N}% à Ladepark Nord. Celle-ci est plus proche$N:"), size = 13, color = p.muted)
            Spacer(Modifier.height(10.dp))
            StopName(9, "Rasthof Eichental", StopsDone.Marks(null, 0), true)
            Txt("Musterstrom · 300${N}kW · " + tt("in 62${N}km", "in 62${N}km", "dans 62${N}km"), size = 12, color = p.muted)
            Txt(tt("≈${N}16${N}% on arrival · ≈${N}6${N}min longer", "≈${N}16${N}% bei Ankunft · ≈${N}6${N}min länger", "≈${N}16${N}% à l'arrivée · ≈${N}6${N}min de plus"), size = 12, color = p.text)
            Spacer(Modifier.height(10.dp))
            PButton(stringResource(R.string.route_change_stop), Modifier.fillMaxWidth(), compact = true) {}
        }
    }
}

internal fun tmpNote(ctx: android.content.Context, page: String) {
    val l = androidx.core.app.LocaleManagerCompat.getApplicationLocales(ctx)[0]?.language ?: "en"
    fun t(en: String, de: String, fr: String) = when (l) { "de" -> de; "fr" -> fr; else -> en }
    val pi = android.app.PendingIntent.getActivity(ctx, 991, android.content.Intent(ctx, app.plumen.MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
    val none = page.contains("none")
    if (page.contains("after")) { app.plumen.sync.Notifier.show(ctx, app.plumen.sync.Notifier.CH_CHARGING, 992, t("Changed: nearer station", "Umgeplant: nähere Station", "Modifié$N: borne plus proche"),
        t("Rasthof Eichental instead of Ladepark Nord, ≈${N}6${N}min longer.", "Rasthof Eichental statt Ladepark Nord, ≈${N}6${N}min länger.", "Rasthof Eichental au lieu de Ladepark Nord, ≈${N}6${N}min de plus."), ctx.getString(R.string.undo) to pi, tab = "map"); return }
    app.plumen.sync.Notifier.show(ctx, app.plumen.sync.Notifier.CH_CHARGING, 992, t("Battery gets low before your next stop", "Akku wird knapp vor deinem nächsten Stopp", "Batterie faible avant votre prochain arrêt"),
        if (none) t("≈${N}7${N}% at Ladepark Nord. No nearer station on your route. Drive a little slower.", "≈${N}7${N}% bei Ladepark Nord. Keine nähere Station auf deiner Route. Fahr etwas langsamer.", "≈${N}7${N}% à Ladepark Nord. Aucune borne plus proche sur votre itinéraire. Roulez un peu moins vite.")
        else t("≈${N}7${N}% at Ladepark Nord. Rasthof Eichental is nearer: ≈${N}16${N}%, ≈${N}6${N}min longer.", "≈${N}7${N}% bei Ladepark Nord. Rasthof Eichental ist näher: ≈${N}16${N}%, ≈${N}6${N}min länger.", "≈${N}7${N}% à Ladepark Nord. Rasthof Eichental est plus proche$N: ≈${N}16${N}%, ≈${N}6${N}min de plus."),
        if (none) null else t("Open in Waze", "In Waze öffnen", "Ouvrir dans Waze") to pi, tab = "map")
}

/** Android Auto, drawn after the template: 800 x 400. */
@Composable private fun TmpAuto() {
    val dark = P.c.dark; val none = app.plumen.tmpPage.contains("none")
    val fg = if (dark) Color.White else Color(0xFF16181C); val sub = if (dark) Color(0xFFB5BAC1) else Color(0xFF5C626B)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 200.dp)) {
        val u = maxWidth / 800
        @Composable fun T(s: String, size: Int, c: Color, bold: Boolean = false) = androidx.compose.material3.Text(s, color = c, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (u * size).toSp() }, lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (u * (size + 6)).toSp() }, fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal)
        Column(Modifier.fillMaxWidth().height(u * 400).background(if (dark) Color(0xFF3B3D41) else Color(0xFFE3E5E8)).padding(u * 24)) {
            T("←   P.Lumen", 28, fg); Spacer(Modifier.height(u * 46))
            T(tt("Battery gets low before your next stop", "Akku wird knapp vor deinem nächsten Stopp", "Batterie faible avant votre prochain arrêt"), 28, fg, true); Spacer(Modifier.height(u * 8))
            T(tt("≈ 7 % at Ladepark Nord", "≈ 7 % bei Ladepark Nord", "≈ 7 % à Ladepark Nord"), 24, Color(0xFFF0C04A).let { if (dark) it else Color(0xFF9A6B00) })
            T(if (none) tt("No nearer station. Drive a little slower.", "Keine nähere Station. Fahr etwas langsamer.", "Aucune borne plus proche. Roulez moins vite.") else tt("Rasthof Eichental: ≈ 16 %, ≈ 6 min longer", "Rasthof Eichental: ≈ 16 %, ≈ 6 min länger", "Rasthof Eichental$N: ≈ 16 %, ≈ 6 min de plus"), 24, sub)
            Spacer(Modifier.weight(1f))
            if (!none) Box(Modifier.fillMaxWidth().height(u * 64).clip(RoundedCornerShape(u * 32)).background(if (dark) Color(0xFFF0C04A) else Color(0xFF3D8FE0)), contentAlignment = Alignment.Center) { T(stringResource(R.string.route_open_in, "Waze"), 24, Color(0xFF16181C), true) }
        }
    }
}

@Composable internal fun TmpNear(vm: MainViewModel, page: String) {
    if (page.startsWith("auto")) { Box(Modifier.fillMaxSize().background(P.c.background)) { TmpAuto() }; return }
    if (page.startsWith("plan")) { Box(Modifier.fillMaxSize().background(Color(app.plumen.ui.mapGround(P.c.dark)))); PlanSheet(vm, true, false, {}, Found("München", "", 48.1371, 11.5754), recent = emptyList(), onRecent = {}, onDismiss = {}) {}; return }
    val near = !page.startsWith("cmp") && !page.startsWith("same")
    fun st(name: String, km: Double, kw: Double, a: Double, d: Double, own: Boolean = false): app.plumen.route.Stop {
        val c = Candidate(app.plumen.car.Charger(name, 53.55 - km / 130, 10.0, 0.0, 8, kw, true, false, "Musterstrom", preferred = own), km, 0.4, 0.4); val k = (d - a) / 100 * 46
        return app.plumen.route.Stop(c, a, d, app.plumen.route.RoutePlanner.chargeMinutes(a, d, 46.0, kw), k, k * 0.59, emptyList())
    }
    val names = listOf("Ladepark Nord", "Autohof Lindenau", "Rasthof Birkenfeld", "Ladepark Waldrand", "Autohof Musterberg", "Rasthof Seeblick")
    val stops = if (near) listOf(if (page.startsWith("undo")) st("Rasthof Eichental", 117.0, 300.0, 16.0, 80.0, true) else st(names[0], 155.0, 300.0, 16.0, 80.0, true), st(names[1], 254.0, 300.0, 33.0, 80.0), st(names[2], 369.0, 250.0, 25.0, 80.0))
        else if (page.startsWith("same")) listOf(st(names[0], 142.0, 300.0, 22.0, 80.0), st(names[1], 270.0, 250.0, 19.0, 80.0), st(names[2], 398.0, 300.0, 19.0, 75.0))
        else if (page.contains("back")) listOf(st(names[0], 156.8, 150.0, 15.0, 80.0), st(names[1], 292.7, 300.0, 15.0, 90.0), st(names[2], 449.5, 250.0, 15.0, 82.0))
        else listOf(st(names[0], 156.8, 150.0, 15.0, 80.0), st(names[1], 278.1, 500.0, 22.0, 80.0), st(names[2], 411.9, 150.0, 16.0, 80.0), st(names[3], 489.3, 350.0, 43.0, 63.0))
    val km = if (near || page.startsWith("same")) 509.0 else 574.0; val drive = if (km > 550) { if (page.contains("back")) 463.0 - stops.sumOf { it.chargeMin + it.at.detourMin } else 345.0 } else 300.0
    val road = app.plumen.route.Road(listOf(app.plumen.route.RoutePoint(53.55, 10.0, 0.0), app.plumen.route.RoutePoint(53.55 - km / 130, 10.0, km)), km, drive)
    val input = PlanInput(90.0, 15, 80, 46.0, 22.0, 0.59, if (near) setOf("Musterstrom") else emptySet(), homePrice = 0.30, otherPrice = 0.79)
    val plan = app.plumen.route.TripPlan(road, stops, km, drive, drive + stops.sumOf { it.chargeMin + it.at.detourMin }, 20.0, true)
    val pl = Planned(plan, emptyList(), input, Found(if (km > 550) "Köln" else "Würzburg", "", 48.1, 11.5), Stations.LOADED)
    val done = StopsDone(pl.at)
    val arr = pl.arrivals(done, null).toMutableList(); if (near) arr[0] = Arrival(if (page.startsWith("undo")) 16.0 else 7.0, about = true, low = !page.startsWith("undo"))
    Box(Modifier.fillMaxSize().background(Color(app.plumen.ui.mapGround(P.c.dark))).padding(top = 40.dp, bottom = 30.dp, start = 12.dp, end = 12.dp), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.clip(RoundedCornerShape(24.dp)).background(P.c.card).padding(top = 14.dp)) { ResultPanel(pl, true, false, "Waze", {}, {}, done = done, arrive = arr) {} }
    }
}
