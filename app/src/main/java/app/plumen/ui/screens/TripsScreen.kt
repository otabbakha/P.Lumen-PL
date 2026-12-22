package app.plumen.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.graphics.drawscope.clipRect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.db.TripCategory
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.domain.TripMonths
import app.plumen.export.Exporter
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.rememberPlace
import androidx.compose.foundation.border
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.plumenBorder
import app.plumen.ui.Segmented
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.ChipFlow
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

/** What the weeks need besides their trips. */
private class TripsContext(val charges: List<app.plumen.db.Charge>, val settings: app.plumen.data.AppSettings, val history: List<app.plumen.db.Trip>, val today: LocalDate) {
    fun stats(groups: List<TripGroup>) =
        Stats.summary(groups.flatMap { it.trips }, groups.size, charges, app.plumen.domain.Pricing.typical(settings), settings.fuelPrice)
}

@Composable
fun TripsScreen(vm: MainViewModel, again: kotlinx.coroutines.flow.Flow<*>, openSettings: (SettingsPage) -> Unit) {
    val p = P.c
    val trips by vm.trips.collectAsStateWithLifecycle()
    val comparable by vm.comparableTrips.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val charges by vm.charges.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<TripCategory?>(null) }
    val openMonths = remember { mutableStateMapOf<YearMonth, Boolean>() }
    /** The Monday of the week picked in a month; none = its newest week. */
    val pickedWeeks = remember { mutableStateMapOf<YearMonth, LocalDate>() }
    var open by remember { mutableStateOf<TripGroup?>(null) }
    var menu by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    var sheetMonth by remember { mutableStateOf<YearMonth?>(null) }
    // The day a bar was tapped for: its month and week open and the list goes there.
    var jump by remember { mutableStateOf<LocalDate?>(null) }

    val today = LocalDate.now(Stats.zone)
    val groups = remember(trips, filter, settings.mergePauseMinutes) { Stats.merge(trips.filter { filter == null || it.category == filter }, settings.mergePauseMinutes) }
    val months = remember(groups) { TripMonths.byMonth(groups) }
    val context = remember(charges, settings, comparable, today) { TripsContext(charges, settings, comparable, today) }
    val cards = listOf(YearMonth.from(today), YearMonth.from(today).minusMonths(1)).filter { it in months }
    val suffix = filter?.let { " · " + categoryLabel(it) }.orEmpty()

    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    app.plumen.ui.ScrollUpOn(again, list)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.tab_trips), size = 26, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                FilterButton(filter != null) { menu = true }
            }
            val day = groups.firstOrNull()?.let { TripMonths.day(it) }
            if (day == null) {
                Txt(stringResource(if (trips.isEmpty()) R.string.no_trips else R.string.no_trips_filter), color = p.muted, modifier = Modifier.padding(vertical = 24.dp))
                if (trips.isEmpty()) PButton(stringResource(R.string.import_history), Modifier.fillMaxWidth(), icon = Ic.cloud) { vm.importTrips() }
            } else {
                val ofDay = groups.takeWhile { TripMonths.day(it) == day }
                val title = if (day == today) stringResource(R.string.log_today) else stringResource(R.string.last_driving_day) + " · " + Fmt.weekday(day) + ", " + Fmt.shortDate(day)
                SectionLabel(title + " · " + tripsText(ofDay.size) + suffix)
                DayCard(context.stats(ofDay))
                Spacer(Modifier.height(14.dp))
                SectionLabel(stringResource(R.string.last_7_days) + suffix)
                Card(padding = 14.dp) {
                    DayBars(groups, today) { d ->
                        val month = YearMonth.from(d)
                        openMonths[month] = true
                        pickedWeeks[month] = TripMonths.monday(d)
                        jump = d
                        scope.launch { list.animateScrollToItem(1 + cards.indexOf(month).coerceAtLeast(0)) }
                    }
                }
                Spacer(Modifier.height(14.dp))
                SectionLabel(stringResource(R.string.tab_trips) + suffix)
            }
        }
        cards.forEach { m ->
            item(key = m.toString()) {
                val of = months.getValue(m)
                val isOpen = openMonths[m] == true
                val st = remember(of, context) { context.stats(of) }
                MonthCard(m, of, st, today, isOpen, onToggle = { openMonths[m] = !isOpen }) {
                    MonthWeeks(m, of, context, pickedWeeks, jump = jump, onJumped = { jump = null }) { open = it }
                }
            }
        }
        if (groups.isNotEmpty()) item { AllTripsRow(months.keys) { all = true } }
        item { BottomBarSpace() }
    }

    if (menu) FilterSheet(filter, groups, today, onFilter = { filter = it }) { menu = false }
    if (all && months.isNotEmpty()) AllTripsSheet(months, context, onMonth = { sheetMonth = it }) { all = false }
    sheetMonth?.let { m ->
        val of = months[m]
        if (of != null) MonthSheet(m, of, context, onTrip = { open = it }) { sheetMonth = null }
    }
    open?.let { g -> TripSheet(g, trips, comparable, vm, openRaw = { open = null; sheetMonth = null; all = false; openSettings(SettingsPage.RAW) }) { open = null } }
}

/** Opens "Filter and export"; a dot shows that a filter is on. */
@Composable
private fun FilterButton(active: Boolean, onClick: () -> Unit) {
    val p = P.c
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box {
        Box(
            Modifier.size(40.dp).plumenBorder(interaction, false, CircleShape).clip(CircleShape).background(p.surface)
                .clickable(interaction, null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.sliders, stringResource(R.string.filter_export), tint = p.text, modifier = Modifier.size(20.dp)) }
        if (active) Box(Modifier.align(Alignment.TopEnd).size(9.dp).clip(CircleShape).background(p.active))
    }
}

/** Three large numbers for one day. */
@Composable
private fun DayCard(st: app.plumen.domain.PeriodStats) {
    Card(padding = 16.dp) {
        Row {
            val (use, unit) = consumption(st)
            SinceFigure(Ic.route, stringResource(R.string.driven), Fmt.n(st.distanceKm), "km", Modifier.weight(1f))
            SinceFigure(Ic.gauge, stringResource(R.string.consumption), use, unit, Modifier.weight(1.45f))
            SinceFigure(Ic.euro, stringResource(R.string.cost), if (st.hasCost) Fmt.n(st.cost, 2) else "–", "€", Modifier.weight(1f))
        }
    }
}

@Composable
private fun AllTripsRow(months: Set<YearMonth>, onClick: () -> Unit) {
    val p = P.c
    val years = months.map { it.year }
    val range = if (years.min() == years.max()) years.max().toString() else years.min().toString() + " – " + years.max()
    Card(padding = 0.dp) {
        Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val shape = RoundedCornerShape(16.dp)
            Box(Modifier.size(58.dp).border(1.5.dp, p.border, shape), contentAlignment = Alignment.Center) { Icon(Ic.calendar, null, tint = p.muted, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(stringResource(R.string.all_trips), size = 18, weight = FontWeight.SemiBold, maxLines = 1)
                Txt(stringResource(R.string.by_year_month, range), size = 13, color = p.muted, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
            Icon(Ic.chevron, null, tint = p.muted, modifier = Modifier.size(20.dp))
        }
    }
}

/** Every month with trips, by year; months without any are only named. */
@Composable
private fun AllTripsSheet(months: Map<YearMonth, List<TripGroup>>, context: TripsContext, onMonth: (YearMonth) -> Unit, onDismiss: () -> Unit) {
    val p = P.c
    val years = remember(months) { months.keys.map { it.year }.distinct().sortedDescending() }
    var picked by rememberSaveable { mutableStateOf(years.first()) }
    val year = picked.takeIf { it in years } ?: years.first()
    Sheet(stringResource(R.string.all_trips), onDismiss) {
        if (years.size <= 4) ChipFlow { years.forEach { y -> Chip(y.toString(), y == year) { picked = y } } }
        else app.plumen.ui.Picker(year, years.map { it to it.toString() }, Modifier.fillMaxWidth()) { picked = it }
        Spacer(Modifier.height(10.dp))
        TripMonths.lines(year, months.keys, context.today).forEach { line ->
            val shape = RoundedCornerShape(16.dp)
            val row = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).border(1.dp, p.border.copy(alpha = 0.6f), shape)
            when (line) {
                is TripMonths.Line.Empty -> Row(row.padding(horizontal = 14.dp, vertical = 13.dp)) {
                    val name = if (line.from == line.to) Fmt.monthName(line.from.monthValue) else Fmt.monthName(line.from.monthValue) + " – " + Fmt.monthName(line.to.monthValue)
                    Txt(name, size = 15, color = p.dim, modifier = Modifier.weight(1f))
                    Txt(stringResource(R.string.no_trips_month), size = 13, color = p.dim)
                }
                is TripMonths.Line.Trips -> {
                    val of = months.getValue(line.month)
                    val st = remember(of, context) { context.stats(of) }
                    Row(row.clickable(role = androidx.compose.ui.semantics.Role.Button) { onMonth(line.month) }.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(Fmt.monthName(line.month.monthValue), size = 15, weight = FontWeight.SemiBold, maxLines = 1)
                            Txt(facts(of, st), size = 12, color = p.muted, modifier = Modifier.padding(top = 3.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Txt(Fmt.km(st.distanceKm), size = 17, weight = FontWeight.SemiBold, maxLines = 1)
                        Spacer(Modifier.width(10.dp))
                        Icon(Ic.chevron, null, tint = p.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** "31 trips · ≈ 17.4 kWh/100 · 23.90 €"; what is not known is left out. */
@Composable
private fun facts(groups: List<TripGroup>, st: app.plumen.domain.PeriodStats): String = listOfNotNull(
    tripsText(groups.size),
    consumption(st).takeIf { it.first != "–" }?.let { it.first + " " + it.second },
    Fmt.euro(st.cost).takeIf { st.hasCost },
).joinToString(" · ")

/** The weeks of one month. */
@Composable
private fun MonthSheet(month: YearMonth, groups: List<TripGroup>, context: TripsContext, onTrip: (TripGroup) -> Unit, onDismiss: () -> Unit) {
    val picked = remember(month) { mutableStateMapOf<YearMonth, LocalDate>() }
    val st = remember(groups, context) { context.stats(groups) }
    Sheet(Fmt.month(month.year, month.monthValue), onDismiss) {
        Txt(Fmt.km(st.distanceKm) + " · " + facts(groups, st), size = 13, color = P.c.muted, modifier = Modifier.padding(start = 2.dp, bottom = 12.dp))
        MonthWeeks(month, groups, context, picked, jump = null, onJumped = {}, onTrip = onTrip)
    }
}

/** A button for each week of the month, newest first, and below them only the picked one. */
@Composable
private fun MonthWeeks(
    month: YearMonth, groups: List<TripGroup>, context: TripsContext, picked: MutableMap<YearMonth, LocalDate>,
    jump: LocalDate?, onJumped: () -> Unit, onTrip: (TripGroup) -> Unit,
) {
    val weeks = remember(groups) { TripMonths.weeks(groups) }
    val week = TripMonths.shown(weeks, picked[month]) ?: return
    WeekStrip(weeks, week) { picked[month] = it.from }
    // The other week comes in from its side of the row.
    AnimatedContent(
        week, contentKey = { it.from }, label = "week",
        transitionSpec = {
            val side = if (targetState.from < initialState.from) 1 else -1
            val glide = tween<androidx.compose.ui.unit.IntOffset>(250, easing = FastOutSlowInEasing)
            (fadeIn(tween(250)) + slideInHorizontally(glide) { side * it / 24 }) togetherWith
                (fadeOut(tween(250)) + slideOutHorizontally(glide) { -side * it / 24 }) using SizeTransform(clip = false) { _, _ -> tween(250, easing = FastOutSlowInEasing) }
        },
    ) { w -> WeekBody(w, month, context, jump, onJumped, onTrip) }
}

/** Which trips are shown, and an export of exactly these. */
@Composable
private fun FilterSheet(filter: TripCategory?, groups: List<TripGroup>, today: LocalDate, onFilter: (TripCategory?) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var span by rememberSaveable { mutableStateOf(0) }
    val out = when (span) {
        0 -> groups.filter { YearMonth.from(TripMonths.day(it)) == YearMonth.from(today) }
        1 -> groups.filter { TripMonths.day(it).year == today.year }
        else -> groups
    }
    Sheet(stringResource(R.string.filter_export), onDismiss) {
        SectionLabel(stringResource(R.string.show))
        ChipFlow {
            Chip(stringResource(R.string.all), filter == null) { onFilter(null) }
            TripCategory.entries.forEach { c -> Chip(categoryLabel(c), filter == c, dot = categoryColor(c)) { onFilter(c) } }
        }
        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.export_shown))
        ChipFlow { listOf(R.string.this_month, R.string.this_year, R.string.all).forEachIndexed { i, t -> Chip(stringResource(t), span == i) { span = i } } }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton("PDF", Modifier.weight(1f), icon = Ic.download, enabled = out.isNotEmpty()) { Exporter.pdf(ctx, out) }
            PButton("CSV", Modifier.weight(1f), icon = Ic.download, enabled = out.isNotEmpty()) { Exporter.csv(ctx, out) }
        }
        Txt(tripsText(out.size), size = 12, color = P.c.dim, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
    }
}

/** Kilometres of the last 7 days. The chosen day (at first today) is filled and has an end point; [onDay] for a day with trips. */
@Composable
private fun DayBars(groups: List<TripGroup>, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val p = P.c
    // By the day a shown trip started, as everywhere on this page.
    val bars = remember(groups, today) {
        val km = groups.takeWhile { TripMonths.day(it) > today.minusDays(7) }.groupBy { TripMonths.day(it) }.mapValues { (_, g) -> g.sumOf { it.distanceKm } }
        (6L downTo 0L).map { today.minusDays(it) }.map { app.plumen.domain.DayBar(it, km[it] ?: 0.0) }
    }
    val max = bars.maxOf { it.km }.takeIf { it > 0 } ?: 1.0
    var sel by remember(today) { mutableStateOf(today) }
    // Bars grow once from the base line (no spring, so nothing bounces).
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEachIndexed { i, b ->
            val h by animateFloatAsState(
                if (shown) (b.km / max).toFloat().coerceIn(0.03f, 1f) else 0.03f,
                tween(durationMillis = 520, delayMillis = 30 * i, easing = FastOutSlowInEasing), label = "bar",
            )
            val on = b.date == sel
            val fill by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 450 else 200, easing = FastOutSlowInEasing), label = "fill")
            Column(
                Modifier.weight(1f).clickable(interactionSource = none, indication = null) { sel = b.date; if (b.km > 0) onDay(b.date) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.height(88.dp), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (b.km > 0) Txt(Fmt.n(b.km), size = 11, color = if (on) p.text else p.muted, maxLines = 1, modifier = Modifier.padding(bottom = 5.dp))
                    Box(
                        Modifier.fillMaxWidth().height(62.dp * h).drawWithContent {
                            val r = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
                            // Rounded at the top only: the lower corners are drawn below the base line.
                            clipRect(top = -4.dp.toPx()) {
                                val tall = androidx.compose.ui.geometry.Size(size.width, size.height + 4.dp.toPx())
                                drawRoundRect(p.muted.copy(alpha = 0.32f), size = tall, cornerRadius = r)
                                if (fill > 0f) clipRect(top = size.height * (1 - fill)) { drawRoundRect(p.active, size = tall, cornerRadius = r) }
                            }
                            if (fill > 0f && b.km > 0) drawCircle(p.text.copy(alpha = fill), 3.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, 0f))
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
                Txt(Fmt.weekday(b.date), size = 11, color = if (on) p.text else p.muted, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth()) {
        Txt(stringResource(R.string.avg_per_day, Fmt.km(bars.map { it.km }.average())), size = 12, color = p.muted, modifier = Modifier.weight(1f))
        Txt(stringResource(R.string.total_7_days, Fmt.km(bars.sumOf { it.km })), size = 12, color = p.muted)
    }
}

/** One week of a month: its numbers, the categories when there are several, and the trips by day. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun WeekBody(
    w: app.plumen.domain.WeekGroup<TripGroup>, month: YearMonth, context: TripsContext,
    jump: LocalDate?, onJumped: () -> Unit, onTrip: (TripGroup) -> Unit,
) {
    val p = P.c
    val st = remember(w, context) { context.stats(w.items) }
    val (from, to) = TripMonths.shownDays(w, month, context.today)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 14.dp, bottom = 8.dp)) {
            Txt(stringResource(R.string.week_short, w.week) + " · " + Fmt.days(from, to), size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f).alignByBaseline())
            Spacer(Modifier.width(10.dp))
            Txt(Fmt.km(st.distanceKm), size = 15, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val (use, unit) = consumption(st)
            WeekFigure(w.items.size.toString(), stringResource(R.string.tab_trips), Modifier.weight(0.7f))
            WeekFigure(use, unit, Modifier.weight(1.1f))
            WeekFigure(if (st.hasCost) Fmt.euro(st.cost) else "–", stringResource(R.string.cost), Modifier.weight(1.5f))
        }
        if (st.byCategory.values.count { it > 0 } > 1) {
            Spacer(Modifier.height(6.dp))
            CategoryBar(st.byCategory)
        }
        w.items.groupBy { TripMonths.day(it) }.forEach { (day, list) ->
            val here = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            val density = androidx.compose.ui.platform.LocalDensity.current
            if (day == jump) LaunchedEffect(day) {
                // Only once month and week have opened, and with room for the trips below the day.
                kotlinx.coroutines.delay(420)
                here.bringIntoView(with(density) { androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 260.dp.toPx()) })
                onJumped()
            }
            Row(Modifier.fillMaxWidth().bringIntoViewRequester(here).padding(bottom = 3.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f)) { DayLabel(day) }
                Spacer(Modifier.width(8.dp))
                Txt(tripsText(list.size) + " · " + Fmt.km(list.sumOf { it.distanceKm }), size = 12, color = p.muted, maxLines = 1)
            }
            list.forEach { g -> TripRow(g, context.history) { onTrip(g) } }
        }
    }
}

/** A trip in two lines: time, places and distance; below them consumption against the usual, and the category unless private. */
@Composable
private fun TripRow(g: TripGroup, history: List<app.plumen.db.Trip>, onClick: () -> Unit) {
    val p = P.c
    val last = g.trips.last()
    val from by rememberPlace(g.first.startLat, g.first.startLon)
    val to by rememberPlace(last.endLat, last.endLon)
    val eco = remember(g, history) { Stats.ecoPct(g, history) }
    val cons = g.kwhPer100?.let { Fmt.approx(g.kwhEstimated, Fmt.n(it, 1) + " kWh/100") } ?: g.lPer100?.let { Fmt.n(it, 1) + " L/100" }
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val time = Fmt.time(g.startTs)
    // The same for every trip, so the places line up; a 12-hour clock needs more.
    val timeWidth = with(androidx.compose.ui.platform.LocalDensity.current) { (if (time.length > 5) 60 else 38).sp.toDp() }
    Divider()
    Column(
        Modifier.fillMaxWidth().clickable(interactionSource = none, indication = null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 9.dp, horizontal = 2.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Txt(time, size = 13, color = p.muted, maxLines = 1, modifier = Modifier.width(timeWidth).alignByBaseline())
            Spacer(Modifier.width(10.dp))
            Txt((from ?: stringResource(R.string.start)) + " → " + (to ?: stringResource(R.string.destination)), size = 15, maxLines = 1, modifier = Modifier.weight(1f).alignByBaseline())
            Spacer(Modifier.width(10.dp))
            Txt(Fmt.n(g.distanceKm, 1), size = 15, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
            Txt(" km", size = 12, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        val category = if (g.category != TripCategory.PRIVATE) categoryLabel(g.category) else null
        if (cons != null || category != null) Row(Modifier.fillMaxWidth().padding(start = timeWidth + 10.dp, top = 3.dp)) {
            if (cons != null) {
                Txt(cons, size = 12, color = p.muted, maxLines = 1)
                Spacer(Modifier.width(10.dp))
            }
            // [eco] counts savings as plus; here plus is what was used on top.
            if (cons != null && eco != null) {
                val usual = kotlin.math.abs(eco) < 5
                Txt(
                    if (usual) stringResource(R.string.as_usual) else stringResource(R.string.vs_usual, Fmt.signedPct(-eco)), size = 12,
                    color = if (usual) p.muted else if (eco > 0) p.green else p.red, maxLines = 1, modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (category != null) Txt((if (cons != null && eco != null) " · " else "") + category, size = 12, color = p.muted, maxLines = 1)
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
