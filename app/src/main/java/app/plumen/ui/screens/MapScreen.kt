package app.plumen.ui.screens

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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.gestures.draggable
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
    val rb = app.plumen.tmpPage.startsWith("rb")
    val step = remember { Animatable(0f) }
    LaunchedEffect(Unit) { if (rb) { delay(2500); planned = tmpRoute(vm.repo.let { ctx }) } }
    // Kept for a day, so the next stop is still there after charging. Closing the route deletes it.
    val routeStore = remember { RouteStore(ctx.applicationContext) }
    var savedRead by remember { mutableStateOf(false) }
    var navStops by rememberSaveable { mutableStateOf(false) }
    var navAsk by remember { mutableStateOf(false) }
    val behind by vm.repo.stopsDoneNow.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.repo.stopsDone() }
    /** What is done of the shown route. */
    fun doneOf(route: Planned) = behind?.takeIf { it.at == route.at } ?: StopsDone(route.at)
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
    val trips by vm.comparableTrips.collectAsStateWithLifecycle()
    val own = remember(trips, s?.outsideTemp, vm.repo.capacityKwh) { Stats.ownUse(trips, vm.repo.capacityKwh, s?.outsideTemp, System.currentTimeMillis() / 1000 + 1) }
    var stopOpen by remember { mutableStateOf<Int?>(null) }
    var changing by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Where one could eat while charging; looked for once the stops are known, and only shown with the plan it belongs to.
    var meal by remember { mutableStateOf<Pair<app.plumen.route.TripPlan, Meal>?>(null) }
    val doneNow = planned?.let { doneOf(it).done }.orEmpty()
    LaunchedEffect(planned?.plan, planned?.stations, planned?.mealsSeen, doneNow) {
        val route = planned?.takeIf { it.stations == Stations.LOADED } ?: return@LaunchedEffect
        val zone = java.time.ZoneId.systemDefault()
        val (known, found) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { route.known(Routing::detours, { findMeal(doneNow, zone) }) { m -> listOfNotNull(m?.choice) } }
        planned = planned?.let { if (it.plan === route.plan) it.copy(candidates = known.candidates) else it }
        meal = found?.let { route.plan to it }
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
    var showTip by remember { mutableStateOf(!tipPrefs.getBoolean("tip_drop_pin", false)) }

    val navName = remember(settings.navApp, active) { if (rb) "Waze" else NavApps.label(ctx, settings.navApp) }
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

    // What lies over the map, in pixels: the search field at the top, and at the bottom everything from the panel of the route down.
    var frame by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var topBar by remember { mutableIntStateOf(0) }
    var covered by remember(planned == null) { mutableIntStateOf(0) }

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
            onTap = { picked = null; open = null; if (rb && planned != null) scope.launch { step.animateTo(1f, tween(320)) } },
            toCar = toCar,
            toPicked = toPicked,
            overview = overview,
            topBar = topBar,
            covered = covered,
            mark = { bearing, tilt, moving -> carMark(vm, s?.heading, bearing, tilt, moving) },
            deep = settings.map3d,
            toward = planned?.plan?.road?.startsToward() ?: s?.heading,
            onStop = { i -> stopOpen = i },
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
                    Box(Modifier.weight(1f).padding(end = 12.dp)) { app.plumen.ui.MapCredit(faint = if (map.deep) 0.85f else 0.55f) }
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
                    TmpTwoStep(step, maxPanel, pl, electric, navName, Modifier.onGloballyPositioned { panel -> frame?.takeIf { it.isAttached }?.let { covered = it.size.height - it.localPositionOf(panel, Offset.Zero).y.toInt() } }) { ResultPanel(pl, electric, settings.fahrenheit, navName, Modifier, onStop = { stopOpen = it }, done = doneOf(pl), arrive = arriveOf(pl), play = active && !navStops && stopOpen == null, onGone = { seen(pl, it) }, onRetry = { planned = pl.copy(stations = Stations.LOADING) }, eat = eating) {
                        when {
                            doneOf(pl).firstOpen(pl.plan.stops.size) == pl.plan.stops.size -> navigate(pl.dest.lat, pl.dest.lon, pl.dest.name)
                            navName == null -> navStops = true
                            NavApps.takes(settings.navApp) == NavApps.Takes.ALL_ASK -> navAsk = true
                            else -> navStops = !openAll(pl)
                        }
                    }
                    }
                } else if (lat == null || lon == null) {
                    Card(padding = 14.dp) { Txt(stringResource(R.string.map_no_position), size = 14, color = p.muted) }
                }
            }
        }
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
        Sheet(navName?.let { stringResource(R.string.route_open_in, it) } ?: stringResource(R.string.route_open_nav), { navStops = false }) {
            NavStops(navName, pl.plan.stops.map { it.at.charger.label() }, pl.dest.name, doneOf(pl).next(pl.next, pl.plan.stops.size), doneOf(pl), onGone = { seen(pl, it) }, onClose = { navStops = false }) { i ->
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
            if (idx in doneOf(pl).done) return@LaunchedEffect
            val (known, found) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { pl.known(Routing::detours, { choicesFor(idx) }) { it } }
            planned = planned?.let { if (it.plan === pl.plan) it.copy(candidates = known.candidates) else it }
            choices = found
        }
        StopSheet(
            pl, idx, onDismiss = { stopOpen = null }, done = idx in doneOf(pl).done, arrive = arriveOf(pl)[idx],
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

/** Route summary: three tiles, the costs, the charging stops, button to the navigation app, note. */
@Composable
internal fun ResultPanel(pl: Planned, electric: Boolean, fahrenheit: Boolean, navApp: String?, modifier: Modifier, onStop: (Int) -> Unit, onRetry: () -> Unit, done: StopsDone = StopsDone(pl.at), arrive: List<Arrival> = pl.arrivals(done, null), play: Boolean = true, onGone: (Set<Int>) -> Unit = {}, eat: Eating? = null, onNavigate: () -> Unit) {
    val p = P.c
    val plan = pl.plan
    // Without stations the plan is the way alone: no charging time in it, and the level at the destination without a stop.
    val alone = pl.stations == Stations.LOADING || pl.stations == Stations.FAILED
    val end = arrive.last()
    val arrives = if (alone) (end.soc ?: -1.0) >= 0 else plan.reachable
    // Only a plan that arrives knows how long all of its charging takes.
    val charging = !alone && plan.reachable && plan.stops.isNotEmpty()
    Card(modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), padding = 0.dp, background = Color.Transparent, borderColor = Color.Transparent) {
        TmpHandle()
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val distance = Stat(stringResource(R.string.route_distance), Fmt.km(if (alone || plan.reachable) plan.distanceKm else plan.road.km))
            if (electric) StatRow(
                distance,
                Stat(stringResource(if (charging) R.string.route_incl_charging else R.string.route_drive_time), Fmt.durationShort(((if (charging) plan.totalMin else plan.driveMin) * 60).toLong())),
                Stat(
                    stringResource(R.string.route_on_arrival), end.text(arrives),
                    if (plan.reachable && !end.low) null else p.yellow,
                ),
            ) else StatRow(distance, Stat(stringResource(R.string.route_drive_time), Fmt.durationShort((plan.driveMin * 60).toLong())))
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
                SectionLabel(stringResource(R.string.route_stops))
                if (plan.stops.isEmpty() && plan.reachable) Txt(stringResource(R.string.route_no_stop), size = 14, color = p.muted, modifier = Modifier.padding(4.dp))
                pl.ownNetworksKm?.let { km ->
                    Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp)) {
                        Icon(Ic.star, null, tint = p.active, modifier = Modifier.padding(top = 3.dp).size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Txt(stringResource(R.string.route_own_first, Fmt.km(km)), size = 13, color = p.muted)
                    }
                }
                StopList(pl, done, arrive, play, onGone, eat, onStop)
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
            PButton(navApp?.let { stringResource(R.string.route_open_in, it) } ?: stringResource(R.string.route_open_nav), Modifier.fillMaxWidth(), icon = Ic.route, main = true, onClick = onNavigate)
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

/** For navigation apps that take one place at a time: every stop and the destination to tap, the next one marked. */
@Composable
internal fun NavStops(app: String?, stops: List<String>, dest: String, next: Int, done: StopsDone = StopsDone(0), onGone: (Set<Int>) -> Unit = {}, onClose: () -> Unit, onOpen: (Int) -> Unit) {
    val p = P.c
    Row(Modifier.padding(horizontal = 4.dp)) {
        Icon(Ic.info, null, tint = p.muted, modifier = Modifier.padding(top = 3.dp).size(16.dp))
        Spacer(Modifier.width(8.dp))
        Txt(app?.let { stringResource(R.string.route_one_stop, it) } ?: stringResource(R.string.route_one_stop_any), size = 14, color = p.muted)
    }
    Spacer(Modifier.height(12.dp))
    val leaving = done.done.filterTo(mutableSetOf()) { it !in done.seen && it < stops.size }
    val shape = RoundedCornerShape(14.dp)
    // The list keeps its height while the others move up: the title and the buttons stand still.
    val held = rememberHeld()
    val t = rememberLeaving(leaving, true, held::hold, onGone)
    val row: @Composable (Int, String, Modifier) -> Unit = { i, name, modifier ->
        val now = i == next
        Row(
            modifier.fillMaxWidth().clip(shape).border(1.5.dp, if (now) p.active else p.border, shape)
                .clickable(enabled = i !in leaving, role = Role.Button) { onOpen(i) }.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(stopMark()).clip(CircleShape).border(1.5.dp, p.active, CircleShape), contentAlignment = Alignment.Center) {
                if (i < stops.size) StopNumber(i + 1)
                else Icon(Ic.pin, null, tint = p.active, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(name, size = 15, color = if (i < next) p.muted else p.text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    if (now) Txt(" · " + stringResource(R.string.route_next), size = 12, weight = FontWeight.SemiBold, color = p.active, maxLines = 1)
                }
                Txt(stringResource(if (i < stops.size) R.string.route_stop_kind else R.string.route_destination), size = 12, color = p.muted)
            }
            Spacer(Modifier.width(8.dp))
            Icon(Ic.send, null, tint = if (now) p.active else p.muted, modifier = Modifier.size(18.dp))
        }
    }
    Column(held.modifier()) {
        (stops + dest).forEachIndexed { i, name ->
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
internal fun StopNumber(n: Int) = androidx.compose.material3.Text(n.toString(), color = P.c.active, fontSize = 13.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)

/** The circle around the number of a stop; it grows with a large font, so the number stays whole. */
@Composable
internal fun stopMark() = with(androidx.compose.ui.platform.LocalDensity.current) { maxOf(26.dp, 13.sp.toDp() * 1.8f) }

/** [shown]: false for a level that says nothing, like the one at a destination out of reach. */
private fun Arrival.text(shown: Boolean = true) = Fmt.approx(about && shown && soc != null, Fmt.pct(soc?.takeIf { shown }))

@Composable
internal fun StopRow(i: Int, st: app.plumen.route.Stop, arrive: Arrival, onClick: () -> Unit) {
    val p = P.c
    val c = st.at.charger
    val large = app.plumen.ui.largeFont
    val lines = if (large) 2 else 1
    val preferred: @Composable () -> Unit = {
        Icon(Ic.star, null, tint = p.active, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(3.dp))
        Txt(stringResource(R.string.route_preferred), size = 12, color = p.active, maxLines = 1)
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(stopMark()).clip(CircleShape).border(1.5.dp, p.active, CircleShape), contentAlignment = Alignment.Center) {
            StopNumber(i + 1)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(c.label(), size = 15, maxLines = lines, modifier = Modifier.weight(1f, fill = false))
                if (c.preferred && !large) { Spacer(Modifier.width(6.dp)); preferred() }
            }
            // With a large font the name needs the whole line.
            if (c.preferred && large) Row(verticalAlignment = Alignment.CenterVertically) { preferred() }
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
    val trips by vm.comparableTrips.collectAsStateWithLifecycle()
    val s = status
    var query by rememberSaveable { mutableStateOf(initial?.name ?: initialQuery ?: "") }
    var dest by remember { mutableStateOf(initial) }
    var minArrive by rememberSaveable { mutableStateOf(settings.routeMinArrive.coerceIn(ARRIVE.first(), ARRIVE.last())) }
    var maxCharge by rememberSaveable { mutableStateOf(settings.routeMaxCharge.coerceIn(CHARGE.first(), CHARGE.last())) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(initialFailed) }
    val now = System.currentTimeMillis() / 1000
    val own = remember(trips, s?.outsideTemp) { Stats.ownUse(trips, vm.repo.capacityKwh, s?.outsideTemp, now + 1) }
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
            StepSlider(stringResource(R.string.route_arrive_min), minArrive, ARRIVE, { "$it %" }) { minArrive = it }
            Spacer(Modifier.height(6.dp))
            StepSlider(stringResource(R.string.route_charge_max), maxCharge, CHARGE, { "$it %" }) { maxCharge = it }
            if (settings.preferredNetworks.isNotEmpty() && maxCharge < app.plumen.route.RoutePlanner.MORE_SOC)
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
    val trips = comparableTrips.value; val cap = repo.capacityKwh; val now = System.currentTimeMillis() / 1000 + 1
    val known = HashMap<Int, Double?>()
    return { t -> known.getOrPut(t.roundToInt()) { Stats.ownUse(trips, cap, t, now)?.per100 } }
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
        PSwitch(on, onChange)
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
    // Corridor search: points every 3 km with a 2.5 km radius leave no gaps along the road.
    val road = pl.plan.road
    val found = Chargers(Http.client, files).alongRoute(Routing.sample(road.points, 3.0).map { it.lat to it.lon })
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
            PButton(stringResource(R.string.route_done_undo), Modifier.fillMaxWidth(), icon = Ic.refresh) { onDone(false) }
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
    picked: Charger?, onCharger: (Charger) -> Unit, onTap: () -> Unit, toCar: Int, toPicked: Int, overview: Int, topBar: Int, covered: Int, mark: @Composable (bearing: Double, tilt: Double, moving: Boolean) -> Pair<String, Bitmap>, deep: Boolean, toward: Double?, onStop: (Int) -> Unit,
    dropped: MapPoint?, onLongPress: (MapPoint) -> Unit, modifier: Modifier,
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
    LaunchedEffect(planned?.run, map.ready, overview, topBar, covered) {
        val route = planned?.takeIf { map.ready && covered > 0 } ?: return@LaunchedEffect
        val now = route.run to overview
        if (fitFor == now) {
            // The panel may still be growing.
            delay(200)
            if (!map.fitted) return@LaunchedEffect
        }
        fitFor = now
        map.fit(route.plan.road.points.map { MapPoint(it.lat, it.lon) }, MapFree.of(map.size, map.density, topBar, covered), animate = !still)
    }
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
    val pins = remember(others, car, sign, drop) { others + listOfNotNull(car?.let { MapPin(it, sign.first, sign.second) }, drop) }
    VectorMap(map, lines, pins, modifier, deep = true, onLongPress = onLongPress, onTap = onTap)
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

@Composable private fun TmpHandle() { val p = P.c; Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 9.dp), contentAlignment = Alignment.Center) { Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.silver.copy(alpha = 0.7f))) } }

private val TMP_LAT = doubleArrayOf(49.487, 49.4799, 49.4727, 49.4658, 49.4595, 49.4738, 49.4875, 49.5006, 49.5155, 49.5301, 49.5477, 49.5628, 49.5776, 49.5926, 49.6076, 49.6339, 49.6492, 49.6642, 49.679, 49.6935, 49.71, 49.7244, 49.7398, 49.7579, 49.7722, 49.7881, 49.8029, 49.8192, 49.833, 49.8476, 49.8626, 49.8769, 49.8938, 49.9087, 49.9238, 49.9382, 49.9541, 49.969, 49.9838, 49.9983, 50.0129, 50.0286, 50.0435, 50.0576, 50.0727, 50.0873, 50.1011, 50.1143, 50.1278, 50.1424, 50.1564, 50.1701, 50.1837, 50.1945, 50.2059, 50.2187, 50.2334, 50.2479, 50.263, 50.2774, 50.2945, 50.3083, 50.3212, 50.3356, 50.3499, 50.3636, 50.3778, 50.393, 50.4075, 50.4224, 50.437, 50.4499, 50.4599, 50.4738, 50.4877, 50.5023, 50.5154, 50.5287, 50.5414, 50.5551, 50.5695, 50.5837, 50.5976, 50.6102, 50.6121, 50.6139, 50.6214, 50.6287, 50.6353, 50.6395, 50.6419, 50.6478, 50.6581, 50.6796, 50.6927, 50.7046, 50.7139, 50.7201, 50.7316, 50.7453, 50.7542, 50.7672, 50.781, 50.7941, 50.8063, 50.8153, 50.8268, 50.8406, 50.8524, 50.8568, 50.8636, 50.8696, 50.8829, 50.8957, 50.9042, 50.918, 50.9305, 50.9435, 50.9565, 50.9712, 50.985, 51.0002, 51.0127, 51.0248, 51.0387, 51.0536, 51.0681, 51.0803, 51.0892, 51.0983, 51.1094, 51.1233, 51.1392, 51.1534, 51.1637, 51.1716, 51.1786, 51.1855, 51.1915, 51.2032, 51.2168, 51.2296, 51.2431, 51.2561, 51.2684, 51.2768, 51.2864, 51.2863, 51.2764, 51.2838, 51.2936, 51.3077, 51.3231, 51.335, 51.3459, 51.3601, 51.3684, 51.3763, 51.3905, 51.3986, 51.4001, 51.4074, 51.4058, 51.3978, 51.3972, 51.4048, 51.4125, 51.4239, 51.4381, 51.4516, 51.4651, 51.4803, 51.4956, 51.5127, 51.5301, 51.5469, 51.5615, 51.5698, 51.5797, 51.5931, 51.6073, 51.6233, 51.637, 51.6542, 51.6701, 51.6842, 51.6973, 51.7116, 51.7248, 51.7329, 51.7383, 51.7476, 51.7618, 51.775, 51.7864, 51.792, 51.7992, 51.8118, 51.8256, 51.8399, 51.856, 51.8725, 51.8872, 51.9036, 51.918, 51.9316, 51.9461, 51.9605, 51.9739, 51.9885, 52.0028, 52.0163, 52.0305, 52.0453, 52.0589, 52.0734, 52.087, 52.0962, 52.1052, 52.1158, 52.1208, 52.1208, 52.1245, 52.1319, 52.1363, 52.1461, 52.1603, 52.1744, 52.186, 52.1955, 52.208, 52.2232, 52.2374, 52.2511, 52.2676, 52.2817, 52.2941, 52.3053, 52.3188, 52.3335, 52.3479, 52.3597, 52.374, 52.3884, 52.4034, 52.4178, 52.4309, 52.4429, 52.4561, 52.4706, 52.4838, 52.4965, 52.51, 52.5245, 52.538, 52.552, 52.5667, 52.5795, 52.5908, 52.6064, 52.6225, 52.6369, 52.6514, 52.6655, 52.6799, 52.6975, 52.7121, 52.7267, 52.741, 52.7556, 52.7701, 52.7858, 52.8042, 52.8192, 52.8352, 52.8492, 52.8583, 52.8659, 52.8799, 52.8908, 52.9012, 52.9132, 52.9232, 52.9312, 52.9389, 52.9496, 52.9611, 52.9714, 52.9832, 52.9982, 53.0126, 53.0295, 53.0431, 53.0587, 53.073, 53.087, 53.1009, 53.1148, 53.1292, 53.1413, 53.1486, 53.1546, 53.1643, 53.1771, 53.1921, 53.2071, 53.2219, 53.2365, 53.2503, 53.2662, 53.2812, 53.2965, 53.3107, 53.3231, 53.3349, 53.3492, 53.3638, 53.3756, 53.3892, 53.407, 53.4218, 53.4376, 53.4529, 53.4672, 53.4818, 53.4953, 53.5093, 53.5231, 53.5344, 53.5407, 53.5519, 53.5511)
private val TMP_LON = doubleArrayOf(8.4655, 8.4858, 8.5046, 8.5241, 8.5404, 8.5426, 8.55, 8.56, 8.5605, 8.5598, 8.559, 8.5588, 8.5602, 8.5607, 8.5584, 8.5543, 8.5521, 8.5552, 8.5544, 8.5506, 8.5462, 8.5429, 8.5433, 8.5438, 8.5479, 8.5616, 8.5719, 8.5829, 8.5921, 8.5959, 8.5992, 8.6021, 8.6052, 8.6081, 8.6126, 8.6122, 8.6084, 8.6048, 8.6013, 8.5978, 8.5943, 8.5932, 8.5996, 8.6066, 8.6142, 8.6181, 8.6099, 8.5993, 8.5908, 8.5951, 8.6029, 8.6104, 8.6182, 8.6342, 8.654, 8.6634, 8.6632, 8.663, 8.6628, 8.6671, 8.673, 8.6832, 8.6929, 8.6962, 8.693, 8.6999, 8.7057, 8.7031, 8.7005, 8.6979, 8.6954, 8.7023, 8.719, 8.7266, 8.7339, 8.7416, 8.752, 8.7651, 8.7785, 8.789, 8.7986, 8.8073, 8.8147, 8.8266, 8.8495, 8.8717, 8.8917, 8.9131, 8.9336, 8.9564, 8.9798, 9.001, 9.0167, 9.0307, 9.0406, 9.0533, 9.0629, 9.0436, 9.0288, 9.0269, 9.0442, 9.0369, 9.0268, 9.0194, 9.0196, 9.0392, 9.0498, 9.0425, 9.0542, 9.077, 9.0976, 9.1184, 9.1253, 9.1353, 9.1532, 9.1548, 9.1655, 9.1744, 9.1846, 9.1886, 9.1979, 9.201, 9.2152, 9.2292, 9.237, 9.2398, 9.2371, 9.2487, 9.2679, 9.2877, 9.3024, 9.3078, 9.3005, 9.2976, 9.3127, 9.3327, 9.3534, 9.375, 9.3954, 9.409, 9.4158, 9.4261, 9.4325, 9.4429, 9.4556, 9.4738, 9.4889, 9.5121, 9.5284, 9.5431, 9.5601, 9.5602, 9.5691, 9.5864, 9.6019, 9.616, 9.636, 9.6553, 9.6641, 9.6814, 9.7031, 9.723, 9.7461, 9.7654, 9.7869, 9.8109, 9.8303, 9.8441, 9.85, 9.863, 9.8706, 9.8743, 9.8778, 9.8786, 9.8793, 9.8793, 9.8795, 9.8962, 9.9119, 9.9056, 9.907, 9.9144, 9.921, 9.9166, 9.9214, 9.9275, 9.9375, 9.9395, 9.9516, 9.9712, 9.9932, 10.009, 10.0168, 10.0291, 10.0437, 10.0673, 10.0864, 10.1003, 10.1121, 10.1194, 10.1249, 10.1271, 10.1307, 10.1336, 10.1368, 10.1448, 10.1436, 10.1403, 10.1489, 10.1549, 10.1576, 10.1662, 10.1725, 10.1825, 10.1923, 10.1929, 10.1809, 10.1624, 10.1423, 10.1262, 10.1044, 10.0807, 10.0582, 10.0376, 10.0148, 9.9962, 9.9881, 9.9804, 9.966, 9.9479, 9.9353, 9.9338, 9.9307, 9.9222, 9.9151, 9.9073, 9.892, 9.8753, 9.8653, 9.864, 9.872, 9.8868, 9.8957, 9.8996, 9.899, 9.8934, 9.8834, 9.8697, 9.8602, 9.8564, 9.845, 9.8314, 9.8217, 9.8142, 9.8037, 9.7944, 9.7852, 9.7716, 9.7559, 9.7414, 9.7283, 9.7167, 9.7057, 9.6973, 9.6912, 9.6867, 9.6836, 9.6784, 9.6706, 9.6658, 9.6667, 9.6718, 9.678, 9.683, 9.6863, 9.6931, 9.7116, 9.733, 9.7524, 9.7681, 9.785, 9.7992, 9.817, 9.8391, 9.8602, 9.8784, 9.8964, 9.9131, 9.9277, 9.929, 9.9314, 9.9435, 9.9517, 9.9542, 9.9587, 9.968, 9.9773, 9.9861, 9.9915, 10.0059, 10.0275, 10.0496, 10.0682, 10.0797, 10.083, 10.0788, 10.0759, 10.079, 10.0866, 10.0863, 10.0804, 10.0757, 10.0703, 10.0551, 10.0409, 10.0382, 10.0361, 10.0206, 10.022, 10.0283, 10.0328, 10.0316, 10.0286, 10.0246, 10.024, 10.0352, 10.0358, 10.0238, 10.0252, 10.0073, 10.0059, 9.9937)
private val TMP_KM = doubleArrayOf(0.0, 1.7, 3.3, 4.9, 6.5, 8.1, 9.7, 11.4, 13.0, 14.7, 16.6, 18.3, 20.0, 21.6, 23.3, 26.3, 28.0, 29.7, 31.3, 33.0, 34.8, 36.4, 38.2, 40.2, 41.8, 43.8, 45.6, 47.6, 49.3, 51.0, 52.6, 54.2, 56.1, 57.8, 59.5, 61.1, 62.9, 64.6, 66.3, 67.9, 69.5, 71.3, 73.0, 74.7, 76.4, 78.1, 79.8, 81.5, 83.1, 84.8, 86.4, 88.0, 89.6, 91.3, 93.2, 94.8, 96.5, 98.1, 99.8, 101.4, 103.3, 105.1, 106.7, 108.3, 109.9, 111.5, 113.2, 114.9, 116.5, 118.2, 119.8, 121.5, 123.1, 124.8, 126.4, 128.1, 129.8, 131.5, 133.2, 134.9, 136.7, 138.4, 140.0, 141.6, 143.3, 144.9, 146.6, 148.3, 149.9, 151.6, 153.3, 154.9, 156.5, 159.1, 160.8, 162.4, 164.0, 165.7, 167.4, 169.0, 170.6, 172.3, 174.0, 175.6, 177.2, 179.0, 180.6, 182.2, 183.8, 185.5, 187.2, 188.8, 190.4, 192.0, 193.7, 195.3, 196.9, 198.6, 200.2, 201.9, 203.6, 205.3, 207.1, 208.7, 210.4, 212.1, 213.7, 215.3, 217.0, 218.7, 220.3, 221.9, 223.8, 225.4, 227.0, 228.7, 230.4, 232.1, 233.7, 235.4, 237.0, 238.6, 240.2, 241.8, 243.5, 245.1, 246.7, 248.4, 250.0, 251.9, 253.5, 255.1, 257.0, 258.8, 260.4, 262.3, 264.0, 265.6, 267.3, 268.9, 270.6, 272.2, 273.8, 275.4, 277.1, 278.9, 280.5, 282.1, 283.8, 285.5, 287.1, 288.9, 290.6, 292.5, 294.4, 296.3, 297.9, 299.5, 301.1, 302.7, 304.4, 306.2, 307.8, 309.8, 311.6, 313.3, 314.9, 316.5, 318.2, 319.9, 321.5, 323.1, 324.8, 326.5, 328.2, 329.9, 331.5, 333.2, 335.0, 336.7, 338.5, 340.3, 342.0, 343.8, 345.4, 347.1, 348.7, 350.3, 351.9, 353.6, 355.2, 356.8, 358.5, 360.3, 361.9, 363.6, 365.3, 366.9, 368.7, 370.3, 371.9, 373.5, 375.1, 376.8, 378.4, 380.1, 381.8, 383.4, 385.1, 386.7, 388.4, 390.0, 391.7, 393.3, 395.2, 396.9, 398.6, 400.3, 401.9, 403.6, 405.3, 406.9, 408.7, 410.3, 412.0, 413.6, 415.2, 416.9, 418.5, 420.1, 421.8, 423.5, 425.1, 426.8, 428.5, 430.2, 431.9, 433.6, 435.3, 437.2, 439.2, 441.0, 442.8, 444.5, 446.1, 448.1, 449.8, 451.4, 453.1, 454.8, 456.4, 458.2, 460.3, 462.0, 463.8, 465.4, 467.0, 468.7, 470.7, 472.4, 474.0, 475.6, 477.3, 479.0, 480.6, 482.4, 484.1, 485.7, 487.4, 489.1, 490.7, 492.7, 494.3, 496.1, 497.7, 499.4, 501.1, 502.7, 504.4, 506.0, 507.7, 509.3, 511.0, 512.6, 514.3, 516.0, 517.7, 519.3, 520.9, 522.7, 524.4, 526.2, 527.8, 529.5, 531.1, 532.8, 534.4, 536.1, 537.7, 539.7, 541.4, 543.2, 544.9, 546.5, 548.2, 549.9, 551.5, 553.2, 554.9, 556.5, 558.1, 559.5)

private fun tmpRoute(ctx: Context): Planned {
    val points = TMP_LAT.indices.map { app.plumen.route.RoutePoint(TMP_LAT[it], TMP_LON[it], TMP_KM[it]) }
    val road = app.plumen.route.Road(points, 559.5, 330.0)
    val food = 1 shl app.plumen.car.Nearby.FOOD.ordinal; val wc = 1 shl app.plumen.car.Nearby.TOILETS.ordinal; val cafe = 1 shl app.plumen.car.Nearby.CAFE.ordinal
    fun ch(name: String, km: Double, kw: Double, near: Int = 0): Candidate { val at = points.minBy { kotlin.math.abs(it.km - km) }; return Candidate(app.plumen.car.Charger(name, at.lat, at.lon, 0.0, 8, kw, true, false, name, preferred = true, near = near), at.km, 0.4, 0.6) }
    val input = PlanInput(80.0, 15, 80, 46.0, 18.5, 0.51, setOf("Ladepark"), homePrice = 0.30, otherPrice = 0.79)
    return Planned.start(road, input, Found("Musterstadt", "", points.last().lat, points.last().lon), true).withStations(listOf(ch("Ladepark Beispielstadt", 142.0, 300.0, wc or cafe), ch("Ladepark Musterdorf", 288.0, 300.0, food or wc), ch("Ladepark Neudorf", 425.0, 400.0, wc)))
}

@Composable private fun TmpTwoStep(step: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, max: androidx.compose.ui.unit.Dp, pl: Planned, electric: Boolean, navApp: String?, modifier: Modifier, full: @Composable () -> Unit) {
    val p = P.c; val shape = RoundedCornerShape(18.dp); val scope = rememberCoroutineScope()
    val span = remember { floatArrayOf(1f) }
    fun drag(dy: Float) { scope.launch { step.snapTo((step.value + dy / span[0]).coerceIn(0f, 1f)) } }
    fun settle(v: Float) { val to = if (v > 900) 1f else if (v < -900) 0f else if (step.value > 0.5f) 1f else 0f; scope.launch { step.animateTo(to, tween(280)) } }
    val nested = remember { object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset = if (step.value > 0f) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset = if (available.y > 0 && source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity = if (step.value > 0f) { settle(available.y); available } else androidx.compose.ui.unit.Velocity.Zero
    } }
    val drags = androidx.compose.foundation.gestures.rememberDraggableState { drag(it) }
    val plan = pl.plan
    val time = Fmt.durationShort((plan.totalMin * 60).toLong()); val arrive = pl.arrivals(StopsDone(pl.at), null).last().text(plan.reachable)
    androidx.compose.ui.layout.Layout(content = {
        Box { full() }
        Column(Modifier.background(p.card).clickable { scope.launch { step.animateTo(0f, tween(320)) } }) {
            TmpHandle()
            if (app.plumen.tmpPage == "rb_B") {
                val each: @Composable (androidx.compose.ui.graphics.vector.ImageVector, String) -> Unit = { icon, text -> Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, tint = p.muted, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Txt(text, size = 17, weight = FontWeight.Medium, maxLines = 1) } }
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) { each(Ic.route, Fmt.km(plan.distanceKm)); each(Ic.clock, time); each(Ic.flag, arrive) }
            } else Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                StatRow(Stat(stringResource(R.string.route_distance), Fmt.km(plan.distanceKm)), Stat(stringResource(R.string.route_incl_charging), time), Stat(stringResource(R.string.route_on_arrival), arrive))
                if (!app.plumen.ui.largeFont) { Spacer(Modifier.height(12.dp)); PButton(stringResource(R.string.route_open_in, navApp ?: ""), Modifier.fillMaxWidth(), icon = Ic.route, main = true, onClick = {}) }
            }
        }
    }, modifier = modifier.clip(shape).background(p.card).border(1.dp, p.border.copy(alpha = 0.6f), shape).nestedScroll(nested).draggable(drags, androidx.compose.foundation.gestures.Orientation.Vertical, onDragStopped = { settle(it) })) { m, c ->
        val a = m[0].measure(c.copy(minWidth = c.maxWidth, minHeight = 0, maxHeight = max.roundToPx())); val b = m[1].measure(c.copy(minWidth = c.maxWidth, minHeight = 0))
        span[0] = (a.height - b.height).coerceAtLeast(1).toFloat(); val t = step.value
        layout(c.maxWidth, (a.height + (b.height - a.height) * t).toInt()) { if (t < 1f) a.place(0, 0); if (t > 0f) b.placeWithLayer(0, 0) { alpha = (2 * t).coerceAtMost(1f) } }
    }
}
