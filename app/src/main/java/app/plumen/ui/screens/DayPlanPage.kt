package app.plumen.ui.screens

import androidx.compose.foundation.layout.statusBarsPadding
import app.plumen.ui.oneLine
import app.plumen.domain.TripAltitude
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.data.Units
import app.plumen.db.TripCategory
import app.plumen.domain.DayPlan
import app.plumen.domain.MyPlace
import app.plumen.domain.PeriodStats
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.route.DayRoads
import app.plumen.route.Routing
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.Card
import app.plumen.ui.DayLine
import app.plumen.ui.DayMap
import app.plumen.ui.DayMapDialog
import app.plumen.ui.DayRoute
import app.plumen.ui.DayStop
import app.plumen.ui.Divider
import app.plumen.ui.FitTxt
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Segmented
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.Unfold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * All trips of a day with their map. A tap on a trip picks it: its way lights up on the map and
 * its details open; a second tap takes that back. [groups]: the trips, newest first.
 */
@Composable
internal fun DayPlanPage(vm: MainViewModel, opened: OpenDay, groups: List<TripGroup>, context: TripsContext, places: List<MyPlace>, openRaw: () -> Unit, onBack: () -> Unit) {
    val p = P.c
    // By the trip, not by the shown group: another category or an import can put the groups together anew.
    var picked by remember(opened) { mutableStateOf(opened.trip) }
    val selected = groups.firstOrNull { picked in it.ids }?.first?.id
    if (groups.isEmpty()) LaunchedEffect(Unit) { onBack() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        Row(Modifier.padding(top = 18.dp, bottom = 14.dp).clickable(role = Role.Button, onClick = onBack), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.back, stringResource(R.string.back), tint = p.muted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Txt(Fmt.dayTitle(opened.day), size = 22, weight = FontWeight.SemiBold, maxLines = 1)
        }
        PlanMap(vm, groups, context, places, selected)
        DayNumbers(remember(groups, context) { context.stats(groups) }, groups.size)
        Spacer(Modifier.height(10.dp))
        Card(padding = 6.dp) {
            // From morning to evening.
            groups.sortedBy { it.startTs }.forEachIndexed { i, g ->
                val on = g.first.id == selected
                if (i > 0) Divider()
                val shape = RoundedCornerShape(14.dp)
                val frame by animateColorAsState(p.active.copy(alpha = if (on) 1f else 0f), tween(250), label = "frame")
                val fill by animateColorAsState(p.active.copy(alpha = if (on) 0.06f else 0f), tween(250), label = "fill")
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(shape).background(fill).border(1.5.dp, frame, shape)) {
                    TripLine(
                        g, places, context.history, context.unsure(g),
                        Modifier.selectable(on, role = Role.Button) { picked = if (on) null else g.first.id }.padding(horizontal = 8.dp),
                    )
                    if (context.unsure(g)) DrivenOnNote(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp))
                    Unfold(on) { TripDetails(g, vm, context, places, openRaw) }
                }
            }
        }
        BottomBarSpace()
    }
}

/** Calculated ways of [legs] that fit the driven kilometres; [done] once each of them was looked at. */
private data class LegRoads(val lines: Map<DayPlan.Leg, List<DayPlan.Point>> = emptyMap(), val done: Boolean = false)

/** The ways kept on this phone at once, the others asked one after another. Nothing at all while it is not [on]. */
@Composable
private fun rememberRoads(legs: List<DayPlan.Leg>, on: Boolean): LegRoads {
    val ctx = LocalContext.current
    val roads by produceState(LegRoads(), legs, on) {
        value = LegRoads()
        if (!on) return@produceState
        val store = DayRoads.store(ctx)
        // Past an unknown place nobody knows how far it was.
        val wanted = legs.filter { it.km != null }.distinct()
        suspend fun line(leg: DayPlan.Leg, ways: List<DayRoads.Way>) = withContext(Dispatchers.Default) {
            DayRoads.choose(ways, leg.km!!)?.let { w -> runCatching { Routing.decode(w.line, 6) }.getOrNull() }?.map { DayPlan.Point(it.first, it.second) }?.takeIf { it.size > 1 }
        }
        val known = wanted.associateWith { store.known(it) }
        value = LegRoads(known.mapNotNull { (leg, ways) -> ways?.let { line(leg, it) }?.let { leg to it } }.toMap())
        for (leg in wanted.filter { known[it] == null }) {
            // Without an answer (no network, or the service is busy) the rest waits until the day is opened again.
            val ways = store.ways(leg) ?: break
            line(leg, ways)?.let { value = value.copy(lines = value.lines + (leg to it)) }
        }
        value = value.copy(done = true)
    }
    return roads
}

/** The day on a map; a tap on it opens it over the whole screen. Nothing while no position is known. */
@Composable
private fun PlanMap(vm: MainViewModel, groups: List<TripGroup>, context: TripsContext, places: List<MyPlace>, selected: Long?) {
    val p = P.c
    val settings by vm.settings.collectAsStateWithLifecycle()
    val on = settings.dayRoads
    val (stops, ways) = remember(groups) {
        val asc = groups.reversed()
        val stops = DayPlan.stops(asc.flatMap { DayPlan.stations(it).filterNotNull() })
        stops to asc.map { g -> g.first.id to DayPlan.legs(g, stops) }
    }
    if (stops.isEmpty()) return
    val roads = rememberRoads(remember(ways) { ways.flatMap { it.second } }, on)
    val routes = remember(ways, roads) {
        ways.map { (id, legs) -> DayRoute(id, legs.map { leg -> roads.lines[leg]?.let { DayLine(it, road = true) } ?: DayLine(listOf(leg.from, leg.to), road = false) }, listOfNotNull(legs.firstOrNull()?.from, legs.lastOrNull()?.to)) }
    }
    val about = remember(groups, context) { groups.firstOrNull(context::unsure)?.let { DayPlan.stations(it).last() }?.let { stops.indexOf(DayPlan.stopOf(it, stops)) } }
    val names = rememberNames(stops, places, about)
    val shown = stops.mapIndexed { i, s -> DayStop(s, names[i]) }
    val picked = routes.firstOrNull { it.id == selected }
    val hint = when {
        !on -> null
        picked == null -> stringResource(R.string.tap_trip_route)
        picked.lines.isEmpty() -> stringResource(R.string.road_nothing)
        // Which part of it has no known way is said below the map.
        picked.lines.all { it.road } || roads.done && picked.lines.any { it.road } -> stringResource(R.string.road_calculated)
        roads.done -> stringResource(R.string.road_none)
        else -> null
    }
    var big by remember { mutableStateOf(false) }
    // Asked once; afterwards the small button brings the question back.
    var asking by remember { mutableStateOf(!settings.dayRoadsAsked) }
    val askable = !on && ways.any { it.second.isNotEmpty() }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().heightIn(min = 290.dp).clip(shape).border(1.dp, p.border, shape)) {
        DayMap(routes, shown, selected, Modifier.matchParentSize(), hint) { big = true }
        Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(34.dp).clip(CircleShape).background(p.card).border(1.5.dp, p.border, CircleShape)
                .clickable(role = Role.Button) { big = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.expand, stringResource(R.string.tab_map), tint = p.text, modifier = Modifier.size(18.dp)) }
        if (askable && !asking) PButton(stringResource(R.string.show_roads), Modifier.align(Alignment.TopStart).padding(8.dp), icon = Ic.map, compact = true) { asking = true }
        androidx.compose.animation.AnimatedVisibility(
            askable && asking, Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.fadeIn(tween(300)), exit = androidx.compose.animation.fadeOut(tween(300)),
        ) {
            RoadsQuestion(
                no = { asking = false; vm.update { it.copy(dayRoadsAsked = true) } },
                yes = { asking = false; vm.update { it.copy(dayRoads = true, dayRoadsAsked = true) } },
            )
        }
    }
    val trip = groups.firstOrNull { it.first.id == selected }
    val caption = trip?.let { g ->
        val way = picked?.ends.orEmpty().mapNotNull { e -> shown.firstOrNull { it.at == e }?.name }.takeIf { it.size == 2 }
        val used = g.kwh?.let { Fmt.approx(g.kwhEstimated, Fmt.kwh(it)) } ?: g.fuelL?.let { Fmt.litres(it) }
        listOfNotNull(Fmt.time(g.startTs), way?.joinToString(" → ")).joinToString(" · ") to listOfNotNull(Fmt.km(g.distanceKm, 1), Fmt.duration(g.drivingSec), used).joinToString(" · ")
    }
    if (big) DayMapDialog(routes, shown, selected, hint, caption) { big = false }
    if (ways.any { it.second.isNotEmpty() }) Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(Ic.info, null, tint = p.muted, modifier = Modifier.padding(top = 1.dp).size(14.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Txt(stringResource(if (on) R.string.roads_note else R.string.roads_off_note), size = 12, color = p.muted)
            if (on && roads.done && routes.any { r -> r.lines.any { !it.road } }) Row(verticalAlignment = Alignment.CenterVertically) {
                val dots = Color(0xFF8A9099)
                Canvas(Modifier.width(18.dp).height(3.dp)) {
                    val r = size.height / 2
                    for (i in 0..3) drawCircle(dots, r, Offset(r + i * (size.width - 2 * r) / 3, r))
                }
                Spacer(Modifier.width(6.dp))
                Txt(stringResource(R.string.road_legend), size = 12, color = p.muted)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}

/** Before the first request: what goes where, and the choice. */
@Composable
private fun RoadsQuestion(no: () -> Unit, yes: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    // Below the round button, above the credit for the map.
    Column(
        Modifier.padding(start = 10.dp, end = 10.dp, top = 50.dp, bottom = 24.dp).fillMaxWidth().clip(shape).background(p.card.copy(alpha = 0.95f)).border(1.dp, p.border, shape)
            .clickable(remember { MutableInteractionSource() }, null) { }.padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Ic.info, null, tint = p.muted, modifier = Modifier.padding(top = 1.dp).size(14.dp))
            Spacer(Modifier.width(8.dp))
            Txt(stringResource(R.string.roads_ask), size = 12, color = p.muted)
        }
        Spacer(Modifier.height(9.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.not_now), Modifier.weight(1f), compact = true, onClick = no)
            PButton(stringResource(R.string.show_roads), Modifier.weight(1f), icon = Ic.map, accent = p.active, compact = true, onClick = yes)
        }
    }
}

/** Kilometres, trips, energy and cost of the day in one frame. */
@Composable
private fun DayNumbers(st: PeriodStats, trips: Int) {
    val line = P.c.muted.copy(alpha = 0.3f)
    val used = when {
        st.kwh > 0 || st.fuelL <= 0 -> (if (st.kwh > 0) Fmt.approx(st.kwhEstimated, Fmt.n(st.kwh, 1)) else "–") to "kWh"
        else -> Fmt.n(st.fuelL, 1) to "L"
    }
    val all = listOf(
        Fmt.dist(st.distanceKm) to Units.distance.short, trips.toString() to tripsLabel(trips), used,
        (if (st.hasCost) Fmt.approx(st.kwhEstimated, Fmt.money(st.cost)) else "–") to stringResource(R.string.cost),
    )
    Row(Modifier.fillMaxWidth().border(1.5.dp, line, RoundedCornerShape(16.dp)).padding(vertical = 10.dp)) {
        all.forEachIndexed { i, (value, unit) ->
            Figure(value, unit, 20, Modifier.weight(1f).drawBehind { if (i > 0) drawLine(line, Offset.Zero, Offset(0f, size.height), 1.dp.toPx()) }.padding(horizontal = 8.dp))
        }
    }
}

@Composable
private fun Figure(value: String, unit: String, size: Int, modifier: Modifier) {
    Column(modifier) {
        FitTxt(value, size, weight = FontWeight.SemiBold)
        FitTxt(unit, 12, P.c.muted)
    }
}

/** Start times that belong to a shown trip, also of the parts it was put together from. */
private fun rawSpan(g: TripGroup): LongRange = g.startTs - 60..maxOf(g.startTs, g.endTs - 1)

/** What the picked trip has to say beyond its line. */
@Composable
private fun TripDetails(g: TripGroup, vm: MainViewModel, context: TripsContext, places: List<MyPlace>, openRaw: () -> Unit) {
    val p = P.c
    val electric = vm.status.collectAsStateWithLifecycle().value?.powertrain == app.plumen.domain.Powertrain.ELECTRIC
    var levels by remember { mutableStateOf(false) }
    var how by remember { mutableStateOf(false) }
    var cat by remember(g) { mutableStateOf(if (app.plumen.tmpPage.contains("weg")) TripCategory.TAX else g.category) }
    val known = g.startSoc != null && g.endSoc != null
    val editable = electric && g.kwhOpen
    // Levels are typed in for one stretch between two charges.
    val stretch = remember(g, context) { app.plumen.domain.ManualSoc.editable(g.trips, context.charges) }
    val kwh = g.kwh
    val fuel = g.fuelL
    val none = kwh == null && fuel == null
    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
        if (none) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            // Battery levels known but the drop too small to calculate the energy.
            val enter = editable && !known
            Txt(
                stringResource(if (known) R.string.est_unknown else if (enter) R.string.no_use_enter else R.string.no_use),
                size = 13, color = p.muted, modifier = Modifier.weight(1f),
            )
            if (enter) { Spacer(Modifier.width(10.dp)); PButton(stringResource(R.string.soc_enter)) { levels = true } }
        } else Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = if (g.stoodMin == null) 10.dp else 6.dp)) {
            val st = remember(g, context) { context.stats(listOf(g)) }
            Figure(Fmt.duration(g.drivingSec), stringResource(R.string.trip_driving), 17, Modifier.weight(1f))
            if (kwh != null) Figure(Fmt.approx(g.kwhEstimated, Fmt.kwh(kwh)), stringResource(R.string.energy), 17, Modifier.weight(1f))
            else Figure(Fmt.litres(fuel), stringResource(R.string.fuel), 17, Modifier.weight(1f))
            Figure(if (st.hasCost) Fmt.approx(g.kwhEstimated, Fmt.money(st.cost)) else "–", stringResource(R.string.cost), 17, Modifier.weight(1f))
        }
        if (!none) WholeTime(g, Modifier.fillMaxWidth().padding(bottom = 12.dp), androidx.compose.ui.text.style.TextAlign.Center)
        Segmented(TripCategory.entries.map { it to categoryLabel(it) }, cat) { c -> cat = c; vm.setCategory(g.ids, c) }
        val auto by vm.autoTax.collectAsStateWithLifecycle()
        if (app.plumen.tmpPage.contains("weg") || cat == TripCategory.TAX && g.trips.all { it.startTs in auto }) Txt(stringResource(R.string.commute_auto), size = 12, color = p.muted, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        Spacer(Modifier.height(12.dp))
        Divider()
        Spacer(Modifier.height(4.dp))
        if (none) {
            Detail(Ic.clock, stringResource(R.string.trip_driving), Fmt.duration(g.drivingSec))
            WholeTime(g, Modifier.padding(start = 24.dp, bottom = 6.dp))
        }
        if (g.drivingSec > 0) Detail(Ic.gauge, stringResource(R.string.avg_speed), Fmt.speed(g.distanceKm / (g.drivingSec / 3600.0)))
        // Both kinds of energy in a plug-in hybrid.
        if (kwh != null && fuel != null) Detail(Ic.fuel, stringResource(R.string.fuel_used), Fmt.litres(fuel))
        val level = if (known) "${Fmt.n(g.startSoc)} → ${Fmt.n(g.endSoc)} %" else null
        // With a measured consumption the levels can be corrected too, but no longer change the energy.
        if (electric) Detail(
            Ic.battery, stringResource(R.string.battery), level ?: if (stretch != null) stringResource(R.string.soc_enter) else "–", if (known) p.text else p.muted,
            action = Ic.pen.takeIf { stretch != null }, actionLabel = stringResource(R.string.edit), onClick = if (stretch != null) ({ levels = true }) else null,
        )
        else if (level != null) Detail(Ic.battery, stringResource(R.string.battery), level)
        if (electric && g.socManual && !editable && !g.byLevel) Txt(stringResource(R.string.soc_replaced), size = 12, color = p.dim, modifier = Modifier.padding(start = 24.dp, bottom = 6.dp))
        g.temp?.let { Detail(Ic.cloudSun, stringResource(R.string.outside), Fmt.n(it) + " °C") }
        AltitudeRow(g, places, context.unsure(g))
        // Where the values come from, with the stored answers for this trip while they are kept.
        val saved by vm.rawTrips.collectAsStateWithLifecycle()
        val span = rawSpan(g)
        val n = remember(saved, span) { app.plumen.domain.TripRawLog.trips(saved, 1.0).filter { it.start != null && it.start in span }.sumOf { it.answers.size } }
        val source = when {
            g.trips.any { it.source == "cloud" } -> "Stellantis"
            g.trips.any { it.source == app.plumen.domain.TripFile.SOURCE } -> stringResource(R.string.source_file)
            else -> stringResource(R.string.source_log)
        }
        Detail(
            Ic.info, stringResource(R.string.data_source),
            when (n) { 0 -> source; 1 -> source + " · " + stringResource(R.string.raw_answer_one); else -> source + " · " + stringResource(R.string.raw_answers_n, n) },
            action = Ic.chevron.takeIf { n > 0 }, onClick = if (n > 0) ({ vm.openTripRaw(span); openRaw() }) else null,
        )
        val size = g.trips.firstOrNull { it.byLevel }?.packKwh
        if (size != null) Row(
            Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, role = androidx.compose.ui.semantics.Role.Button) { how = true }.padding(start = 24.dp, top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(stringResource(R.string.est_from_battery), size = 12, color = p.dim, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Icon(Ic.info, null, tint = p.dim, modifier = Modifier.size(14.dp))
        } else if (kwh != null && g.kwhEstimated) Txt(
            stringResource(if (g.trips.all { it.kwhEstimated }) R.string.est_from_battery else R.string.est_some_from_battery), size = 12, color = p.dim, modifier = Modifier.padding(start = 24.dp, bottom = 6.dp),
        )
    }
    if (levels && stretch != null) SocSheet(remember(stretch) { TripGroup(stretch) }, app.plumen.domain.ManualSoc.entryOf(stretch, g.trips).map { it.id }, vm) { levels = false }
    if (how) LevelSheet(g.trips.firstNotNullOfOrNull { t -> t.packKwh.takeIf { t.byLevel } } ?: 0.0, vm.levelUse.collectAsStateWithLifecycle().value.chargesLeft) { how = false }
}

/** The whole time with the stops, below the driving time. A narrow screen breaks it at the dot only. */
@Composable
private fun WholeTime(g: TripGroup, modifier: Modifier, align: androidx.compose.ui.text.style.TextAlign? = null) {
    val stood = g.stoodMin ?: return
    fun time(min: Int) = Fmt.duration(min * 60L)
    val parts = listOf(stringResource(R.string.trip_in_total, time(g.wholeMin)), stringResource(R.string.trip_stopped, time(stood)))
    Txt(parts.joinToString(" · ") { it.replace(' ', '\u00a0') }, size = 12, color = P.c.muted, modifier = modifier, align = align)
}

@Composable
private fun Detail(icon: ImageVector, label: String, value: String, color: Color = P.c.text, action: ImageVector? = null, actionLabel: String? = null, onClick: (() -> Unit)? = null) {
    val p = P.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp) else Modifier.heightIn(min = 32.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.muted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Txt(label, size = 13, color = p.muted, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Txt(value, size = 13, color = color)
        if (action != null) { Spacer(Modifier.width(6.dp)); Icon(action, actionLabel, tint = p.muted, modifier = Modifier.size(16.dp)) }
    }
}

/** How high the trip starts and ends. With one stop it stands between them; with more, or without room, each has its line below. */
@Composable
private fun AltitudeRow(g: TripGroup, places: List<MyPlace>, unsure: Boolean) {
    val p = P.c
    val way = remember(g, unsure) { TripAltitude.way(g, unsure) }
    if (way.isEmpty()) return
    val label = stringResource(R.string.altitude)
    fun n(v: Double?) = v?.let { Fmt.n(if (Math.round(it) == 0L) 0.0 else it).replace("-", "\u2212") } ?: "–"
    val ends = n(way.first()) + " → " + n(way.last()) + " m"
    val all = (listOf(way.first()) + way.drop(1).dropLast(1).filterNotNull() + listOf(way.last())).joinToString(" → ") { n(it) } + " m"
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = 13.sp, letterSpacing = 0.sp))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Icon, gaps, and a little air between the words and the values.
        val room = with(LocalDensity.current) { (maxWidth - 40.dp).toPx() }
        val fits = g.count <= 2 && remember(all, label, room, style) { measurer.oneLine(label, style).size.width + measurer.oneLine(all, style).size.width <= room }
        if (fits || g.count == 1) { Detail(Ic.mountain, label, all); return@BoxWithConstraints }
        var open by rememberSaveable(g.first.id) { mutableStateOf(false) }
        Column {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { open = !open }
                    .semantics { if (open) collapse { open = false; true } else expand { open = true; true } }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ic.mountain, null, tint = p.muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Txt(label, size = 13, color = p.muted, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Txt(ends, size = 13)
                Spacer(Modifier.width(6.dp))
                Icon(Ic.chevron, null, tint = p.muted, modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = if (open) 270f else 90f })
            }
            Unfold(open) {
                val names = tripNames(g, places, unsure)
                Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 22.dp, bottom = 8.dp)) {
                    way.forEachIndexed { i, alt ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).semantics(mergeDescendants = true) {}) {
                            Txt(names[i], size = 13, color = p.muted, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(12.dp))
                            Txt(if (alt == null) "–" else n(alt) + " m", size = 13)
                        }
                    }
                }
            }
        }
    }
}

/** Battery levels typed in for a trip without a measured consumption, or its stretch [g] between two charges; the energy follows from them. [entered]: the trips that "Clear" hands back. */
@Composable
private fun SocSheet(g: TripGroup, entered: List<Long>, vm: MainViewModel, onDismiss: () -> Unit) {
    val p = P.c
    // -1 = empty, shown as a dash at the left end.
    val stops = remember { (-1..100).toList() }
    var start by remember { mutableStateOf(g.startSoc?.let { Math.round(it).toInt() } ?: -1) }
    var end by remember { mutableStateOf(g.endSoc?.let { Math.round(it).toInt() } ?: -1) }
    // What the sliders show while a finger is on them.
    var startNow by remember { mutableStateOf(start) }
    var endNow by remember { mutableStateOf(end) }
    val both = startNow >= 0 && endNow >= 0
    val format: (Int) -> String = { if (it < 0) "–" else "$it %" }
    val trips by vm.trips.collectAsStateWithLifecycle()
    val capacity = vm.repo.capacityKwh; val fixed = vm.repo.fixedSize
    val size = remember(trips, capacity, fixed) { Stats.fullKwh(trips, System.currentTimeMillis() / 1000, capacity, fixed) }
    val kwh = if (both) app.plumen.domain.ManualSoc.kwh(startNow.toDouble(), endNow.toDouble(), size) else null
    val fits = kwh == null || app.plumen.domain.ManualSoc.fits(g.trips, kwh)
    Sheet(stringResource(R.string.soc_title), onDismiss) {
        Txt(
            Fmt.weekday(Stats.date(g.startTs)) + ", " + Fmt.shortDate(Stats.date(g.startTs)) + " · " + Fmt.time(g.startTs) + " → " + Fmt.time(g.endTs) + " · " + Fmt.km(g.distanceKm, 1),
            size = 13, color = p.muted,
        )
        Spacer(Modifier.height(16.dp))
        Card(padding = 12.dp) {
            app.plumen.ui.StepSlider(
                stringResource(R.string.start), start, stops, format, onMove = { startNow = it },
                buttons = stringResource(R.string.soc_start_less) to stringResource(R.string.soc_start_more),
            ) { start = it; startNow = it }
            Spacer(Modifier.height(12.dp))
            app.plumen.ui.StepSlider(
                stringResource(R.string.end), end, stops, format, onMove = { endNow = it },
                buttons = stringResource(R.string.soc_end_less) to stringResource(R.string.soc_end_more),
            ) { end = it; endNow = it }
            Spacer(Modifier.height(8.dp))
            if (both && endNow >= startNow) Txt(stringResource(R.string.soc_order), size = 13, color = p.yellow)
            else if (!fits) Txt(stringResource(R.string.soc_too_little), size = 13, color = p.yellow)
            else if (g.kwhOpen) Txt(
                kwh?.let { "\u2248 " + Fmt.kwh(it) + " · \u2248 " + Fmt.useUnit(it / g.distanceKm.coerceAtLeast(0.1) * 100) } ?: "–",
                size = 14, weight = FontWeight.SemiBold, color = if (kwh != null) p.text else p.dim,
            )
        }
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(if (g.kwhOpen) R.string.soc_hint else R.string.soc_measured), size = 12, color = p.dim)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.clear), Modifier.weight(1f), enabled = entered.isNotEmpty()) { vm.setTripSoc(entered, null); onDismiss() }
            val ok = both && startNow > endNow && fits
            PButton(stringResource(R.string.save), Modifier.weight(1f), selected = ok, enabled = ok) { vm.setTripSoc(g.ids, startNow.toDouble() to endNow.toDouble()); onDismiss() }
        }
    }
}

/** Preview only: invented trips. */
@Composable
internal fun TmpAlt(vm: MainViewModel, page: String) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val day = java.time.LocalDate.now().minusDays(1)
    val zone = java.time.ZoneId.systemDefault()
    fun group(vararg st: Triple<String, Double?, Double>): TripGroup {
        var t = day.atTime(9, 12).atZone(zone).toEpochSecond(); var soc = 78.0
        return TripGroup(st.toList().zipWithNext().mapIndexed { i, (a, b) ->
            val sec = (b.third / 38 * 3600).toLong(); val s0 = soc; soc -= b.third * 0.36
            app.plumen.db.Trip(id = 100L + i, vehicleId = "demo", startTs = t, endTs = t + sec, distanceKm = b.third, kwh = b.third * 0.168, avgSpeed = 38.0, startSoc = s0, endSoc = soc,
                startAlt = a.second, endAlt = b.second, temp = 6.0, source = "cloud", category = TripCategory.PRIVATE, startAddress = a.first, endAddress = b.first).also { t += sec + 540 }
        })
    }
    val g = remember(page) { when {
        page.startsWith("altnull") -> group(Triple("Wedel, Musterweg", null, 0.0), Triple("Pinneberg, Musterallee", 12.0, 11.8), Triple("Norderstedt, Am Musterwald", null, 15.6), Triple("Hamburg, Beispielufer", -2.0, 20.9))
        page.startsWith("alt1") -> group(Triple("Wedel, Musterweg", 3.0, 0.0), Triple("Hamburg, Beispielufer", 1.0, 21.4))
        page.startsWith("alt5") -> group(Triple("Wedel, Musterweg", 3.0, 0.0), Triple("Pinneberg, Musterallee", 12.0, 11.8), Triple("Norderstedt, Am Musterwald", 31.0, 15.6), Triple("Hamburg, Beispielufer", 1.0, 20.9))
        page.startsWith("alt2") -> group(Triple("Wedel, Musterweg", 3.0, 0.0), Triple("Pinneberg, Musterallee", 12.0, 11.8), Triple("Hamburg, Beispielufer", 1.0, 19.6))
        else -> group(Triple("Wedel, Musterweg", 3.0, 0.0), Triple("Pinneberg, Musterallee", 12.0, 11.8), Triple("Quickborn, Beispielstraße", 19.0, 13.1), Triple("Norderstedt, Am Musterwald", 31.0, 10.2),
            Triple("Ahrensburg, Beispielring", 44.0, 19.3), Triple("Reinbek, Mustertwiete", 23.0, 18.7), Triple("Hamburg, Beispielufer", 1.0, 20.9))
    } }
    Box(Modifier.fillMaxSize().background(P.c.background).statusBarsPadding()) {
        DayPlanPage(vm, OpenDay(day, g.first.id), listOf(g), TripsContext(emptyList(), settings, emptyList(), java.time.LocalDate.now()), emptyList(), {}) {}
    }
}
