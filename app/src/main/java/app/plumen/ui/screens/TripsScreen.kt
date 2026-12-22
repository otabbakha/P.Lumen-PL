package app.plumen.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.db.TripCategory
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.export.Exporter
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.rememberPlace
import androidx.compose.foundation.border
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Segmented
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.SmallButton
import app.plumen.ui.ChipFlow
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import java.time.LocalDate

/** One entry of a week: a (merged) trip. Charging sessions live under Statistics. */
private sealed interface WeekItem { val ts: Long }
private data class TripItem(val g: TripGroup) : WeekItem { override val ts get() = g.startTs }

@Composable
fun TripsScreen(vm: MainViewModel, again: kotlinx.coroutines.flow.Flow<*>, openSettings: (SettingsPage) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val trips by vm.trips.collectAsStateWithLifecycle()
    val comparable by vm.comparableTrips.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val charges by vm.charges.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<TripCategory?>(null) }
    val expanded = remember { mutableStateMapOf<Int, Boolean>() }
    var open by remember { mutableStateOf<TripGroup?>(null) }

    val shown = trips.filter { filter == null || it.category == filter }
    val groups = remember(shown, settings.mergePauseMinutes) { Stats.merge(shown, settings.mergePauseMinutes) }
    val weeks = remember(groups) {
        val items: List<WeekItem> = groups.map { TripItem(it) }
        Stats.byWeek(items.sortedByDescending { it.ts }) { it.ts }
    }

    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    app.plumen.ui.ScrollUpOn(again, list)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
        item {
            Txt(stringResource(R.string.tab_trips), size = 26, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 22.dp, bottom = 14.dp))
            SectionLabel(stringResource(R.string.km_per_day))
            Card { DayBars(trips) }
            Spacer(Modifier.height(14.dp))
            // Header: count + compact export of exactly what the filter shows.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(
                    stringResource(R.string.tab_trips).uppercase() + "  " + groups.size, size = 12, color = p.dim,
                    weight = FontWeight.SemiBold, letter = 1f, modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                SmallButton("PDF", Ic.download, enabled = groups.isNotEmpty()) { Exporter.pdf(ctx, groups) }
                Spacer(Modifier.width(8.dp))
                SmallButton("CSV", Ic.download, enabled = groups.isNotEmpty()) { Exporter.csv(ctx, groups) }
            }
            Spacer(Modifier.height(10.dp))
            ChipFlow {
                Chip(stringResource(R.string.all), filter == null) { filter = null }
                TripCategory.entries.forEach { c -> Chip(categoryLabel(c), filter == c, dot = categoryColor(c)) { filter = c } }
            }
            Spacer(Modifier.height(12.dp))
            if (weeks.isEmpty()) {
                Txt(stringResource(R.string.no_trips), color = p.muted, modifier = Modifier.padding(vertical = 24.dp))
                PButton(stringResource(R.string.import_history), Modifier.fillMaxWidth(), icon = Ic.cloud) { vm.importTrips() }
            }
        }
        weeks.forEachIndexed { index, w ->
            val key = w.year * 100 + w.week
            val isOpen = expanded[key] ?: (index == 0)
            item(key = "w$key") {
                WeekCard(w, isOpen, shown, charges, settings, comparable, onToggle = { expanded[key] = !isOpen }) { open = it }
            }
        }
        item { BottomBarSpace() }
    }

    open?.let { g -> TripSheet(g, trips, comparable, vm, openRaw = { open = null; openSettings(SettingsPage.RAW) }) { open = null } }
}

@Composable
private fun DayBars(trips: List<app.plumen.db.Trip>) {
    val p = P.c
    val today = LocalDate.now(Stats.zone)
    val bars = Stats.perDay(trips, 14, today)
    val max = bars.maxOfOrNull { it.km }?.takeIf { it > 0 } ?: 1.0
    val avg = bars.map { it.km }.average()
    // Tapping a bar selects it: it fills blue from the bottom up, gets a light frame (top and sides)
    // and the header shows that day. Tapping it again (or another bar) switches back or over.
    var sel by remember { mutableStateOf<LocalDate?>(null) }
    val day = sel?.let { d -> bars.firstOrNull { it.date == d } }
    if (day == null) {
        Row(Modifier.fillMaxWidth().height(44.dp)) {
            Txt(stringResource(R.string.avg_per_day, Fmt.km(avg)), size = 12, color = p.muted, modifier = Modifier.weight(1f))
            Txt(stringResource(R.string.total_14_days, Fmt.km(bars.sumOf { it.km })), size = 12, color = p.muted)
        }
    } else {
        val dayTrips = trips.filter { Stats.date(it.startTs) == day.date }
        // Average over the trips with a known energy use only.
        val day100 = app.plumen.domain.TripGroup(dayTrips.sortedBy { it.startTs }).takeIf { dayTrips.isNotEmpty() }
        val cons = day100?.kwhPer100?.let { Fmt.approx(day100.kwhEstimated, Fmt.n(it, 1) + " kWh/100") } ?: day100?.lPer100?.let { Fmt.n(it, 1) + " L/100" }
        Row(Modifier.fillMaxWidth().height(44.dp)) {
            Column(Modifier.weight(1f)) {
                Txt(Fmt.weekday(day.date) + ", " + Fmt.shortDate(day.date), size = 12, weight = FontWeight.SemiBold)
                Txt(tripsText(dayTrips.size), size = 11, color = p.muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Txt(Fmt.km(day.km), size = 12, weight = FontWeight.SemiBold)
                Txt(cons ?: "–", size = 11, color = p.muted)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    // Bars grow once from the base line (no spring, so nothing bounces); the labels sit in their own row so none is pushed out.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().height(72.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEachIndexed { i, b ->
            val target = ((b.km / max).toFloat()).coerceIn(0.03f, 1f)
            val h by animateFloatAsState(
                if (shown) target else 0.03f,
                tween(durationMillis = 520, delayMillis = 30 * i, easing = FastOutSlowInEasing), label = "bar",
            )
            val on = b.date == sel
            val fill by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 450 else 200, easing = FastOutSlowInEasing), label = "fill")
            val base = if (b.date == today) p.gold else p.muted.copy(alpha = 0.55f)
            val shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .clickable(interactionSource = none, indication = null) { sel = if (on) null else b.date },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight(h)
                        .then(if (fill > 0f) Modifier.drawBehind {
                            // soft blue glow behind the selected bar
                            drawRoundRect(p.blue.copy(alpha = 0.28f * fill), topLeft = androidx.compose.ui.geometry.Offset(-3.dp.toPx(), -3.dp.toPx()),
                                size = androidx.compose.ui.geometry.Size(size.width + 6.dp.toPx(), size.height + 3.dp.toPx()),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()))
                        } else Modifier)
                        .clip(shape).background(base)
                        .drawWithContent {
                            drawContent()
                            if (fill > 0f) {
                                val fh = size.height * fill
                                drawRect(p.blue, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fh), size = androidx.compose.ui.geometry.Size(size.width, fh))
                                // frame on top and both sides, open at the bottom
                                val sw = 1.5f.dp.toPx(); val r = 3.dp.toPx()
                                val frame = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(sw / 2, size.height); lineTo(sw / 2, r)
                                    quadraticBezierTo(sw / 2, sw / 2, r, sw / 2); lineTo(size.width - r, sw / 2)
                                    quadraticBezierTo(size.width - sw / 2, sw / 2, size.width - sw / 2, r); lineTo(size.width - sw / 2, size.height)
                                }
                                drawPath(frame, androidx.compose.ui.graphics.Color(0xFF9CC8F5).copy(alpha = fill), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                            }
                        },
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bars.forEach { b ->
            val on = b.date == sel
            Txt(Fmt.weekday(b.date).take(2), size = 9, color = if (on) p.blue else p.dim, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, align = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * One week as a card: week badge, dates, small facts (trips, consumption, cost, categories) and a
 * bar per weekday (busiest day gold). Open, it lists the trips by day as a small timeline.
 */
@Composable
private fun WeekCard(
    w: app.plumen.domain.WeekGroup<WeekItem>, isOpen: Boolean, shown: List<app.plumen.db.Trip>, charges: List<app.plumen.db.Charge>,
    settings: app.plumen.data.AppSettings, history: List<app.plumen.db.Trip>, onToggle: () -> Unit, onTrip: (TripGroup) -> Unit,
) {
    val groups = w.items.filterIsInstance<TripItem>().map { it.g }
    val st = remember(w, shown, charges, settings) {
        Stats.period(shown, charges, w.from, w.to.plusDays(1), app.plumen.domain.Pricing.typical(settings), settings.fuelPrice)
    }
    val perDay = remember(w) { (0L..6L).map { d -> val day = w.from.plusDays(d); groups.filter { Stats.date(it.startTs) == day }.sumOf { it.distanceKm } } }
    WeekCardShell(
        w.week, w.from, w.to, isOpen, onToggle,
        total = Fmt.km(groups.sumOf { it.distanceKm }), perDay = perDay,
        chips = {
            WeekChip(tripsText(groups.size))
            (st.kwhPer100?.let { Fmt.approx(st.kwhEstimated, Fmt.n(it, 1) + " kWh/100") } ?: st.lPer100?.let { Fmt.n(it, 1) + " L/100" })?.let { WeekChip(it) }
            if (st.hasCost) WeekChip(Fmt.euro(st.cost))
        },
        below = {
            // Categories get their own full-width line, so Private, Tax and Business fit side by side.
            val cats = TripCategory.entries.mapNotNull { c -> groups.count { it.category == c }.takeIf { it > 0 }?.let { c to it } }
            if (cats.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                ChipFlow { cats.forEach { (c, n) -> WeekChip(categoryLabel(c) + " " + n, categoryColor(c)) } }
            }
        },
    ) {
        groups.groupBy { Stats.date(it.startTs) }.forEach { (day, list) ->
            DayLabel(day)
            list.forEach { g -> TripRow(g, history) { onTrip(g) } }
        }
    }
}

/** A trip as a small timeline: start and end place with times, distance, and consumption compared with the usual. */
@Composable
private fun TripRow(g: TripGroup, history: List<app.plumen.db.Trip>, onClick: () -> Unit) {
    val p = P.c
    val first = g.first
    val last = g.trips.last()
    val from by rememberPlace(first.startLat, first.startLon)
    val to by rememberPlace(last.endLat, last.endLon)
    val eco = remember(g, history) { Stats.ecoPct(g, history) }
    val cons = g.kwhPer100?.let { Fmt.approx(g.kwhEstimated, Fmt.n(it, 1) + " kWh/100") } ?: g.lPer100?.let { Fmt.n(it, 1) + " L/100" }
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Divider()
    Row(Modifier.fillMaxWidth().clickable(interactionSource = none, indication = null, onClick = onClick).padding(vertical = 10.dp, horizontal = 2.dp)) {
        // Timeline: open circle (start), line, filled dot (end).
        Column(Modifier.width(12.dp).padding(top = 4.dp).height(46.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape).border(2.dp, p.muted, androidx.compose.foundation.shape.CircleShape))
            Box(Modifier.width(2.dp).weight(1f).padding(vertical = 2.dp).background(p.border))
            Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape).background(p.text))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Txt(from ?: stringResource(R.string.start), size = 14, maxLines = 1, modifier = Modifier.weight(1f))
                Txt(Fmt.time(g.startTs), size = 12, color = p.dim)
            }
            Spacer(Modifier.height(10.dp))
            Row {
                Txt(to ?: stringResource(R.string.destination), size = 14, maxLines = 1, modifier = Modifier.weight(1f))
                Txt(Fmt.time(g.endTs), size = 12, color = p.dim)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.width(100.dp), horizontalAlignment = Alignment.End) {
            Txt(Fmt.km(g.distanceKm, 1), size = 16, weight = FontWeight.SemiBold, maxLines = 1)
            if (cons != null) {
                val c = when { eco == null -> p.muted; eco >= 5 -> p.green; eco <= -5 -> p.red; else -> p.muted }
                Spacer(Modifier.height(4.dp))
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (c == p.muted) p.surface else c.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                    Txt(cons, size = 11, color = c, weight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            val extra = listOfNotNull(
                if (g.count > 1) stringResource(R.string.n_merged, g.count) else null,
                if (g.category != TripCategory.PRIVATE) categoryLabel(g.category) else null,
            ).joinToString(" · ")
            if (extra.isNotEmpty()) Txt(extra, size = 10, color = p.muted, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

/** Start times that belong to a shown trip, also of the parts it was put together from. */
private fun rawSpan(g: TripGroup): LongRange = g.startTs - 60..maxOf(g.startTs, g.endTs - 1)

@Composable
private fun TripSheet(opened: TripGroup, history: List<app.plumen.db.Trip>, comparable: List<app.plumen.db.Trip>, vm: MainViewModel, openRaw: () -> Unit, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    // The saved state of the opened trips, so a change (battery levels, a new import) shows at once.
    val g = remember(opened, history) { val now = history.associateBy { it.id }; TripGroup(opened.trips.map { now[it.id] ?: it }) }
    val electric = vm.status.collectAsStateWithLifecycle().value?.powertrain == app.plumen.domain.Powertrain.ELECTRIC
    var levels by remember { mutableStateOf(false) }
    var cat by remember(g) { mutableStateOf(g.category) }
    Sheet(Fmt.date(Stats.date(g.startTs)) + " · " + Fmt.time(g.startTs), onDismiss) {
        // Map right in the sheet (needs the Google Maps key); tap it to open it over the whole screen.
        val points = remember(opened) { app.plumen.ui.tripPoints(g) }
        var big by remember { mutableStateOf(false) }
        if (points.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, p.border, RoundedCornerShape(16.dp))) {
                app.plumen.ui.TripMap(points, Modifier.fillMaxSize()) { big = true }
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(34.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(p.card).border(1.5.dp, p.border, androidx.compose.foundation.shape.CircleShape).clickable { big = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.expand, null, tint = p.text, modifier = Modifier.size(18.dp)) }
            }
            if (big) app.plumen.ui.TripMapDialog(points) { big = false }
            Spacer(Modifier.height(8.dp))
        }
        val from by rememberPlace(g.first.startLat, g.first.startLon)
        val to by rememberPlace(g.trips.last().endLat, g.trips.last().endLon)
        if (from != null || to != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Txt(from ?: "–", size = 12, color = p.muted, maxLines = 1, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Txt(to ?: "–", size = 12, color = p.muted, maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
        }
        val speed = if (g.drivingSec > 0) g.distanceKm / (g.drivingSec / 3600.0) else null
        val eco = Stats.ecoPct(g, comparable)
        SheetCard {
            row { SheetLine(stringResource(R.string.distance), Fmt.km(g.distanceKm, 1), icon = Ic.route) }
            row { SheetLine(stringResource(R.string.duration), Fmt.duration(g.drivingSec), icon = Ic.clock) }
            row { SheetLine(stringResource(R.string.avg_speed), Fmt.n(speed) + " km/h", icon = Ic.gauge) }
            val est = g.kwhEstimated
            g.kwh?.let { v ->
                row {
                    Column {
                        SheetLine(stringResource(R.string.energy), Fmt.approx(est, Fmt.kwh(v)) + "  (" + Fmt.approx(est, Fmt.n(g.kwhPer100, 1) + " kWh/100") + ")", icon = Ic.bolt)
                        if (est) EnergyNote(stringResource(R.string.est_from_battery))
                    }
                }
            }
            val known = g.startSoc != null && g.endSoc != null
            val editable = electric && g.kwhOpen
            if (g.kwh == null && g.fuelL == null && (known || editable)) row {
                Column {
                    SheetLine(stringResource(R.string.energy), "–", valueColor = p.dim, icon = Ic.bolt)
                    // Battery levels known but the drop too small to calculate the energy.
                    if (known && !g.socManual) EnergyNote(stringResource(R.string.est_unknown))
                }
            }
            g.fuelL?.let { v -> row { SheetLine(stringResource(R.string.fuel_used), Fmt.litres(v), icon = Ic.fuel) } }
            val level = if (known) "${Fmt.n(g.startSoc)} → ${Fmt.n(g.endSoc)} %" else null
            // With a measured consumption the levels can be corrected too, but no longer change the energy.
            if (electric) row {
                Column { Row(Modifier.fillMaxWidth().clickable { levels = true }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SheetLine(stringResource(R.string.soc_title), level ?: stringResource(R.string.soc_enter), valueColor = if (known) p.text else p.muted, icon = Ic.battery)
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(Ic.pen, stringResource(R.string.edit), tint = p.muted, modifier = Modifier.size(18.dp))
                }
                    if (g.socManual && !editable) EnergyNote(stringResource(R.string.soc_replaced))
                }
            } else if (level != null) row { SheetLine(stringResource(R.string.soc_title), level, icon = Ic.battery) }
            g.altDiff?.let { v -> row { SheetLine(stringResource(R.string.elevation), (if (v >= 0) "+" else "") + Fmt.n(v) + " m", icon = Ic.mountain) } }
            g.temp?.let { v -> row { SheetLine(stringResource(R.string.row_outside), Fmt.n(v) + " °C", icon = Ic.thermo) } }
            eco?.let { e -> row { SheetLine(stringResource(R.string.efficiency), Fmt.signedPct(e), valueColor = if (e >= 0) p.green else p.red, icon = Ic.leaf) } }
            // Where the values come from: the stored answers for this trip.
            row {
                val old = g.endTs < System.currentTimeMillis() / 1000 - app.plumen.domain.TripRawLog.KEEP_SEC
                val saved by vm.rawTrips.collectAsStateWithLifecycle()
                val span = rawSpan(g)
                val n = remember(saved, span) { app.plumen.domain.TripRawLog.trips(saved, 1.0).filter { it.start != null && it.start in span }.sumOf { it.answers.size } }
                Row(Modifier.fillMaxWidth().then(if (n > 0) Modifier.clickable { vm.openTripRaw(span); openRaw() } else Modifier), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SheetLine(
                            stringResource(R.string.origin), valueColor = if (n > 0) p.text else p.dim, icon = Ic.cloud,
                            value = when {
                                n == 1 -> stringResource(R.string.raw_answer_one)
                                n > 1 -> stringResource(R.string.raw_answers_n, n)
                                old -> stringResource(R.string.origin_old)
                                else -> stringResource(R.string.origin_none)
                            },
                        )
                    }
                    if (n > 0) { Spacer(Modifier.width(6.dp)); Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp)) }
                }
            }
        }
        if (levels) SocSheet(g, vm) { levels = false }
        if (g.count > 1) {
            Spacer(Modifier.height(14.dp))
            Txt(stringResource(R.string.merged_hint, g.count), size = 12, color = p.dim)
            Spacer(Modifier.height(8.dp))
            SheetCard { g.trips.forEach { t -> row { SheetLine(Fmt.time(t.startTs) + " – " + Fmt.time(t.endTs), Fmt.km(t.distanceKm, 1), valueColor = p.muted, icon = Ic.trips) } } }
        }
        Spacer(Modifier.height(16.dp))
        Txt(stringResource(R.string.category), size = 13, color = p.muted)
        Spacer(Modifier.height(8.dp))
        Segmented(TripCategory.entries.map { it to categoryLabel(it) }, cat) { c ->
            cat = c; vm.setCategory(g.ids, c)
        }
        val first = g.first
        if (first.startLat != null && first.endLat != null) {
            Spacer(Modifier.height(12.dp))
            PButton(stringResource(R.string.open_route), Modifier.fillMaxWidth(), icon = Ic.pin) {
                val uri = android.net.Uri.parse(routeUrl(g))
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
            }
        }
    }
}

/**
 * Google Maps route for a trip. Merged trips pass the end of every part but the last as a stop,
 * so a round trip shows the whole way and not only the short line from start to finish.
 */
internal fun routeUrl(g: TripGroup): String {
    val first = g.trips.first()
    val last = g.trips.lastOrNull { it.endLat != null } ?: first
    val stops = g.trips.dropLast(1).mapNotNull { t -> if (t.endLat != null && t.endLon != null) "${t.endLat},${t.endLon}" else null }.take(9)
    val sb = StringBuilder("https://www.google.com/maps/dir/?api=1&travelmode=driving")
    sb.append("&origin=${first.startLat},${first.startLon}")
    sb.append("&destination=${last.endLat},${last.endLon}")
    if (stops.isNotEmpty()) sb.append("&waypoints=").append(android.net.Uri.encode(stops.joinToString("|")))
    return sb.toString()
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

/** Small dim note under the energy line, indented to the line's text. */
@Composable
private fun EnergyNote(text: String) {
    Txt(text, size = 12, color = P.c.dim, modifier = Modifier.padding(start = 32.dp, bottom = 8.dp, end = 4.dp))
}
