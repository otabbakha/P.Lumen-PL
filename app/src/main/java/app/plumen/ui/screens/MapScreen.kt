package app.plumen.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.Http
import app.plumen.car.Charger
import app.plumen.car.Chargers
import app.plumen.car.SavedChargers
import app.plumen.core.AppJson
import app.plumen.domain.MyPlace
import app.plumen.domain.PlaceKind
import app.plumen.domain.Powertrain
import app.plumen.domain.Stats
import app.plumen.route.Candidate
import app.plumen.route.PlanInput
import app.plumen.route.RoutePlanner
import app.plumen.route.Routing
import app.plumen.ui.BottomBarHeight
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.DARK_TILES
import app.plumen.ui.Divider
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
import app.plumen.ui.Fmt
import app.plumen.ui.Found
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.PlaceSearch
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SharedIn
import app.plumen.ui.SheetLine
import app.plumen.ui.StatTile
import app.plumen.ui.StepSlider
import app.plumen.ui.Txt
import app.plumen.ui.setUpOsm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * Map tab: OpenStreetMap over the whole screen with the car, fast chargers nearby and a route
 * planner with charging stops. Routes come from the OSRM car router of openstreetmap.de, chargers
 * from OpenStreetMap (Overpass), place search from Photon. No Google, no key.
 */
@Composable
fun MapScreen(vm: MainViewModel, active: Boolean, again: kotlinx.coroutines.flow.Flow<*>) {
    val p = P.c
    val ctx = LocalContext.current
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = status
    val lat = s?.latitude
    val lon = s?.longitude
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
            val r = runCatching { Chargers(Http.client).near(lat, lon, settings.preferredNetworks, radiusKm = 15, limit = 25) }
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
    // A place chip: the place being planned, and destination/error to open the planner with.
    var quickBusy by remember { mutableStateOf<String?>(null) }
    var quickDest by remember { mutableStateOf<Found?>(null) }
    var quickFailed by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val trips by vm.comparableTrips.collectAsStateWithLifecycle()
    val own = remember(trips, s?.outsideTemp, vm.repo.capacityKwh) { Stats.ownUse(trips, vm.repo.capacityKwh, s?.outsideTemp, System.currentTimeMillis() / 1000 + 1) }
    var stopOpen by remember { mutableStateOf<Int?>(null) }
    BackHandler(enabled = active && planned != null) { planned = null }
    // The route is shown at once; the stations along it follow. Closing the route or planning another one ends this.
    LaunchedEffect(planned?.run, planned?.stations == Stations.LOADING) {
        val route = planned?.takeIf { it.stations == Stations.LOADING } ?: return@LaunchedEffect
        val next = try { route.withStations(stationsAlong(route)) } catch (e: CancellationException) { throw e } catch (e: Exception) { route.copy(stations = Stations.FAILED) }
        planned = planned.replacedBy(next)
    }

    /** Plans the route to [d] at once (chips, dropped pin); on failure the planner opens with it and the error. */
    fun quickPlan(id: String, d: Found) {
        if (quickBusy != null) return
        if (lat == null || lon == null) { quickDest = d; quickFailed = null; planOpen = true; return }
        quickBusy = id
        scope.launch {
            val result = planTrip(lat, lon, d, planInput(vm, settings, s, 15, 80, own), electric)
            quickBusy = null
            result.onSuccess { planned = it }.onFailure {
                quickDest = d
                quickFailed = R.string.route_failed
                planOpen = true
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

    val navigate: (Double, Double, String) -> Unit = { la, lo, name -> openNav(ctx, la, lo, name, settings.navApp) }

    Box(Modifier.fillMaxSize().background(p.background)) {
        OsmMap(
            again = again,
            car = if (lat != null && lon != null) GeoPoint(lat, lon) else null,
            chargers = if (planned == null) nearby.orEmpty() else emptyList(),
            planned = planned,
            onCharger = { c -> navigate(c.lat, c.lon, c.name) },
            onStop = { i -> stopOpen = i },
            dropped = dropped?.let { GeoPoint(it.lat, it.lon) },
            onLongPress = { g ->
                dropped = DroppedPin(g.latitude, g.longitude, null, shared = false); shareFailed = false
                if (showTip) { showTip = false; tipPrefs.edit().putBoolean("tip_drop_pin", true).apply() }
            },
            modifier = Modifier.fillMaxSize(),
        )

        val places by vm.places.collectAsStateWithLifecycle()
        val showChips = planned == null && places.isNotEmpty()
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            // Search field floating at the top: opens the route planner.
            Row(
                Modifier.padding(12.dp).fillMaxWidth()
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
            // My places: one tap plans the route there (with the planner's usual values).
            if (showChips) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    places.forEach { pl ->
                        val name = placeName(pl)
                        Chip(name, selected = quickBusy == pl.id, icon = placeIcon(pl.kind)) { quickPlan(pl.id, Found(name, pl.address, pl.lat, pl.lon)) }
                    }
                }
            }
            // Shown until the first pin is dropped or the tip is tapped away.
            if (showTip && planned == null) {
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
        }

        // OSM credit, required for the map data.
        Txt(
            "© OpenStreetMap", size = 9, color = Color(0xFF5D636D),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = if (showChips) 118.dp else 72.dp, end = 12.dp).clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 4.dp, vertical = 1.dp),
        )

        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = BottomBarHeight + 10.dp, start = 12.dp, end = 12.dp)) {
            val maxPanel = maxHeight * 0.62f
            val pl = planned
            if (shareFailed) {
                Card(padding = 14.dp, modifier = Modifier.clickable { shareFailed = false }) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Ic.info, null, tint = p.muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Txt(stringResource(R.string.share_no_location), size = 14, color = p.muted, modifier = Modifier.weight(1f))
                    }
                }
            } else if (pl != null) {
                ResultPanel(pl, electric, Modifier.heightIn(max = maxPanel), onStop = { stopOpen = it }, onRetry = { planned = pl.copy(stations = Stations.LOADING) }) {
                    val first = pl.plan.stops.firstOrNull()?.at?.charger
                    if (first != null) navigate(first.lat, first.lon, first.name) else navigate(pl.dest.lat, pl.dest.lon, pl.dest.name)
                }
            } else if (lat == null || lon == null) {
                Card(padding = 14.dp) { Txt(stringResource(R.string.map_no_position), size = 14, color = p.muted) }
            } else if (pluggable) {
                NearbyCard(nearby, nearbyFailed, onRetry = { retry++ }) { c -> navigate(c.lat, c.lon, c.name) }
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
        PlanSheet(vm, electric, quickDest, quickFailed, shareQuery, onDismiss = { planOpen = false; quickDest = null; quickFailed = null; shareQuery = null }) { result ->
            planOpen = false; quickDest = null; quickFailed = null; shareQuery = null
            planned = result
        }
    }
    val pl = planned
    val idx = stopOpen
    if (pl != null && idx != null && idx < pl.plan.stops.size) {
        StopSheet(pl, idx, onDismiss = { stopOpen = null }) { pick ->
            // Keep the earlier choices, take this one, plan the rest again.
            val chosen = pl.chosen.filterKeys { it < idx } + (idx to pick)
            planned = pl.copy(plan = RoutePlanner.plan(pl.plan.road, pl.candidates, pl.input, chosen), chosen = chosen)
            stopOpen = null
        }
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

/** Two nearest chargers (preferred networks first), floating above the bar. */
@Composable
private fun NearbyCard(list: List<Charger>?, failed: Boolean, onRetry: () -> Unit, onPick: (Charger) -> Unit) {
    val p = P.c
    Card(padding = 12.dp) {
        SectionLabel(stringResource(R.string.map_nearby))
        when {
            failed -> ListRow(Ic.refresh, stringResource(R.string.map_nearby_failed), sub = stringResource(R.string.map_nearby_retry), chevron = false, onClick = onRetry)
            list == null -> Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { DotSpinner(22.dp, p.gold) }
            list.isEmpty() -> Txt(stringResource(R.string.map_nearby_none), size = 13, color = p.muted, modifier = Modifier.padding(4.dp))
            else -> list.take(2).forEachIndexed { i, c ->
                if (i > 0) Divider()
                ListRow(
                    if (c.preferred) Ic.star else Ic.bolt, c.name,
                    sub = listOfNotNull(c.maxKw?.let { Fmt.n(it) + " kW" }, Fmt.km(c.distanceKm, 1)).joinToString(" · "),
                ) { onPick(c) }
            }
        }
    }
}

/** Route summary: three tiles, the charging stops, button to the navigation app, note. */
@Composable
private fun ResultPanel(pl: Planned, electric: Boolean, modifier: Modifier, onStop: (Int) -> Unit, onRetry: () -> Unit, onNavigate: () -> Unit) {
    val p = P.c
    val plan = pl.plan
    // Without stations the plan is the way alone: no charging time in it, and the level at the destination without a stop.
    val alone = pl.stations == Stations.LOADING || pl.stations == Stations.FAILED
    val arrives = if (alone) plan.arriveSoc >= 0 else plan.reachable
    Card(modifier, padding = 12.dp) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(stringResource(R.string.route_distance), Fmt.km(plan.distanceKm), modifier = Modifier.weight(1f))
                if (electric) {
                    StatTile(stringResource(if (alone) R.string.route_drive_time else R.string.route_incl_charging), Fmt.duration((plan.totalMin * 60).toLong()), modifier = Modifier.weight(1f))
                    StatTile(
                        stringResource(R.string.route_on_arrival), if (arrives) Fmt.pct(plan.arriveSoc) else "–",
                        modifier = Modifier.weight(1f), valueColor = if (plan.reachable && plan.arriveSoc >= pl.input.minArriveSoc) p.text else p.yellow,
                    )
                } else {
                    StatTile(stringResource(R.string.route_drive_time), Fmt.duration((plan.driveMin * 60).toLong()), modifier = Modifier.weight(1f))
                }
            }
            if (electric) {
                Spacer(Modifier.height(10.dp))
                SectionLabel(stringResource(R.string.route_stops))
                if (plan.stops.isEmpty() && plan.reachable) Txt(stringResource(R.string.route_no_stop), size = 14, color = p.muted, modifier = Modifier.padding(4.dp))
                plan.stops.forEachIndexed { i, st ->
                    if (i > 0) Divider()
                    StopRow(i, st.at.charger, st.arriveSoc, st.departSoc, st.chargeMin, st.cost) { onStop(i) }
                }
                if (pl.stations == Stations.LOADING) Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    DotSpinner(20.dp, p.gold)
                    Spacer(Modifier.width(12.dp))
                    Txt(stringResource(R.string.route_stops_loading), size = 14, color = p.muted)
                }
                if (pl.stations == Stations.FAILED) {
                    ListRow(Ic.refresh, stringResource(R.string.route_stops_missing), sub = stringResource(R.string.map_nearby_retry), chevron = false, onClick = onRetry)
                    Txt(stringResource(R.string.route_stops_missing_note), size = 12, color = p.yellow, modifier = Modifier.padding(start = 4.dp))
                }
                if (!alone && !plan.reachable) Txt(stringResource(R.string.route_unreachable), size = 12, color = p.yellow, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
            }
            Spacer(Modifier.height(12.dp))
            PButton(stringResource(R.string.route_open_nav), Modifier.fillMaxWidth(), icon = Ic.route, onClick = onNavigate)
            Txt(stringResource(R.string.route_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        }
    }
}

@Composable
private fun StopRow(i: Int, c: Charger, arrive: Double, depart: Double, minutes: Int, cost: Double, onClick: () -> Unit) {
    val p = P.c
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(CircleShape).border(1.5.dp, p.active, CircleShape), contentAlignment = Alignment.Center) {
            Txt("${i + 1}", size = 13, weight = FontWeight.SemiBold, color = p.active)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(c.name, size = 15, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (c.preferred) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Ic.star, null, tint = p.active, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(3.dp))
                    Txt(stringResource(R.string.route_preferred), size = 12, color = p.active, maxLines = 1)
                }
            }
            Txt(listOfNotNull(c.maxKw?.let { Fmt.n(it) + " kW" }, "${Fmt.pct(arrive)} → ${Fmt.pct(depart)}").joinToString(" · "), size = 12, color = p.muted, maxLines = 1)
            Txt(Fmt.duration(minutes * 60L) + " · " + stringResource(R.string.route_about, Fmt.euro(cost)), size = 12, color = p.dim, maxLines = 1)
        }
        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
    }
}

/** Destination search, start, battery, reserve and charge level, then plan. */
@Composable
private fun PlanSheet(
    vm: MainViewModel, electric: Boolean, initial: Found? = null, initialFailed: Int? = null, initialQuery: String? = null,
    onDismiss: () -> Unit, onPlanned: (Planned) -> Unit,
) {
    val p = P.c
    val scope = rememberCoroutineScope()
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val trips by vm.comparableTrips.collectAsStateWithLifecycle()
    val s = status
    var query by rememberSaveable { mutableStateOf(initial?.name ?: initialQuery ?: "") }
    var dest by remember { mutableStateOf(initial) }
    var minArrive by rememberSaveable { mutableStateOf(15) }
    var maxCharge by rememberSaveable { mutableStateOf(80) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(initialFailed) }
    val now = System.currentTimeMillis() / 1000
    val own = remember(trips, s?.outsideTemp) { Stats.ownUse(trips, vm.repo.capacityKwh, s?.outsideTemp, now + 1) }
    val consumption = own?.per100 ?: DEFAULT_CONSUMPTION

    Sheet(stringResource(R.string.route_plan_title), onDismiss) {
        SectionLabel(stringResource(R.string.route_destination))
        AddressSearch(
            query, { query = it; dest = null; failed = null }, picked = dest != null,
            near = s?.latitude?.let { la -> s.longitude?.let { lo -> la to lo } },
            shareHint = initialQuery != null && query == initialQuery,
        ) { f -> dest = f; query = f.name; failed = null }
        Spacer(Modifier.height(14.dp))
        SheetCard {
            row { SheetLine(stringResource(R.string.route_start), stringResource(R.string.route_current_location), icon = Ic.pin) }
            if (electric) row { SheetLine(stringResource(R.string.route_battery_now), Fmt.pct(s?.soc) + " · " + stringResource(R.string.route_live), icon = Ic.battery) }
        }
        if (electric) {
            Spacer(Modifier.height(14.dp))
            StepSlider(stringResource(R.string.route_arrive_min), minArrive, remember { (5..40 step 5).toList() }, { "$it %" }) { minArrive = it }
            Spacer(Modifier.height(6.dp))
            StepSlider(stringResource(R.string.route_charge_max), maxCharge, remember { (50..100 step 5).toList() }, { "$it %" }) { maxCharge = it }
            Row(Modifier.padding(top = 6.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.thermo, null, tint = p.dim, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                val per100 = Fmt.n(consumption, 1) + " kWh/100 km"
                Txt(
                    if (own != null && s?.outsideTemp != null) stringResource(R.string.route_consumption, Fmt.n(s?.outsideTemp, 0) + " °C", per100)
                    else stringResource(R.string.route_consumption_default, per100),
                    size = 12, color = p.dim,
                )
            }
        }
        failed?.let { f -> Txt(stringResource(f), size = 12, color = p.yellow, modifier = Modifier.padding(top = 10.dp, start = 4.dp)) }
        Spacer(Modifier.height(16.dp))
        val from = s?.latitude?.let { la -> s.longitude?.let { lo -> la to lo } }
        PButton(stringResource(R.string.route_plan), Modifier.fillMaxWidth(), icon = Ic.route, enabled = dest != null && from != null && !busy, busy = busy) {
            val d = dest ?: return@PButton
            val (la, lo) = from ?: return@PButton
            busy = true; failed = null
            scope.launch {
                val result = planTrip(la, lo, d, planInput(vm, settings, s, minArrive, maxCharge, own), electric)
                busy = false
                result.onSuccess(onPlanned).onFailure { failed = R.string.route_failed }
            }
        }
    }
}

private fun planInput(vm: MainViewModel, settings: app.plumen.data.AppSettings, s: app.plumen.domain.VehicleStatus?, minArrive: Int, maxCharge: Int, own: Stats.OwnUse?) = PlanInput(
    startSoc = s?.soc ?: 50.0, minArriveSoc = minArrive, maxChargeSoc = maxCharge,
    capacityKwh = own?.packKwh ?: vm.repo.capacityKwh ?: 50.0, consumption = own?.per100 ?: DEFAULT_CONSUMPTION,
    dcPrice = settings.dcPrice, preferred = settings.preferredNetworks,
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

/** The route to [dest], ready to use. The stations along it are loaded afterwards, see [stationsAlong]. */
private suspend fun planTrip(lat: Double, lon: Double, dest: Found, input: PlanInput, electric: Boolean): Result<Planned> = runCatching {
    val road = Routing.road(lat, lon, dest.lat, dest.lon) ?: throw java.io.IOException("no route")
    Planned.start(road, input, dest, electric)
}.onFailure { if (it is CancellationException) throw it }

/** The fast chargers along the route; throws when no server answered, so that is never "none found". */
private suspend fun stationsAlong(pl: Planned): List<Candidate> {
    // Corridor search: points every 3 km with a 2.5 km radius leave no gaps along the road.
    val road = pl.plan.road
    val found = Chargers(Http.client).alongRoute(Routing.sample(road.points, 3.0).map { it.lat to it.lon })
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val fine = Routing.sample(road.points, 0.5)
        found.map { c ->
            val (along, off) = Routing.project(fine, c.lat, c.lon)
            // Way there and back, roads are about a third longer than the straight line.
            Candidate(c.copy(preferred = Chargers.matches(c.operator, pl.input.preferred)), along, off * 2 * 1.3)
        }
    }
}

/** One stop: the chosen station and the alternatives; another choice plans the rest again. */
@Composable
private fun StopSheet(pl: Planned, index: Int, onDismiss: () -> Unit, onPick: (Candidate) -> Unit) {
    val p = P.c
    val st = pl.plan.stops[index]
    Sheet(stringResource(R.string.route_stop_title, index + 1), onDismiss) {
        Txt(
            st.at.charger.name + " · " + Fmt.pct(st.arriveSoc) + " → " + Fmt.pct(st.departSoc) + " · " + Fmt.duration(st.chargeMin * 60L) +
                " · " + stringResource(R.string.route_about, Fmt.euro(st.cost)),
            size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.route_alternatives))
        SheetCard {
            (listOf(st.at) + st.alternatives).forEach { c ->
                row {
                    val selected = c == st.at
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = !selected) { onPick(c) }.padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(c.charger.name, size = 15, maxLines = 1)
                            val detourMin = (c.detourKm / 50.0 * 60).toInt()
                            Txt(
                                listOfNotNull(
                                    c.charger.maxKw?.let { Fmt.n(it) + " kW" },
                                    if (detourMin < 1) stringResource(R.string.route_on_route) else stringResource(R.string.route_detour, detourMin),
                                    if (c.charger.preferred) stringResource(R.string.route_preferred) else null,
                                ).joinToString(" · "),
                                size = 12, color = p.muted, maxLines = 1,
                            )
                        }
                        if (selected) Txt(stringResource(R.string.selected), size = 13, color = p.active, weight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Txt(stringResource(R.string.route_replan_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
    }
}

/** The osmdroid map with car, chargers, route, numbered stops and destination. */
@Composable
private fun OsmMap(
    again: kotlinx.coroutines.flow.Flow<*>, car: GeoPoint?, chargers: List<Charger>, planned: Planned?,
    onCharger: (Charger) -> Unit, onStop: (Int) -> Unit,
    dropped: GeoPoint?, onLongPress: (GeoPoint) -> Unit, modifier: Modifier,
) {
    val p = P.c
    val ctx = LocalContext.current
    val map = remember {
        setUpOsm(ctx)
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0; maxZoomLevel = 19.0
            controller.setZoom(12.0)
        }
    }
    DisposableEffect(map) { onDispose { map.onDetach() } }
    // Centre on the car once it is known; fit the whole route once for each planning run, not again when the stops arrive.
    var centred by remember { mutableStateOf(false) }
    LaunchedEffect(car, centred) { if (car != null && !centred) { map.controller.setCenter(car); map.controller.setZoom(13.0); centred = true } }
    // Map tab tapped again: back to the car, a planned route stays.
    val carNow = androidx.compose.runtime.rememberUpdatedState(car)
    val still = app.plumen.ui.rememberAnimationsOff()
    LaunchedEffect(again, still) {
        again.collect { carNow.value?.let { c -> if (still) map.controller.setCenter(c) else map.controller.animateTo(c) } }
    }
    LaunchedEffect(planned?.run) {
        val pts = planned?.plan?.road?.points ?: return@LaunchedEffect
        val box = BoundingBox.fromGeoPointsSafe(pts.map { GeoPoint(it.lat, it.lon) }).increaseByScale(1.25f)
        map.post { map.zoomToBoundingBox(box, true, (90 * ctx.resources.displayMetrics.density).toInt()) }
    }
    val d = ctx.resources.displayMetrics.density
    val ring = p.active.toArgb(); val silver = p.silver.toArgb(); val gold = p.gold.toArgb()
    val paper = p.card.toArgb(); val ink = p.text.toArgb()
    // A long press anywhere drops a pin; the map is shown so the pin is in view.
    val press = androidx.compose.runtime.rememberUpdatedState(onLongPress)
    val events = remember {
        org.osmdroid.views.overlay.MapEventsOverlay(object : org.osmdroid.events.MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?) = false
            override fun longPressHelper(p: GeoPoint?): Boolean { p?.let { press.value(it) }; return p != null }
        })
    }
    LaunchedEffect(dropped) { dropped?.let { map.controller.animateTo(it) } }
    val pinDark = Color(0xFF121418).toArgb()
    AndroidView({ map }, modifier) { m ->
        m.overlayManager.tilesOverlay.setColorFilter(if (p.dark) DARK_TILES else null)
        m.overlays.clear()
        m.overlays.add(events)
        val plan = planned?.plan
        if (plan != null) {
            m.overlays.add(Polyline(m).apply {
                setPoints(plan.road.points.map { GeoPoint(it.lat, it.lon) })
                outlinePaint.color = ring
                outlinePaint.strokeWidth = 5f * d
                outlinePaint.strokeCap = Paint.Cap.ROUND
                setOnClickListener { _, _, _ -> false }
            })
            plan.stops.forEachIndexed { i, st ->
                m.overlays.add(marker(m, GeoPoint(st.at.charger.lat, st.at.charger.lon), pin(ctx, paper, ring, ring, null, "${i + 1}")) { onStop(i) })
            }
            val end = plan.road.points.last()
            m.overlays.add(marker(m, GeoPoint(end.lat, end.lon), pin(ctx, ink, paper, paper, FLAG, null)) { })
        }
        chargers.forEach { c ->
            val col = if (c.preferred) ring else silver
            m.overlays.add(marker(m, GeoPoint(c.lat, c.lon), pin(ctx, paper, col, col, BOLT, null)) { onCharger(c) })
        }
        if (car != null) m.overlays.add(marker(m, car, carDot(ctx, gold, paper)) { })
        if (dropped != null) m.overlays.add(Marker(m).apply {
            position = dropped; icon = dropPin(ctx, gold, pinDark)
            setAnchor(Marker.ANCHOR_CENTER, DROP_TIP)
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> true }
        })
        m.invalidate()
    }
}

private const val BOLT = "M13 2L4 14h7l-1 8 9-12h-7z"

/** Where the tip of the drop pin is, as a fraction of its height (path y 14.5 of 24, drawn from y 2.5). */
internal const val DROP_TIP = 12f / 13f

/** Gold teardrop pin with a dark dot, as in the map tab icon. */
internal fun dropPin(ctx: Context, gold: Int, dot: Int): Drawable {
    val d = ctx.resources.displayMetrics.density
    val w = (30 * d).toInt(); val h = (w * 13f / 9f).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    // Path box: x 7.8..16.2, y 3.5..14.5; drawn into x 7.5..16.5, y 2.5..15.5 (with stroke room).
    val sc = w / 9f
    c.scale(sc, sc); c.translate(-7.5f, -2.5f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val pth = androidx.core.graphics.PathParser.createPathFromPathData(Ic.DROP_PIN)
    paint.color = gold; c.drawPath(pth, paint)
    paint.style = Paint.Style.STROKE; paint.strokeWidth = 0.6f; paint.color = dot; paint.strokeJoin = Paint.Join.ROUND
    c.drawPath(pth, paint)
    paint.style = Paint.Style.FILL; c.drawCircle(12f, 7.6f, 1.6f, paint)
    return BitmapDrawable(ctx.resources, bmp)
}
private const val FLAG = "M5 21V4M5 4h11l-2 4 2 4H5"

private fun marker(m: MapView, at: GeoPoint, icon: Drawable, onClick: () -> Unit) = Marker(m).apply {
    position = at; this.icon = icon
    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    setInfoWindow(null)
    setOnMarkerClickListener { _, _ -> onClick(); true }
}

/** Round pin: [fill] inside, [ringColor] border, and either a line icon ([path], 24-unit) or a number in [glyph] colour. */
private fun pin(ctx: Context, fill: Int, ringColor: Int, glyph: Int, path: String?, text: String?): Drawable {
    val d = ctx.resources.displayMetrics.density
    val size = (30 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val r = size / 2f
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
    return BitmapDrawable(ctx.resources, bmp)
}

/** The car: a gold dot with a soft halo. */
private fun carDot(ctx: Context, gold: Int, paper: Int): Drawable {
    val d = ctx.resources.displayMetrics.density
    val size = (34 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val r = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = gold; paint.alpha = 60; c.drawCircle(r, r, r, paint)
    paint.alpha = 255; paint.color = paper; c.drawCircle(r, r, 9 * d, paint)
    paint.color = gold; c.drawCircle(r, r, 7 * d, paint)
    return BitmapDrawable(ctx.resources, bmp)
}

/** Hands a place to the navigation app chosen in the settings, else to any app that opens "geo:" links. */
private fun openNav(ctx: Context, lat: Double, lon: Double, name: String, pkg: String) {
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(name)})")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    val chosen = pkg.isNotEmpty() && runCatching { ctx.startActivity(Intent(intent).setPackage(pkg)) }.isSuccess
    if (!chosen) runCatching { ctx.startActivity(intent) }
}
