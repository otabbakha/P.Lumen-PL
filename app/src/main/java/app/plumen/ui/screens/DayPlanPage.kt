package app.plumen.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.db.TripCategory
import app.plumen.domain.DayPlan
import app.plumen.domain.MyPlace
import app.plumen.domain.PeriodStats
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.Card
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
        PlanMap(groups, places, selected)
        DayNumbers(remember(groups, context) { context.stats(groups) }, groups.size)
        Spacer(Modifier.height(10.dp))
        Card(padding = 6.dp) {
            groups.forEachIndexed { i, g ->
                val on = g.first.id == selected
                if (i > 0) Divider()
                val shape = RoundedCornerShape(14.dp)
                val frame by animateColorAsState(p.active.copy(alpha = if (on) 1f else 0f), tween(250), label = "frame")
                val fill by animateColorAsState(p.active.copy(alpha = if (on) 0.06f else 0f), tween(250), label = "fill")
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(shape).background(fill).border(1.5.dp, frame, shape)) {
                    TripLine(
                        g, places, context.history,
                        Modifier.selectable(on, role = Role.Button) { picked = if (on) null else g.first.id }.padding(horizontal = 8.dp),
                    )
                    Unfold(on) { TripDetails(g, vm, context, openRaw) }
                }
            }
        }
        BottomBarSpace()
    }
}

/** The day on a map; a tap on it opens it over the whole screen. Nothing while no position is known. */
@Composable
private fun PlanMap(groups: List<TripGroup>, places: List<MyPlace>, selected: Long?) {
    val p = P.c
    val (stops, routes) = remember(groups) {
        val ways = groups.reversed().map { g -> g.first.id to DayPlan.stations(g).filterNotNull() }
        val stops = DayPlan.stops(ways.flatMap { it.second })
        stops to ways.map { (id, points) -> DayRoute(id, points.map { DayPlan.stopOf(it, stops) }) }
    }
    if (stops.isEmpty()) return
    val names = rememberNames(stops, places)
    val shown = stops.mapIndexed { i, s -> DayStop(s, names[i]) }
    var big by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().height(290.dp).clip(shape).border(1.dp, p.border, shape)) {
        DayMap(routes, shown, selected, Modifier.fillMaxSize()) { big = true }
        if (selected == null) Txt(
            stringResource(R.string.tap_trip_route), size = 12, color = p.muted,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 8.dp, end = 54.dp).clip(RoundedCornerShape(10.dp)).background(p.card.copy(alpha = 0.88f)).padding(horizontal = 9.dp, vertical = 5.dp),
        )
        Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(34.dp).clip(CircleShape).background(p.card).border(1.5.dp, p.border, CircleShape)
                .clickable(role = Role.Button) { big = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.expand, stringResource(R.string.tab_map), tint = p.text, modifier = Modifier.size(18.dp)) }
    }
    if (big) DayMapDialog(routes, shown, selected) { big = false }
    Spacer(Modifier.height(12.dp))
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
        Fmt.n(st.distanceKm) to "km", trips.toString() to stringResource(R.string.tab_trips), used,
        (if (st.hasCost) Fmt.approx(st.kwhEstimated, Fmt.euro(st.cost)) else "–") to stringResource(R.string.cost),
    )
    Row(Modifier.fillMaxWidth().border(1.5.dp, line, RoundedCornerShape(16.dp)).padding(vertical = 10.dp)) {
        all.forEachIndexed { i, (value, unit) ->
            Figure(value, unit, 20, Modifier.weight(1f).drawBehind { if (i > 0) drawLine(line, Offset.Zero, Offset(0f, size.height), 1.dp.toPx()) }.padding(horizontal = 4.dp))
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
private fun TripDetails(g: TripGroup, vm: MainViewModel, context: TripsContext, openRaw: () -> Unit) {
    val p = P.c
    val electric = vm.status.collectAsStateWithLifecycle().value?.powertrain == app.plumen.domain.Powertrain.ELECTRIC
    var levels by remember { mutableStateOf(false) }
    var cat by remember(g) { mutableStateOf(g.category) }
    val known = g.startSoc != null && g.endSoc != null
    val editable = electric && g.kwhOpen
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
        } else Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp)) {
            val st = remember(g, context) { context.stats(listOf(g)) }
            Figure(Fmt.duration(g.drivingSec), stringResource(R.string.duration), 17, Modifier.weight(1f))
            if (kwh != null) Figure(Fmt.approx(g.kwhEstimated, Fmt.kwh(kwh)), stringResource(R.string.energy), 17, Modifier.weight(1f))
            else Figure(Fmt.litres(fuel), stringResource(R.string.fuel), 17, Modifier.weight(1f))
            Figure(if (st.hasCost) Fmt.approx(g.kwhEstimated, Fmt.euro(st.cost)) else "–", stringResource(R.string.cost), 17, Modifier.weight(1f))
        }
        Segmented(TripCategory.entries.map { it to categoryLabel(it) }, cat) { c -> cat = c; vm.setCategory(g.ids, c) }
        Spacer(Modifier.height(12.dp))
        Divider()
        Spacer(Modifier.height(4.dp))
        if (none) Detail(Ic.clock, stringResource(R.string.duration), Fmt.duration(g.drivingSec))
        if (g.drivingSec > 0) Detail(Ic.gauge, stringResource(R.string.avg_speed), Fmt.n(g.distanceKm / (g.drivingSec / 3600.0)) + " km/h")
        // Both kinds of energy in a plug-in hybrid.
        if (kwh != null && fuel != null) Detail(Ic.fuel, stringResource(R.string.fuel_used), Fmt.litres(fuel))
        val level = if (known) "${Fmt.n(g.startSoc)} → ${Fmt.n(g.endSoc)} %" else null
        // With a measured consumption the levels can be corrected too, but no longer change the energy.
        if (electric) Detail(
            Ic.battery, stringResource(R.string.battery), level ?: stringResource(R.string.soc_enter), if (known) p.text else p.muted,
            action = Ic.pen, actionLabel = stringResource(R.string.edit),
        ) { levels = true }
        else if (level != null) Detail(Ic.battery, stringResource(R.string.battery), level)
        if (electric && g.socManual && !editable) Txt(stringResource(R.string.soc_replaced), size = 12, color = p.dim, modifier = Modifier.padding(start = 24.dp, bottom = 6.dp))
        g.temp?.let { Detail(Ic.cloudSun, stringResource(R.string.outside), Fmt.n(it) + " °C") }
        g.altDiff?.let { Detail(Ic.mountain, stringResource(R.string.elevation), (if (it >= 0) "+" else "−") + Fmt.n(kotlin.math.abs(it)) + " m") }
        // Where the values come from, with the stored answers for this trip while they are kept.
        val saved by vm.rawTrips.collectAsStateWithLifecycle()
        val span = rawSpan(g)
        val n = remember(saved, span) { app.plumen.domain.TripRawLog.trips(saved, 1.0).filter { it.start != null && it.start in span }.sumOf { it.answers.size } }
        val source = if (g.trips.any { it.source == "cloud" }) "Stellantis" else stringResource(R.string.source_log)
        Detail(
            Ic.info, stringResource(R.string.data_source),
            when (n) { 0 -> source; 1 -> source + " · " + stringResource(R.string.raw_answer_one); else -> source + " · " + stringResource(R.string.raw_answers_n, n) },
            action = Ic.chevron.takeIf { n > 0 }, onClick = if (n > 0) ({ vm.openTripRaw(span); openRaw() }) else null,
        )
        if (kwh != null && g.kwhEstimated) Txt(stringResource(R.string.est_from_battery), size = 12, color = p.dim, modifier = Modifier.padding(start = 24.dp, bottom = 6.dp))
    }
    if (levels) SocSheet(g, vm) { levels = false }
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

/** Battery levels typed in for a trip without a measured consumption; the energy follows from them. */
@Composable
private fun SocSheet(g: TripGroup, vm: MainViewModel, onDismiss: () -> Unit) {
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
            else if (g.kwhOpen) {
                val kwh = if (both) app.plumen.domain.ManualSoc.kwh(startNow.toDouble(), endNow.toDouble(), vm.repo.capacityKwh) else null
                Txt(
                    kwh?.let { "\u2248 " + Fmt.kwh(it) + " · \u2248 " + Fmt.n(it / g.distanceKm.coerceAtLeast(0.1) * 100, 1) + " kWh/100" } ?: "–",
                    size = 14, weight = FontWeight.SemiBold, color = if (kwh != null) p.text else p.dim,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(if (g.kwhOpen) R.string.soc_hint else R.string.soc_measured), size = 12, color = p.dim)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.clear), Modifier.weight(1f), enabled = g.socManual) { vm.setTripSoc(g.ids, null); onDismiss() }
            val ok = both && startNow > endNow
            PButton(stringResource(R.string.save), Modifier.weight(1f), selected = ok, enabled = ok) { vm.setTripSoc(g.ids, startNow.toDouble() to endNow.toDouble()); onDismiss() }
        }
    }
}
