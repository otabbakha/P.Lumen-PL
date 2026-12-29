package app.plumen.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.db.TripCategory
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.domain.TripMonths
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import androidx.compose.foundation.border
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.plumenBorder
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.ChipFlow
import app.plumen.ui.BottomBarSpace
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.plumen.ui.SlideOver
import kotlinx.coroutines.flow.filter
import java.time.LocalDate
import java.time.YearMonth

/** A day opened as a page; [trip]: the id of the trip picked for it, null = the whole day. */
internal data class OpenDay(val day: LocalDate, val trip: Long?)

/** What the weeks of a month open, and which of their days are folded out (without an entry only the newest). */
private class DayActions(val places: List<app.plumen.domain.MyPlace>, val folds: MutableMap<LocalDate, Boolean>, val open: (OpenDay) -> Unit)

/** What the weeks need besides their trips. */
internal class TripsContext(val charges: List<app.plumen.db.Charge>, val settings: app.plumen.data.AppSettings, val history: List<app.plumen.db.Trip>, val today: LocalDate, private val unsureEnd: Long? = null) {
    /** The car may have driven on from the destination of [g]. */
    fun unsure(g: TripGroup) = g.trips.last().id == unsureEnd
    fun stats(groups: List<TripGroup>) =
        Stats.summary(groups.flatMap { it.trips }, groups.size, charges, app.plumen.domain.Pricing.typical(settings), settings.fuelPrice)
}

@Composable
fun TripsScreen(vm: MainViewModel, active: Boolean, again: kotlinx.coroutines.flow.Flow<*>, openSettings: (SettingsPage) -> Unit) {
    val p = P.c
    val trips by vm.trips.collectAsStateWithLifecycle()
    val comparable by vm.comparableTrips.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val charges by vm.charges.collectAsStateWithLifecycle()
    val places = listOfNotNull(app.plumen.domain.MyPlace("home", app.plumen.domain.PlaceKind.HOME, address = app.plumen.tmpL("1 Sample Street", "Musterstraße 1"), lat = app.plumen.domain.DemoData.HOME_LAT, lon = app.plumen.domain.DemoData.HOME_LON),
        app.plumen.domain.MyPlace("work", app.plumen.domain.PlaceKind.WORK, address = app.plumen.tmpL("5 Example Way", "Beispielweg 5"), lat = app.plumen.domain.DemoData.WORK_LAT, lon = app.plumen.domain.DemoData.WORK_LON).takeIf { app.plumen.tmpPage != "weg2" })
    var filter by rememberSaveable { mutableStateOf<TripCategory?>(null) }
    val openMonths = remember { mutableStateMapOf<YearMonth, Boolean>() }
    /** The Monday of the week picked in a month; none = its newest week. */
    val pickedWeeks = remember { mutableStateMapOf<YearMonth, LocalDate>() }
    val sheetWeeks = remember { mutableStateMapOf<YearMonth, LocalDate>() }
    val folds = remember { mutableStateMapOf<LocalDate, Boolean>() }
    var open by remember { mutableStateOf<OpenDay?>(null) }
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val car = remember(vehicles, settings.selectedVehicleId, settings.brandId) {
        val brand = app.plumen.api.Brands.all.firstOrNull { it.id == settings.brandId }?.label.orEmpty()
        val model = vehicles.firstOrNull { it.id == settings.selectedVehicleId }?.label.orEmpty()
        if (model.contains(brand, ignoreCase = true)) model else "$brand $model".trim()
    }
    var menu by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    val level by vm.levelUse.collectAsStateWithLifecycle()
    val recalc by vm.recalc.collectAsStateWithLifecycle()
    val recalculated by vm.recalculated.collectAsStateWithLifecycle()
    /** The months as they were before older trips were worked out again: their tiles count up from there. */
    var before by remember { mutableStateOf(emptyMap<YearMonth, app.plumen.domain.PeriodStats>()) }
    var sheetMonth by remember { mutableStateOf<YearMonth?>(null) }

    val today = LocalDate.now(Stats.zone)
    val groups = remember(trips, charges, filter, settings.mergePauseMinutes) { Stats.merge(trips.filter { filter == null || it.category == filter }, settings.mergePauseMinutes, charges) }
    LaunchedEffect(groups.isEmpty()) { if (app.plumen.tmpPage == "weg4") groups.firstOrNull { it.category == TripCategory.TAX && it.distanceKm > 20 }?.let { open = OpenDay(TripMonths.day(it), it.first.id) } }
    val months = remember(groups) { TripMonths.byMonth(groups) }
    val unsureEnd by vm.unsureEnd.collectAsStateWithLifecycle()
    val context = remember(charges, settings, comparable, today, unsureEnd?.id) { TripsContext(charges, settings, comparable, today, unsureEnd?.id) }
    val cards = listOf(YearMonth.from(today), YearMonth.from(today).minusMonths(1)).filter { it in months }
    val actions = DayActions(places, folds) { open = it }
    val suffix = filter?.let { " · " + categoryLabel(it) }.orEmpty()

    LaunchedEffect(recalc?.busy) {
        val r = recalc
        if (r == null) { if (vm.recalculated.value == null) before = emptyMap() }
        else if (r.busy && r.plan.byLevel) before = cards.associateWith { context.stats(months.getValue(it)) }
    }
    LaunchedEffect(recalculated) {
        if (recalculated == null || before.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(4000)
        before = emptyMap(); vm.leaveRecalc()
    }

    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // A tap on the open tab first leaves the day, the next one goes to the top.
    val toTop = remember(again) { again.filter { if (open == null) true else { open = null; false } } }
    app.plumen.ui.ScrollUpOn(toTop, list)
    SlideOver(open, active, onBack = { open = null }, behind = { LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.tab_trips), size = 26, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                FilterButton(filter != null) { menu = true }
            }
            if (groups.isEmpty()) {
                Txt(stringResource(if (trips.isEmpty()) R.string.no_trips else R.string.no_trips_filter), color = p.muted, modifier = Modifier.padding(vertical = 24.dp))
                if (trips.isEmpty()) PButton(stringResource(R.string.import_history), Modifier.fillMaxWidth(), icon = Ic.cloud) { vm.importTrips() }
            } else {
                if (level.on && !level.told) {
                    val example by vm.levelExample.collectAsStateWithLifecycle()
                    val older by vm.olderByLevel.collectAsStateWithLifecycle()
                    LevelNotice(example, active, if (older) ({ vm.startRecalc(byLevel = true) }) else null) { vm.closeLevelNotice() }
                    Spacer(Modifier.height(14.dp))
                } else if (level.learning) { LevelLearning(level.chargesLeft); Spacer(Modifier.height(14.dp)) }
                SectionLabel(stringResource(R.string.last_7_days) + suffix)
                Card(padding = 14.dp) { DayBars(groups, context) }
                Spacer(Modifier.height(14.dp))
                SectionLabel(stringResource(R.string.tab_trips) + suffix)
            }
        }
        cards.forEach { m ->
            item(key = m.toString()) {
                val of = months.getValue(m)
                val isOpen = openMonths[m] == true
                val st = remember(of, context) { context.stats(of) }
                MonthCard(m, of, st, today, isOpen, before[m], onToggle = { openMonths[m] = !isOpen }) {
                    MonthWeeks(m, of, context, pickedWeeks, actions)
                }
            }
        }
        if (groups.isNotEmpty()) item { AllTripsRow(months.keys) { all = true } }
        item { BottomBarSpace() }
    } }) { shown ->
        // Every trip of the day, also when the list shows only one category.
        val ofDay = remember(trips, groups, filter, settings.mergePauseMinutes, shown.day) {
            (if (filter == null) groups else Stats.merge(trips, settings.mergePauseMinutes, charges)).filter { TripMonths.day(it) == shown.day }
        }
        DayPlanPage(vm, shown, ofDay, context, places, openRaw = { open = null; sheetMonth = null; all = false; openSettings(SettingsPage.RAW) }) { open = null }
    }

    recalc?.let { if (it.plan.byLevel) RecalcSheet(it, vm) }
    if (menu) FilterSheet(filter, groups, context, places, car, onFilter = { filter = it }) { menu = false }
    // Out of the way while a day is open, and back with it.
    if (open == null && all && months.isNotEmpty()) AllTripsSheet(months, context, onMonth = { sheetMonth = it }) { all = false }
    sheetMonth?.let { m ->
        val of = months[m]
        if (open == null && of != null) MonthSheet(m, of, context, sheetWeeks, actions) { sheetMonth = null }
    }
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
                Txt(stringResource(R.string.by_year_month, range), size = 13, color = p.muted, maxLines = 2, modifier = Modifier.padding(top = 2.dp))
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
    Fmt.approx(st.kwhEstimated, Fmt.money(st.cost)).takeIf { st.hasCost },
).joinToString(" · ")

/** The weeks of one month. */
@Composable
private fun MonthSheet(month: YearMonth, groups: List<TripGroup>, context: TripsContext, picked: MutableMap<YearMonth, LocalDate>, actions: DayActions, onDismiss: () -> Unit) {
    val st = remember(groups, context) { context.stats(groups) }
    Sheet(Fmt.month(month.year, month.monthValue), onDismiss) {
        Txt(Fmt.km(st.distanceKm) + " · " + facts(groups, st), size = 13, color = P.c.muted, modifier = Modifier.padding(start = 2.dp, bottom = 12.dp))
        MonthWeeks(month, groups, context, picked, actions)
    }
}

/** A button for each week of the month, newest first, and below them only the picked one. */
@Composable
private fun MonthWeeks(
    month: YearMonth, groups: List<TripGroup>, context: TripsContext, picked: MutableMap<YearMonth, LocalDate>, actions: DayActions,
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
    ) { w -> WeekBody(w, month, context, actions) }
}

/**
 * Kilometres of the last 7 days. The chosen day (at first today) fills from the base line and has an
 * end point; a line below says what was driven on it. Its kilometres stand above the bar.
 */
@Composable
private fun DayBars(groups: List<TripGroup>, context: TripsContext) {
    val p = P.c
    val today = context.today
    // By the day a shown trip started, as everywhere on this page.
    val days = remember(groups, today) { groups.takeWhile { TripMonths.day(it) > today.minusDays(7) }.groupBy { TripMonths.day(it) } }
    val bars = remember(days, today) {
        (6L downTo 0L).map { today.minusDays(it) }.map { d -> app.plumen.domain.DayBar(d, days[d].orEmpty().sumOf { it.distanceKm }) }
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
            val fill by animateFloatAsState(if (on && shown) 1f else 0f, tween(if (on) 600 else 200, easing = FastOutSlowInEasing), label = "fill")
            Column(
                Modifier.weight(1f).selectable(on, interactionSource = none, indication = null, role = androidx.compose.ui.semantics.Role.Tab) { sel = b.date },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.height(88.dp), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (b.km > 0) Txt(Fmt.dist(b.km), size = 11, color = if (on) p.text else p.muted, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.padding(bottom = 5.dp))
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
                // Gets smaller where the word for today is a long one.
                app.plumen.ui.FitTxt(if (b.date == today) stringResource(if (app.plumen.ui.largeFont) R.string.today_short else R.string.log_today) else Fmt.weekday(b.date), 11, if (on) p.text else p.muted, if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
    AnimatedContent(sel, Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp), label = "day", transitionSpec = { fadeIn(tween(250, delayMillis = 200)) togetherWith fadeOut(tween(200)) }) { d ->
        val of = days[d].orEmpty()
        DayFacts(of.size, remember(of, context) { context.stats(of) })
    }
    Divider()
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth()) {
        Txt(stringResource(R.string.avg_per_day, Fmt.km(bars.map { it.km }.average())), size = 12, color = p.muted, modifier = Modifier.weight(1f))
        Txt(stringResource(R.string.total_7_days, Fmt.km(bars.sumOf { it.km })), size = 12, color = p.muted)
    }
}

/** The numbers of one day in three equally wide fields; all are always there, so nothing moves when another day is picked. */
@Composable
private fun DayFacts(count: Int, st: app.plumen.domain.PeriodStats) {
    val (use, unit) = consumption(st)
    val known = st.cost.takeIf { count > 0 && st.hasCost }
    val (cost, costUnit) = Fmt.moneyParts(known)
    val trips = if (count == 0) stringResource(R.string.no_trips_month) else tripsText(count)
    val costLabel = stringResource(R.string.cost)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DayFact(Ic.trips, count.toString(), null, tripsLabel(count), trips, Modifier.weight(1f))
        DayFact(Ic.average, use, null, unit, "$use $unit", Modifier.weight(1f))
        DayFact(Ic.money, Fmt.approx(st.kwhEstimated && known != null, cost), costUnit, costLabel, costLabel + " " + Fmt.approx(st.kwhEstimated && known != null, Fmt.money(known)), Modifier.weight(1f))
    }
}

/** A number with its icon to the right and what it is below. A long number gets smaller, the height stays. */
@Composable
private fun DayFact(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, unit: String?, label: String, spoken: String, modifier: Modifier) {
    val p = P.c
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(modifier.clearAndSetSemantics { contentDescription = spoken }, horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(with(density) { 26.sp.toDp() }), contentAlignment = Alignment.Center) {
            val room = (maxWidth - 24.dp).value / density.fontScale - if (unit != null) 12f else 0f
            val size = minOf(18f, room / roughWidth(value)).toInt().coerceAtLeast(8)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row {
                    Txt(value, size = size, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
                    if (unit != null) Txt(" $unit", size = 12, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
                }
                Spacer(Modifier.width(6.dp))
                Icon(icon, null, tint = p.active, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(2.dp))
        app.plumen.ui.FitTxt(label, 12, p.muted)
    }
}

/** One week of a month: its numbers in one frame, the categories when there are several, and a line for each day. */
@Composable
private fun WeekBody(
    w: app.plumen.domain.WeekGroup<TripGroup>, month: YearMonth, context: TripsContext, actions: DayActions,
) {
    val p = P.c
    val st = remember(w, context) { context.stats(w.items) }
    val (from, to) = TripMonths.shownDays(w, month, context.today)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 2.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val shape = RoundedCornerShape(10.dp)
            val week = stringResource(R.string.week_short, w.week)
            Box(
                Modifier.size(34.dp).border(1.5.dp, p.active, shape).clearAndSetSemantics { contentDescription = week },
                contentAlignment = Alignment.Center,
            ) { app.plumen.ui.FitTxt(w.week.toString(), 14, p.active, FontWeight.SemiBold) }
            Spacer(Modifier.width(10.dp))
            Txt(Fmt.days(from, to), size = 15, weight = FontWeight.SemiBold, maxLines = 1)
        }
        WeekNumbers(st, w.items.size)
        if (st.byCategory.values.count { it > 0 } > 1) {
            Spacer(Modifier.height(10.dp))
            CategoryBar(st.byCategory)
        }
        Spacer(Modifier.height(10.dp))
        // The newest day first, but its trips from morning to evening.
        val days = remember(w) { w.items.groupBy { TripMonths.day(it) }.map { (d, of) -> d to of.sortedBy { it.startTs } } }
        days.forEachIndexed { i, (day, list) ->
            // Clearly stronger than the lines between the trips.
            if (i > 0) Box(Modifier.fillMaxWidth().height(2.dp).background(p.muted.copy(alpha = 0.35f)))
            val isOpen = actions.folds[day] ?: (i == 0)
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                DayHead(day, tripsText(list.size) + " · " + Fmt.km(list.sumOf { it.distanceKm }), isOpen) { actions.folds[day] = !isOpen }
                app.plumen.ui.Unfold(isOpen) {
                    FirstTrips(list) { g ->
                        TripLine(
                            g, actions.places, context.history, context.unsure(g),
                            Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { actions.open(OpenDay(day, g.first.id)) },
                        )
                    }
                    PButton(stringResource(R.string.whole_day), Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)) { actions.open(OpenDay(day, null)) }
                }
            }
        }
    }
}

/** The kilometres large, beside them trips, consumption and cost, all in one frame. */
@Composable
private fun WeekNumbers(st: app.plumen.domain.PeriodStats, trips: Int) {
    val p = P.c
    val line = p.muted.copy(alpha = 0.3f)
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().border(1.5.dp, line, shape).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(0.85f).padding(horizontal = 6.dp)) {
            // A long number gets smaller, so that it always fits.
            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val km = Fmt.dist(st.distanceKm)
            val size = minOf(40f, (maxWidth.value / scale - 28f) / roughWidth(km)).toInt().coerceAtLeast(12)
            Column {
                Row {
                    Txt(km, size = size, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
                    Txt(" " + app.plumen.data.Units.distance.short, size = 15, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
                }
                Txt(stringResource(R.string.this_week), size = 12, color = p.muted, maxLines = 1)
            }
        }
        Column(Modifier.weight(1.25f).drawBehind { drawLine(line, androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Offset(0f, size.height), 1.dp.toPx()) }.padding(start = 10.dp)) {
            val (use, unit) = consumption(st)
            WeekValue(Ic.trips, trips.toString(), tripsLabel(trips))
            Box(Modifier.fillMaxWidth().padding(start = 26.dp).height(1.dp).background(line))
            WeekValue(Ic.average, use, unit)
            Box(Modifier.fillMaxWidth().padding(start = 26.dp).height(1.dp).background(line))
            WeekValue(Ic.money, if (st.hasCost) Fmt.approx(st.kwhEstimated, Fmt.money(st.cost)) else "–", stringResource(R.string.cost))
        }
    }
}

@Composable
private fun WeekValue(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, unit: String) {
    val p = P.c
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = p.active, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Txt(value, size = 16, weight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        app.plumen.ui.FitTxt(unit, 12, p.muted, at = Alignment.CenterEnd, modifier = Modifier.weight(1f))
    }
}

/** "Thursday 17 Dec" with what was driven; the open day has a frame in the active colour. */
@Composable
private fun DayHead(day: LocalDate, sum: String, isOpen: Boolean, onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(12.dp)
    val frame by androidx.compose.animation.animateColorAsState(p.active.copy(alpha = if (isOpen) 1f else 0f), tween(250), label = "frame")
    val fill by androidx.compose.animation.animateColorAsState(p.active.copy(alpha = if (isOpen) 0.07f else 0f), tween(250), label = "fill")
    val turn by animateFloatAsState(if (isOpen) 180f else 0f, tween(300, easing = FastOutSlowInEasing), label = "chevron")
    Row(
        Modifier.fillMaxWidth().clip(shape).background(fill).border(1.5.dp, frame, shape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(Fmt.dayTitle(day), size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Txt(sum, size = 13, color = p.muted, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        Icon(Ic.down, null, tint = p.muted, modifier = Modifier.size(16.dp).rotate(turn))
    }
}

/** The newest trips of a day up to a fixed height; what goes beyond it fades out softly. */
@Composable
private fun FirstTrips(trips: List<TripGroup>, row: @Composable (TripGroup) -> Unit) {
    val max = 230.dp
    var full by remember { mutableStateOf(0) }
    Box(
        Modifier.fillMaxWidth().heightIn(max = max).clipToBounds()
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (full > size.height + 1) drawRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(androidx.compose.ui.graphics.Color.Black, androidx.compose.ui.graphics.Color.Transparent), startY = size.height - 90.dp.toPx(), endY = size.height,
                    ),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            },
    ) {
        Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { full = it.height }) {
            // More than four never fit.
            trips.take(5).forEachIndexed { i, g -> if (i > 0) Divider(); row(g) }
        }
    }
}
