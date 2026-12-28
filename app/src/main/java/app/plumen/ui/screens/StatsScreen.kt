package app.plumen.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.db.TripCategory
import app.plumen.domain.Cycle
import app.plumen.domain.Powertrain
import app.plumen.data.Units
import app.plumen.domain.Stats
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.FoldButton
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import androidx.compose.runtime.mutableStateMapOf
import app.plumen.ui.Chip
import app.plumen.ui.ChipFlow
import androidx.compose.ui.draw.alpha
import app.plumen.domain.Pricing
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.Segmented
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.StatTile
import app.plumen.ui.TileGrid
import app.plumen.ui.Picker
import app.plumen.ui.Txt
import app.plumen.ui.Unfold
import app.plumen.ui.BottomBarSpace
import java.time.LocalDate

private enum class CycleSpan { WEEKS, MONTHS, YEAR }

@Composable
fun StatsScreen(vm: MainViewModel, again: kotlinx.coroutines.flow.Flow<*>) {
    val p = P.c
    val trips by vm.trips.collectAsStateWithLifecycle()
    val energy by vm.tripEnergy.collectAsStateWithLifecycle()
    val charges by vm.charges.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    /** Trips as the Trips tab counts them. */
    val groups = remember(trips, charges, settings.mergePauseMinutes) { Stats.merge(trips, settings.mergePauseMinutes, charges) }
    var year by rememberSaveable { mutableIntStateOf(LocalDate.now(Stats.zone).year) }
    /** 1..12, or 0 = the whole year. */
    var month by rememberSaveable { mutableIntStateOf(LocalDate.now(Stats.zone).monthValue) }
    var cyclesOpen by remember { mutableStateOf(false) }
    var estimateOpen by remember { mutableStateOf(false) }
    var chargesOpen by remember { mutableStateOf(false) }
    var moreSince by rememberSaveable { mutableStateOf(false) }
    /** The rest of the statistics card is unfolded. */
    var more by rememberSaveable { mutableStateOf(false) }

    val combustion = status?.powertrain == Powertrain.COMBUSTION
    val today = LocalDate.now(Stats.zone)
    val now = System.currentTimeMillis() / 1000
    val cap = vm.repo.capacityKwh
    // 100 % of the battery in kWh, on the scale of the measured trips.
    val full = remember(trips, cap, settings.batteryKwh, vm.repo.fixedSize) { Stats.fullKwh(trips, now, cap, vm.repo.fixedSize) }

    val scroll = rememberScrollState(100000)
    app.plumen.ui.ScrollUpOn(again, scroll)
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 8.dp)) {
        Txt(stringResource(R.string.tab_stats), size = 26, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 22.dp, bottom = 14.dp))

        // ---- since last charge / refuel
        SectionLabel(stringResource(if (combustion) R.string.since_refuel else R.string.since_charge))
        Card {
            if (status?.charging == true) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(p.green))
                Spacer(Modifier.width(6.dp))
                Txt(stringResource(R.string.state_charging), size = 12, color = p.green, weight = FontWeight.SemiBold)
            }
            if (combustion) {
                val last = charges.filter { it.kind == "refuel" }.maxByOrNull { it.startTs }
                val from = last?.startTs ?: 0
                // Without a refuel there is no beginning: nothing is counted.
                val seg = if (last == null) emptyList() else trips.filter { it.startTs >= from }
                val l = seg.mapNotNull { it.fuelL }.takeIf { it.isNotEmpty() }?.sum()
                val km = Stats.kmBetween(last?.odometerKm, status?.odometerKm) { seg }
                val usedPct = last?.socEnd?.let { e -> status?.fuelLevel?.let { (e - it).coerceAtLeast(0.0) } }
                val per100 = l?.takeIf { km >= Stats.JUDGE_KM }?.let { it / km * 100 }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SinceFigure(Ic.route, stringResource(R.string.driven), if (last == null) "–" else distance(km), Units.distance.short, Modifier.weight(1f))
                    SinceFigure(Ic.fuel, stringResource(R.string.fuel_used_short), Fmt.n(usedPct), "%", Modifier.weight(1f), sub = l?.let { Fmt.litres(it) })
                    SinceFigure(Ic.gauge, stringResource(R.string.consumption), Fmt.n(per100, 1), Fmt.fuelUse, Modifier.weight(1.25f))
                }
                if (last == null) NoteLine(stringResource(R.string.since_first_refuel))
                else VersusLine(km, null, per100, remember(trips, from, per100) { per100?.let { Stats.versusOwn(trips, from, it, status?.outsideTemp, fuel = true) } }, fuel = true)
                Spacer(Modifier.height(12.dp))
                FoldButton(stringResource(if (moreSince) R.string.less else R.string.more), moreSince) { moreSince = !moreSince }
                Unfold(moreSince) {
                    Spacer(Modifier.height(4.dp))
                    StatLine(Ic.calendar, stringResource(R.string.refuelled_at), last?.let { Fmt.dateTime(it.startTs) } ?: stringResource(R.string.no_refuel_yet))
                    Divider()
                    StatLine(Ic.fuel, stringResource(R.string.refuelled_to), Fmt.pct(last?.socEnd))
                    Divider()
                    StatLine(Ic.fuel, stringResource(R.string.used_litres), Fmt.litres(l))
                    Divider()
                    StatLine(Ic.money, stringResource(R.string.fuel_price_short), Fmt.price(last?.pricePerKwh ?: settings.fuelPrice, "L"))
                }
            } else {
                val since = remember(trips, charges, status?.soc, full, status?.odometerKm) { Stats.sinceLastCharge(trips, charges, status?.soc, full, status?.odometerKm) }
                val from = since.from
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SinceFigure(Ic.route, stringResource(R.string.driven), if (since.charge == null) "–" else distance(since.drivenKm), Units.distance.short, Modifier.weight(1f))
                    SinceFigure(Ic.battery, stringResource(R.string.battery_used), Fmt.n(since.socUsed), "%", Modifier.weight(1f), sub = since.kwhUsed?.let { Fmt.approx(since.rough, Fmt.kwh(it)) })
                    SinceFigure(Ic.gauge, stringResource(useName()), since.kwhPer100?.let { Fmt.approx(since.rough, Fmt.use(it)) } ?: "–", Units.distance.use, Modifier.weight(1.25f))
                }
                // Compared only when both sides are measured, otherwise there is no line.
                val versus = remember(trips, from, since) { since.kwhPer100?.takeIf { !since.rough }?.let { Stats.versusOwn(trips, from, it, status?.outsideTemp, fuel = false) } }
                if (since.charge == null) NoteLine(stringResource(R.string.since_first_charge))
                else if (versus != null || since.kwhPer100 == null) VersusLine(since.drivenKm, since.socUsed, since.kwhPer100, versus)
                Spacer(Modifier.height(12.dp))
                FoldButton(stringResource(if (moreSince) R.string.less else R.string.more), moreSince) { moreSince = !moreSince }
                Unfold(moreSince) {
                    Spacer(Modifier.height(4.dp))
                    StatLine(Ic.calendar, stringResource(R.string.charged_at), since.charge?.let { Fmt.dateTime(it.endTs ?: it.startTs) } ?: stringResource(R.string.no_charge_yet))
                    Divider()
                    StatLine(Ic.battery, stringResource(R.string.charged_to), Fmt.pct(since.charge?.socEnd))
                    Divider()
                    StatLine(Ic.bolt, stringResource(R.string.used_kwh), since.kwhUsed?.let { Fmt.approx(since.rough, Fmt.kwh(it)) } ?: "–")
                    Divider()
                    StatLine(Ic.money, stringResource(R.string.battery_price), Fmt.cents(since.charge?.pricePerKwh ?: Pricing.typical(settings)))
                    // Which battery size the kWh are worked out with.
                    val measured by vm.repo.usable.collectAsStateWithLifecycle()
                    val capacity by vm.repo.capacity.collectAsStateWithLifecycle()
                    if (since.kwhUsed != null && !since.rough) Txt(stringResource(R.string.versus_note), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
                    else if (since.charge != null) full?.let {
                        val note = if (settings.batteryKwh > 0) R.string.size_note_own else if (it != cap) R.string.size_note_trips else if ((capacity ?: measured) != null && !settings.demo) R.string.size_note_measured else R.string.size_note_nominal
                        Txt(stringResource(note, if (note == R.string.size_note_trips || note == R.string.size_note_measured && capacity != null) Fmt.aboutKwh(it) else Fmt.kwh(it)), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Divider()
            ListRow(Ic.bolt, stringResource(R.string.all_charges)) { chargesOpen = true }
        }

        // ---- statistics by year / month (like the dashboard)
        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.statistics))
        val years = remember(trips) { (trips.map { Stats.date(it.startTs).year } + today.year).distinct().sortedDescending() }
        Card {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val allYears = stringResource(R.string.all_years)
                Picker(year, listOf(0 to allYears) + years.map { it to it.toString() }, Modifier.weight(1f)) { y ->
                    year = y
                    if (y == 0) month = 0
                    if (y == today.year && month > today.monthValue) month = today.monthValue
                }
                if (year != 0) {
                    val months = (1..(if (year == today.year) today.monthValue else 12)).reversed().map { it to Fmt.monthName(it) }
                    Picker(month, listOf(0 to stringResource(R.string.whole_year)) + months, Modifier.weight(1f)) { month = it }
                }
            }
            val (from, toDate) = when {
                year == 0 -> LocalDate.of(1970, 1, 1) to today.plusDays(1)
                month == 0 -> LocalDate.of(year, 1, 1) to LocalDate.of(year + 1, 1, 1)
                else -> Stats.monthRange(year, month)
            }
            val typical = Pricing.typical(settings)
            val st = remember(groups, charges, from, toDate, typical, settings.fuelPrice) { Stats.period(groups, charges, from, toDate, typical, settings.fuelPrice) }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth()) {
                BigFigure(Ic.route, stringResource(distanceName()), Fmt.dist(st.distanceKm), Modifier.weight(1f), unit = Units.distance.short)
                val use = if (combustion) st.lPer100?.let { Fmt.n(it, 1) } else st.kwhPer100?.let { Fmt.approx(st.kwhEstimated, Fmt.use(it)) }
                BigFigure(Ic.gauge, stringResource(if (combustion) R.string.avg_consumption else avgUseName()), use ?: "–", Modifier.weight(1f), unit = (if (combustion) Fmt.fuelUse else Units.distance.use).takeIf { use != null })
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                val (cost, costUnit) = Fmt.moneyParts(st.cost.takeIf { st.hasCost })
                BigFigure(Ic.money, stringResource(R.string.trip_costs), Fmt.approx(st.kwhEstimated && st.hasCost, cost), Modifier.weight(1f), unit = costUnit)
                BigFigure(Ic.flag, stringResource(R.string.trips_count), st.trips.toString(), Modifier.weight(1f))
            }
            if (st.byCategory.values.any { it > 0 }) {
                Spacer(Modifier.height(14.dp))
                CategoryBar(st.byCategory)
            }
            WithoutUse(st.withoutUse)
            Spacer(Modifier.height(14.dp))
            FoldButton(stringResource(if (more) R.string.less else R.string.more), more) { more = !more }
            Unfold(more) {
                Spacer(Modifier.height(4.dp))
                if (combustion) StatLine(Ic.fuel, stringResource(R.string.fuel_used), Fmt.litres(st.fuelL))
                else StatLine(Ic.bolt, stringResource(R.string.kwh_used), Fmt.approx(st.kwhEstimated, Fmt.kwh(st.kwh, 0)))
                Divider()
                StatLine(Ic.coins, stringResource(R.string.avg_cost_100, Units.distance.short), Fmt.approx(st.kwhEstimated && st.costPer100 != null, Fmt.money(st.costPer100?.let { it / Units.distance.per })))
                Divider()
                StatLine(Ic.ruler, stringResource(R.string.avg_km_trip, Units.distance.short), Fmt.km(st.kmPerTrip, 1))
                Divider()
                StatLine(Ic.mountain, stringResource(R.string.elevation_gain), Fmt.n(st.elevationGain) + " m")
                if (!combustion) {
                    Divider()
                    ListRow(Ic.stats, stringResource(R.string.charging_cycles)) { cyclesOpen = true }
                    Divider()
                    ListRow(Ic.gauge, stringResource(R.string.actual_vs_estimate)) { estimateOpen = true }
                }
            }
        }

        // ---- consumption by outside temperature
        Spacer(Modifier.height(14.dp))
        val miles = Units.miles && !combustion
        val better = stringResource(if (miles) R.string.higher_better else R.string.lower_better)
        val large = app.plumen.ui.largeFont
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(stringResource(if (miles) R.string.by_temperature_eff else R.string.by_temperature), Modifier.weight(1f))
            if (!large) Txt(better, size = 12, color = p.muted, maxLines = 1, modifier = Modifier.padding(start = 8.dp, end = 4.dp))
        }
        if (large) Txt(better, size = 12, color = p.muted, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        // Old and new trips only side by side when their energy was worked out the same way.
        val alike = remember(trips, groups, energy, settings.mergePauseMinutes) { if (energy.byLevel) Stats.merge(energy.comparable(trips), settings.mergePauseMinutes, charges) else groups }
        Card { TemperatureChart(alike, combustion, today) }
        remember(alike, status?.powertrain, full, today) { app.plumen.domain.RangeTips.of(alike, status?.powertrain, full, now) }?.let { RangeTipsCard(it) }
        BottomBarSpace()
    }

    if (chargesOpen) ChargesSheet(charges, vm) { chargesOpen = false }
    // The time only counts for the cycle that is still running: by the minute is enough.
    val cycles = if (cyclesOpen || estimateOpen) remember(trips, charges, status?.soc, full, status?.odometerKm, now / 60) {
        Stats.cycles(trips, charges, status?.soc, full, now, status?.odometerKm)
    } else emptyList()
    if (cyclesOpen) CyclesSheet(cycles, trips, groups, today, energy, vm) { cyclesOpen = false }
    if (estimateOpen) EstimateSheet(cycles, trips, groups, today, energy) { estimateOpen = false }
}

/** What was really driven against the estimate: the months, or one year against another. */
@Composable
private fun EstimateSheet(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, groups: List<app.plumen.domain.TripGroup>, today: LocalDate, energy: app.plumen.domain.TripEnergy, onDismiss: () -> Unit) {
    var span by remember { mutableStateOf(CycleSpan.MONTHS) }
    Sheet(stringResource(R.string.actual_vs_estimate), onDismiss) {
        Segmented(listOf(CycleSpan.MONTHS to stringResource(R.string.months), CycleSpan.YEAR to stringResource(R.string.year)), span) { span = it }
        Spacer(Modifier.height(12.dp))
        if (span == CycleSpan.YEAR) CyclesYear(cycles, trips, groups, today, energy) else CyclesMonths(cycles, trips, groups, today, energy)
    }
}

@Composable
private fun CyclesSheet(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, groups: List<app.plumen.domain.TripGroup>, today: LocalDate, energy: app.plumen.domain.TripEnergy, vm: MainViewModel, onDismiss: () -> Unit) {
    var span by remember { mutableStateOf(CycleSpan.WEEKS) }
    var open by remember { mutableStateOf<app.plumen.db.Charge?>(null) }
    Sheet(stringResource(R.string.cycles_title), onDismiss) {
        Segmented(
            listOf(CycleSpan.WEEKS to stringResource(R.string.weeks), CycleSpan.MONTHS to stringResource(R.string.months), CycleSpan.YEAR to stringResource(R.string.year)),
            span,
        ) { span = it }
        Spacer(Modifier.height(12.dp))
        when (span) {
            CycleSpan.WEEKS -> CyclesWeeks(cycles) { open = it }
            CycleSpan.MONTHS -> CyclesMonths(cycles, trips, groups, today, energy)
            CycleSpan.YEAR -> CyclesYear(cycles, trips, groups, today, energy)
        }
    }
    // Tapping a cycle opens its charge with the charge curve, like in All charges.
    open?.let { c -> ChargeSheet(c, vm) { open = null } }
}

/** Average over cycles, by kilometres. */
private fun cyclesPer100(cycles: List<Cycle>): Double? =
    cycles.sumOf { it.drivenKm }.takeIf { it > 0 }?.let { km -> cycles.sumOf { it.kwhPer100!! * it.drivenKm } / km }

private fun kwh100(v: Double?) = Fmt.use(v)

/** With miles the number is the way per kWh, so it is called efficiency. */
private fun useName() = if (Units.miles) R.string.efficiency else R.string.consumption
/** In the narrow month lists: "kWh" there stands for per 100 km. */
private fun useShort() = if (Units.miles) " " + Units.distance.use else " kWh"
private fun avgUseName() = if (Units.miles) R.string.avg_efficiency else R.string.avg_consumption

/** Weeks: every charge until the next one, grouped by calendar week. */
@Composable
private fun CyclesWeeks(cycles: List<Cycle>, onOpen: (app.plumen.db.Charge) -> Unit) {
    val p = P.c
    val years = remember(cycles) { cycles.map { Stats.date(it.charge.startTs).year }.distinct().sortedDescending() }
    var yearSel by remember { mutableStateOf<Int?>(null) }
    val sel = cycles.filter { yearSel == null || Stats.date(it.charge.startTs).year == yearSel }
    ChipFlow {
        Chip(stringResource(R.string.all), yearSel == null) { yearSel = null }
        years.forEach { y -> Chip(y.toString(), yearSel == y) { yearSel = y } }
    }
    Spacer(Modifier.height(12.dp))
    val withCons = Stats.counted(sel)
    val cons = cyclesPer100(withCons)
    val (real, _) = Stats.rangeAt100(sel)
    TileGrid(
        { m -> StatTile(stringResource(avgUseName()), Fmt.approx(withCons.any { it.rough }, kwh100(cons)), sub = Units.distance.useLong, modifier = m) },
        { m -> StatTile(stringResource(R.string.avg_km_charge, Units.distance.short), Fmt.dist(Stats.kmPerCharge(sel)), sub = Units.distance.short, modifier = m) },
        { m -> StatTile(stringResource(R.string.range_at_100), Fmt.dist(real), sub = Units.distance.short, modifier = m) },
        { m -> StatTile(stringResource(R.string.charges_count), sel.size.toString(), sub = yearSel?.toString() ?: stringResource(R.string.all), modifier = m) },
    )
    Spacer(Modifier.height(12.dp))
    if (sel.isEmpty()) Txt(stringResource(R.string.no_cycles), color = p.muted)
    val expanded = remember { mutableStateMapOf<Int, Boolean>() }
    Stats.byWeek(sel.sortedByDescending { it.charge.startTs }) { it.charge.startTs }.forEachIndexed { index, w ->
        val key = w.year * 100 + w.week
        val isOpen = expanded[key] ?: (index == 0)
        val wc = Stats.counted(w.items)
        val wCons = cyclesPer100(wc)
        val perDay = remember(w) { (0L..6L).map { d -> val day = w.from.plusDays(d); w.items.filter { Stats.date(it.charge.startTs) == day }.sumOf { it.drivenKm } } }
        WeekCardShell(
            w.week, w.from, w.to, isOpen, { expanded[key] = !isOpen },
            total = Fmt.km(w.items.sumOf { it.drivenKm }), perDay = perDay,
            chips = {
                WeekChip(chargesText(w.items.size))
                if (wCons != null) WeekChip(Fmt.approx(wc.any { it.rough }, Fmt.useUnit(wCons)))
            },
        ) {
            w.items.groupBy { Stats.date(it.charge.startTs) }.forEach { (day, list) ->
                DayLabel(day)
                list.forEach { c -> CycleEntry(c) { onOpen(c.charge) } }
            }
        }
    }
}

/** Estimate colour: green = got further than estimated, gold = up to 10 % short, red = more. The same for cycles, months and the year. */
@Composable
private fun scoreColor(score: Double?): androidx.compose.ui.graphics.Color = when {
    score == null -> P.c.muted
    score >= 0 -> P.c.green
    score > -10.5 -> P.c.gold
    else -> P.c.red
}

/**
 * One cycle (a charge until the next one) in the week card: round icon (gold ring while running),
 * the days with a "running" pill, a battery bar (green = still there, light = used since), the
 * levels and the charge, consumption with ±% against the estimate, and km with the estimate.
 */
@Composable
private fun CycleEntry(c: Cycle, onClick: () -> Unit) {
    val p = P.c
    val score = c.scorePct
    val col = scoreColor(score)
    val running = c.next == null
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val top = c.charge.socEnd
    val now = top?.let { t -> c.socUsed?.let { (t - it).coerceAtLeast(0.0) } }
    Divider()
    Row(
        Modifier.fillMaxWidth().clickable(interactionSource = none, indication = null, onClick = onClick).padding(vertical = 10.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .border(1.5.dp, if (running) p.gold else p.border, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.bolt, null, tint = if (running) p.gold else p.muted, modifier = Modifier.size(17.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val long = if (c.days < 1) Fmt.duration((c.days * 86400).toLong().coerceAtLeast(0)) else stringResource(R.string.days_value, Fmt.n(c.days, 1))
                // The pill keeps its width; this goes on in a second line.
                androidx.compose.material3.Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(stringResource(if (running) R.string.since_charge else R.string.cycle))
                        pushStyle(androidx.compose.ui.text.SpanStyle(p.dim, fontWeight = FontWeight.Normal)); append(" ·\u00a0" + long.replace(' ', '\u00a0'))
                    },
                    color = p.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 3, modifier = Modifier.weight(1f, fill = false),
                )
                if (running) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(p.gold.copy(alpha = 0.16f))
                            .border(1.5.dp, p.gold, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp),
                    ) { Txt(stringResource(R.string.running), size = 11, color = p.gold, weight = FontWeight.SemiBold, maxLines = 1) }
                }
            }
            Spacer(Modifier.height(6.dp))
            UsedBar(top, now)
            Spacer(Modifier.height(3.dp))
            if (top != null && now != null) Txt(
                "${Fmt.n(top)} → ${Fmt.n(now)} %" + (c.kwhUsed?.let { " · " + stringResource(R.string.cycle_used, Fmt.approx(c.rough, Fmt.kwh(it))) } ?: ""),
                size = 11, color = p.muted, maxLines = 1,
            )
            c.charge.socStart?.let { a ->
                Txt(
                    stringResource(R.string.charged_range, Fmt.n(a), Fmt.n(top)) + (c.charge.kwh?.let { " · " + Fmt.kwh(it) } ?: ""),
                    size = 11, color = p.dim, maxLines = 1,
                )
            }
            c.kwhPer100?.let { k ->
                Spacer(Modifier.height(4.dp))
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (score == null) p.surface else col.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                    Txt(Fmt.approx(c.rough, Fmt.useUnit(k)) + (score?.let { " · " + Fmt.signedPct(it) } ?: ""), size = 11, color = if (score == null) p.muted else col, weight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Txt(Fmt.km(c.drivenKm, 1), size = 15, weight = FontWeight.SemiBold, maxLines = 1)
            c.estimateKm?.let { e -> Txt(stringResource(R.string.estimate_n, Fmt.km(e)), size = 11, color = col, maxLines = 1) }
        }
    }
}

/** Battery bar of a cycle: green up to the level now, light from there up to the level after the charge, end dot. */
@Composable
private fun UsedBar(top: Double?, now: Double?) {
    val p = P.c
    val empty = if (p.dark) p.surface else androidx.compose.ui.graphics.Color(0xFFD5D9DF)
    val t = ((top ?: 0.0) / 100).toFloat().coerceIn(0f, 1f)
    val n = ((now ?: top ?: 0.0) / 100).toFloat().coerceIn(0f, t)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val h = size.height; val r = androidx.compose.ui.geometry.CornerRadius(h / 2f)
        drawRoundRect(empty, cornerRadius = r)
        if (t > 0f) drawRoundRect(p.green.copy(alpha = 0.3f), size = androidx.compose.ui.geometry.Size(size.width * t, h), cornerRadius = r)
        if (n > 0f) drawRoundRect(p.green, size = androidx.compose.ui.geometry.Size(size.width * n, h), cornerRadius = r)
        if (t < 0.97f) drawCircle(p.gold, 2.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width - h / 2f, h / 2f))
    }
}

/** [Stats.period] without costs, each span worked out once. */
private class Periods(private val groups: List<app.plumen.domain.TripGroup>) {
    private val known = HashMap<Pair<LocalDate, LocalDate>, app.plumen.domain.PeriodStats>()
    fun of(from: LocalDate, to: LocalDate) = known.getOrPut(from to to) { Stats.period(groups, emptyList(), from, to, 0.0, 0.0) }
    fun month(first: LocalDate) = of(first, first.plusMonths(1))
}

/** Months: average consumption, speed, estimated and real range at 100 %, change to the previous month. */
@Composable
private fun CyclesMonths(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, groups: List<app.plumen.domain.TripGroup>, today: LocalDate, energy: app.plumen.domain.TripEnergy) {
    val p = P.c
    val periods = remember(groups) { Periods(groups) }
    val yFrom = LocalDate.of(today.year, 1, 1)
    val yTo = yFrom.plusYears(1)
    val yTrips = Stats.tripsIn(trips, yFrom, yTo)
    val yStats = periods.of(yFrom, yTo)
    val (yReal, yEst) = Stats.rangeAt100(Stats.cyclesIn(cycles, yFrom, yTo))
    TileGrid(
        { m -> StatTile(stringResource(avgUseName()) + " " + today.year, Fmt.approx(yStats.kwhEstimated, kwh100(yStats.kwhPer100)), sub = Units.distance.useLong, modifier = m) },
        { m -> StatTile(stringResource(R.string.avg_speed_short, Units.distance.speed), Fmt.dist(Stats.avgSpeed(yTrips)), sub = Units.distance.speed, modifier = m) },
        { m -> StatTile(stringResource(R.string.range_at_100), Fmt.dist(yReal), sub = stringResource(R.string.real_vs_estimate, Fmt.dist(yEst), Units.distance.short), modifier = m, valueColor = rangeColor(yReal, yEst)) },
        { m -> StatTile(stringResource(R.string.driven), Fmt.dist(yStats.distanceKm), sub = Units.distance.short + " · " + tripsText(yStats.trips), modifier = m) },
    )
    Spacer(Modifier.height(12.dp))
    val months = remember(trips) { trips.map { val d = Stats.date(it.startTs); d.year * 100 + d.monthValue }.distinct().sortedDescending() }
    fun change(k: Int): String {
        val from = LocalDate.of(k / 100, k % 100, 1)
        val now = periods.month(from).kwhPer100; val prev = periods.month(from.minusMonths(1)).kwhPer100
        return if (now == null || prev == null || prev <= 0) "–"
            else Fmt.approx(energy.mixed(Stats.tripsIn(trips, from.minusMonths(1), from.plusMonths(1))), Fmt.signedPct(Units.usePct((now - prev) / prev * 100)))
    }
    fun use(k: Int) = periods.month(LocalDate.of(k / 100, k % 100, 1)).let { Fmt.approx(it.kwhEstimated, kwh100(it.kwhPer100)) } + useShort()
    // The same width in every row, so that the bars all begin at the same place.
    val useWidth = widest(months.map(::use), 14, FontWeight.Normal)
    val changeWidth = widest(months.map(::change), 13, FontWeight.SemiBold)
    val maxCons = months.mapNotNull { k -> periods.month(LocalDate.of(k / 100, k % 100, 1)).kwhPer100?.let { Units.use(it) } }.maxOrNull() ?: 1.0
    months.forEach { k ->
        val from = LocalDate.of(k / 100, k % 100, 1)
        val to = from.plusMonths(1)
        val st = periods.month(from)
        val prev = periods.month(from.minusMonths(1))
        val rough = energy.mixed(Stats.tripsIn(trips, from.minusMonths(1), to))
        val ch = if (st.kwhPer100 != null && prev.kwhPer100 != null && prev.kwhPer100 > 0) (st.kwhPer100 - prev.kwhPer100) / prev.kwhPer100 * 100 else null
        val (real, est) = Stats.rangeAt100(Stats.cyclesIn(cycles, from, to))
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(if (from.year == today.year) Fmt.monthName(from.monthValue) else Fmt.month(from.year, from.monthValue), size = 15, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Box(Modifier.width(56.dp)) { MiniBar(((st.kwhPer100?.let { Units.use(it) } ?: 0.0) / maxCons).toFloat(), p.blue) }
                Spacer(Modifier.width(8.dp))
                Txt(use(k), size = 14, maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(useWidth))
                Spacer(Modifier.width(10.dp))
                Txt(change(k), size = 13, weight = FontWeight.SemiBold, maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(changeWidth),
                    color = when { ch == null -> p.dim; rough -> p.muted; ch > 5 -> p.red; ch < -5 -> p.green; else -> p.muted })
            }
            Txt(
                "Ø " + Fmt.speed(Stats.avgSpeed(Stats.tripsIn(trips, from, to))) + " · " +
                    stringResource(R.string.estimate_n, Fmt.km(est)) + " · " +
                    stringResource(R.string.real_n, Fmt.km(real)),
                size = 12, color = if (real != null && est != null) rangeColor(real, est) else p.dim,
            )
        }
        Divider()
    }
    Txt(stringResource(R.string.cycles_months_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp))
}

/** The width the longest of [texts] needs in this size, also with a large system font. */
@Composable
private fun widest(texts: List<String>, size: Int, weight: FontWeight): androidx.compose.ui.unit.Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = androidx.compose.material3.LocalTextStyle.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val px = remember(texts, size, weight, style, density) {
        texts.distinct().maxOfOrNull { measurer.measure(it, style.copy(fontSize = size.sp, fontWeight = weight, letterSpacing = 0.sp), softWrap = false, maxLines = 1).size.width } ?: 0
    }
    return with(density) { (px + 1).toDp() }
}

@Composable
private fun rangeColor(real: Double?, est: Double?): androidx.compose.ui.graphics.Color =
    if (real == null || est == null || est <= 0) P.c.text else scoreColor((real - est) / est * 100)

/** Year: one year against another, month by month. */
@Composable
private fun CyclesYear(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, groups: List<app.plumen.domain.TripGroup>, today: LocalDate, energy: app.plumen.domain.TripEnergy) {
    val p = P.c
    val years = remember(trips) { (trips.map { Stats.date(it.startTs).year } + today.year).distinct().sortedDescending() }
    var a by remember { mutableIntStateOf(years.first()) }
    var b by remember { mutableStateOf<Int?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Picker(a, years.map { it to it.toString() }, Modifier.weight(1f)) { a = it; if (b == it) b = null }
        Txt(stringResource(R.string.versus), size = 13, color = p.muted)
        val others = years.filter { it != a }
        Picker(b, listOf<Pair<Int?, String>>(null to stringResource(R.string.no_second_year)) + others.map { it to it.toString() }, Modifier.weight(1f)) { b = it }
    }
    Spacer(Modifier.height(12.dp))
    val periods = remember(groups) { Periods(groups) }
    fun yr(y: Int) = LocalDate.of(y, 1, 1) to LocalDate.of(y + 1, 1, 1)
    val (af, at) = yr(a)
    val sa = periods.of(af, at)
    val sb = b?.let { val (f, t) = yr(it); periods.of(f, t) }
    val ra = Stats.rangeAt100(Stats.cyclesIn(cycles, af, at))
    val rb = b?.let { val (f, t) = yr(it); Stats.rangeAt100(Stats.cyclesIn(cycles, f, t)) }
    val va = Stats.avgSpeed(Stats.tripsIn(trips, af, at))
    val vb = b?.let { val (f, t) = yr(it); Stats.avgSpeed(Stats.tripsIn(trips, f, t)) }
    fun pair(x: String, y: String?) = if (y == null) x else "$x / $y"
    TileGrid(
        { m -> StatTile(stringResource(avgUseName()), pair(Fmt.approx(sa.kwhEstimated, kwh100(sa.kwhPer100)), sb?.let { Fmt.approx(it.kwhEstimated, kwh100(it.kwhPer100)) }), sub = Units.distance.useLong, modifier = m) },
        { m -> StatTile(stringResource(R.string.avg_speed_short, Units.distance.speed), pair(Fmt.dist(va), b?.let { Fmt.dist(vb) }), sub = Units.distance.speed, modifier = m) },
        { m -> StatTile(stringResource(R.string.range_real), pair(Fmt.dist(ra.first), rb?.let { Fmt.dist(it.first) }), sub = stringResource(R.string.real_vs_estimate, Fmt.dist(ra.second), Units.distance.short), modifier = m) },
        { m -> StatTile(stringResource(R.string.driven), pair(Fmt.dist(sa.distanceKm), sb?.let { Fmt.dist(it.distanceKm) }), sub = Units.distance.short, modifier = m) },
    )
    Spacer(Modifier.height(12.dp))
    (1..12).forEach { mo ->
        val fa = LocalDate.of(a, mo, 1)
        val ma = periods.month(fa)
        val mb = b?.let { periods.month(LocalDate.of(it, mo, 1)) }
        if (ma.distanceKm <= 0 && (mb?.distanceKm ?: 0.0) <= 0) return@forEach
        val rma = Stats.rangeAt100(Stats.cyclesIn(cycles, fa, fa.plusMonths(1))).first
        val rough = energy.mixed(Stats.tripsIn(trips, fa, fa.plusMonths(1)) + (b?.let { val f = LocalDate.of(it, mo, 1); Stats.tripsIn(trips, f, f.plusMonths(1)) }).orEmpty())
        val ch = if (ma.kwhPer100 != null && mb?.kwhPer100 != null && mb.kwhPer100 > 0) (ma.kwhPer100 - mb.kwhPer100) / mb.kwhPer100 * 100 else null
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(Fmt.monthName(mo), size = 15, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Txt(pair(Fmt.approx(ma.kwhEstimated, kwh100(ma.kwhPer100)), mb?.let { Fmt.approx(it.kwhEstimated, kwh100(it.kwhPer100)) }) + useShort(), size = 14)
                if (ch != null) Txt("  " + Fmt.approx(rough, Fmt.signedPct(Units.usePct(ch))), size = 13, weight = FontWeight.SemiBold, color = if (rough) p.muted else if (ch > 0) p.red else p.green)
            }
            Txt(
                "Ø " + Fmt.speed(Stats.avgSpeed(Stats.tripsIn(trips, fa, fa.plusMonths(1)))) + " · " +
                    stringResource(R.string.range_short) + " " + Fmt.dist(rma) + " · " +
                    pair(Fmt.dist(ma.distanceKm), mb?.let { Fmt.dist(it.distanceKm) }) + " " + Units.distance.short,
                size = 12, color = p.dim,
            )
        }
        Divider()
    }
    Txt(stringResource(R.string.cycles_year_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun MiniBar(fraction: Float, color: androidx.compose.ui.graphics.Color, height: androidx.compose.ui.unit.Dp = 6.dp) {
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(3.dp)).background(P.c.border)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(color))
    }
}

/** Big number with an icon and a label above (statistics header). */
@Composable
private fun BigFigure(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, modifier: Modifier = Modifier, unit: String? = null) {
    val p = P.c
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = p.muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Txt(label, size = 12, color = p.muted)
        }
        Row {
            Txt(value, size = 32, weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.alignByBaseline())
            if (unit != null) Txt(" $unit", size = 14, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
    }
}

/** One of the three numbers since the last charge; [sub] stands small below it. */
@Composable
internal fun SinceFigure(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, unit: String, modifier: Modifier, sub: String? = null) {
    val p = P.c
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = p.muted, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            app.plumen.ui.FitTxt(label, 12, p.muted, at = Alignment.CenterStart, modifier = Modifier.weight(1f).padding(end = 6.dp))
        }
        Row {
            Txt(value, size = 26, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
            if (value != "–") Txt(" $unit", size = 12, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        if (sub != null) Txt(sub, size = 12, color = p.dim, maxLines = 1)
    }
}

private fun distance(km: Double) = Fmt.dist(km, if (Units.dist(km) < 100) 1 else 0)

/** How the consumption since the last charge or refuel compares with the own average; [socUsed] is null for fuel. */
@Composable
private fun VersusLine(km: Double, socUsed: Double?, per100: Double?, v: app.plumen.domain.Versus?, fuel: Boolean = false) {
    val p = P.c
    val short = km < Stats.JUDGE_KM || socUsed != null && socUsed < Stats.JUDGE_SOC
    if (!short && per100 == null) return
    val (icon, color, text) = when {
        short -> Triple(Ic.info, p.muted, stringResource(R.string.versus_too_short))
        v == null -> Triple(Ic.info, p.muted, stringResource(R.string.versus_no_data))
        else -> {
            val miles = Units.miles && !fuel
            val avg = if (fuel) Fmt.n(v.average, 1) else Fmt.use(v.average)
            val pct = Fmt.pct(kotlin.math.abs(if (miles) Units.usePct(v.pct) else v.pct))
            val line = when (v.verdict) {
                -1 -> stringResource(if (v.sameTemperature) R.string.versus_temp_below else R.string.versus_month_below, pct, avg)
                1 -> stringResource(
                    // "Higher" would sound good with mi/kWh.
                    if (miles) { if (v.sameTemperature) R.string.versus_temp_less else R.string.versus_month_less }
                    else if (v.sameTemperature) R.string.versus_temp_above else R.string.versus_month_above,
                    pct, avg,
                )
                else -> stringResource(if (v.sameTemperature) R.string.versus_temp_like else R.string.versus_month_like, avg)
            }
            Triple(
                when (v.verdict) { -1 -> Ic.arrowDown; 1 -> Ic.arrowUp; else -> Ic.equal },
                when (v.verdict) { -1 -> p.green; 1 -> p.red; else -> p.muted },
                Fmt.approx(km < Stats.ROUGH_KM, line),
            )
        }
    }
    NoteLine(text, icon, color)
}

@Composable
private fun NoteLine(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector = Ic.info, color: androidx.compose.ui.graphics.Color = P.c.muted) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Txt(text, size = 13, color = color, modifier = Modifier.weight(1f))
    }
}

/** One statistics line: icon, label, value. */
@Composable
private fun StatLine(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String) =
    ListRow(icon, label, value = value, valueColor = P.c.text, chevron = false)

/** Category colours, the same everywhere: private grey, tax blue, business green. */
@Composable
fun categoryColor(c: TripCategory): androidx.compose.ui.graphics.Color = when (c) {
    TripCategory.PRIVATE -> P.c.muted
    TripCategory.TAX -> P.c.blue
    TripCategory.BUSINESS -> P.c.green
}

@Composable
fun categoryLabel(c: TripCategory): String = stringResource(
    when (c) {
        TripCategory.PRIVATE -> R.string.cat_private
        TripCategory.TAX -> R.string.cat_tax
        TripCategory.BUSINESS -> R.string.cat_business
    },
)



/** Split of the distance by category; tap a segment for its numbers. */
@Composable
internal fun CategoryBar(byCategory: Map<TripCategory, Double>) {
    val p = P.c
    val total = byCategory.values.sum().takeIf { it > 0 } ?: return
    var picked by remember { mutableStateOf<TripCategory?>(null) }
    val parts = TripCategory.entries.mapNotNull { c -> byCategory[c]?.takeIf { it > 0 }?.let { c to it } }
    Row(Modifier.fillMaxWidth().height(22.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        parts.forEach { (c, km) ->
            val on = picked == c
            val h by animateDpAsState(if (on) 20.dp else 10.dp, label = "seg")
            val shape = RoundedCornerShape(6.dp)
            Box(
                Modifier.weight(km.toFloat()).height(h)
                    .then(if (on) Modifier.border(1.5.dp, p.text.copy(alpha = 0.8f), shape) else Modifier)
                    .clip(shape).background(categoryColor(c))
                    .clickable { picked = if (on) null else c },
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    // Long words or large letters: the next entry goes below instead of breaking inside a word.
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parts.forEach { (c, km) ->
            Row(Modifier.clickable { picked = if (picked == c) null else c }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(categoryColor(c)))
                Spacer(Modifier.width(6.dp))
                val on = picked == c
                Txt(categoryLabel(c) + " " + Fmt.km(km) + (if (on) " · " + Fmt.pct(km / total * 100) else ""), size = 12,
                    color = if (on) p.text else p.muted, weight = if (on) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
}

private enum class TempSpan { MONTH, YEAR, ALL }

/** Average consumption per outside-temperature band (trips of 5 km and more). */
@Composable
private fun TemperatureChart(groups: List<app.plumen.domain.TripGroup>, fuel: Boolean, today: LocalDate) {
    val p = P.c
    var span by rememberSaveable { mutableStateOf(TempSpan.MONTH) }
    Segmented(
        listOf(TempSpan.MONTH to stringResource(R.string.month), TempSpan.YEAR to stringResource(R.string.year), TempSpan.ALL to stringResource(R.string.all_time)),
        span,
    ) { span = it }
    Spacer(Modifier.height(14.dp))
    val from = when (span) {
        TempSpan.MONTH -> today.withDayOfMonth(1)
        TempSpan.YEAR -> today.withDayOfYear(1)
        TempSpan.ALL -> null
    }?.atStartOfDay(Stats.zone)?.toEpochSecond()
    val values = remember(span) {
        val f = when (app.plumen.tmpPage.removeSuffix("mi")) {
            "sommer" -> listOf(listOf(0.0, 0.0, 16.1, 15.2, 0.0), listOf(21.8, 18.3, 16.4, 15.2, 17.1), listOf(21.8, 18.3, 16.4, 15.2, 17.1))
            "mitte" -> listOf(listOf(0.0, 18.2, 0.0, 15.4, 16.6), listOf(0.0, 18.2, 16.0, 15.4, 16.6), listOf(21.3, 18.2, 16.0, 15.4, 16.6))
            "duenn" -> listOf(listOf(22.0, 18.2, -1.0, 0.0, 0.0), listOf(20.6, 18.4, 16.3, 0.0, 0.0), listOf(20.6, 18.4, 16.3, 0.0, 0.0))
            "leer" -> listOf(listOf(0.0, 0.0, 0.0, 0.0, 0.0), listOf(0.0, 0.0, 0.0, 0.0, 0.0), listOf(20.6, 18.4, 16.3, 0.0, 0.0))
            else -> listOf(listOf(22.0, 18.2, 0.0, 0.0, 0.0), listOf(20.6, 18.4, 16.3, 15.4, 0.0), listOf(20.6, 18.4, 16.3, 15.4, 17.0))
        }[span.ordinal]
        f.map { if (it == 0.0) null else if (it < 0) Stats.TempUse(17.0, 1, 6.0) else Stats.TempUse(it, 14, 420.0) }
    }
    val shown: (Double) -> Double = { v -> if (fuel) v else Units.use(v) ?: 0.0 }
    val max = Stats.fullBar(values, shown)
    val best = remember(values) { Stats.bestBand(values) }
    // At most one band is open; another period closes it.
    var open by remember(span) { mutableStateOf<Int?>(null) }
    val gaps = remember(values) { Stats.tempGaps(values) }
    // Bands without a trip step aside; neighbouring ones share one quiet line. The card grows and shrinks with them.
    Stats.tempBands.forEachIndexed { i, (label, _) ->
        Leaving(values[i]) { use ->
            TemperatureRow("$label °C", use, use.takeIf { !it.thin }?.let { shown(it.per100) }, max, best == i, open == i) { open = if (open == i) null else i }
        }
        Leaving(gaps[i]) { gap ->
            TemperatureGap("$gap °C")
        }
    }
    val none = when (span) {
        TempSpan.MONTH -> R.string.by_temperature_none_month
        TempSpan.YEAR -> R.string.by_temperature_none_year
        TempSpan.ALL -> R.string.by_temperature_none
    }
    Leaving(none.takeIf { values.all { it == null } }) { Txt(stringResource(it), size = 13, color = p.muted, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)) }
    Spacer(Modifier.height(8.dp))
    if (Stats.noAverageYet(values)) Txt(
        stringResource(R.string.by_temperature_few, Stats.ENOUGH_TRIPS, Fmt.km(Stats.ENOUGH_KM)),
        size = 12, color = p.muted, modifier = Modifier.padding(bottom = 6.dp),
    )
    Txt(stringResource(R.string.by_temperature_hint, if (fuel) "L/100 km" else Units.distance.useLong, Fmt.km(5.0)), size = 11, color = p.dim)
}

/** Unfolds [content] while there is a [value]; once it is gone, the last one stays in sight until it has folded up. */
@Composable
private fun <T : Any> Leaving(value: T?, content: @Composable (T) -> Unit) {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    Unfold(value != null) { (value ?: last[0] as T?)?.let { content(it) } }
}

/** Bands without a trip: a grey track as long as the longest bar, with no end mark and no number, so that it does not look like a value. */
@Composable
private fun TemperatureGap(label: String) {
    val p = P.c
    val fonts = maxOf(androidx.compose.ui.platform.LocalDensity.current.fontScale, 1f)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Txt(label, size = 13, color = p.muted, maxLines = 1, modifier = Modifier.width(72.dp * fonts))
        Box(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth(BAR_ROOM).heightIn(min = 20.dp * fonts).clip(RoundedCornerShape(50)).background(p.surface).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                Txt(stringResource(R.string.by_temperature_gap), size = 11, color = p.muted, maxLines = 1)
            }
        }
        Spacer(Modifier.width(54.dp * fonts))
    }
}

/** One temperature band; [value] is the average as shown, null with too few trips for one; the [best] band is green. The bar glides to a new value; opened, it grows, calibrates once and tells which trips it rests on. */
@Composable
private fun TemperatureRow(label: String, use: Stats.TempUse?, value: Double?, max: Double, best: Boolean, open: Boolean, onClick: () -> Unit) {
    val p = P.c
    val still = app.plumen.ui.rememberAnimationsOff()
    val target = if (value == null) 0f else ((value / max).toFloat().coerceIn(0.04f, 1f) * BAR_ROOM)
    val length = remember { Animatable(target) }
    var calibrated by remember(open) { mutableStateOf(false) }
    LaunchedEffect(target, open, still) {
        if (still) length.snapTo(target)
        else if (open && !calibrated) {
            calibrated = true
            length.snapTo(0f)
            length.animateTo(target, keyframes {
                durationMillis = 800
                0f at 0 using FastOutSlowInEasing
                target * 1.12f at 440 using FastOutSlowInEasing
                target * 0.96f at 600 using FastOutSlowInEasing
            })
        } else length.animateTo(target, tween(400, easing = FastOutSlowInEasing))
    }
    val fonts = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val labels = 72.dp * maxOf(fonts, 1f)
    val thick by animateDpAsState(if (open) 12.dp else 6.dp, tween(250), label = "thick")
    val color by animateColorAsState(if (best) p.green else p.active, tween(400), label = "bar")
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = use != null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(label, size = 13, color = p.muted, maxLines = 1, modifier = Modifier.width(labels))
            androidx.compose.foundation.Canvas(Modifier.weight(1f).height(20.dp)) {
                val h = thick.toPx()
                val w = size.width * length.value.coerceIn(0f, 1f - 7.dp.toPx() / size.width)
                if (w > 0f) drawRoundRect(color, Offset(0f, (size.height - h) / 2), Size(w, h), CornerRadius(minOf(h, w) / 2))
                // The end mark; a band without a value has none.
                if (value != null) {
                    val m = h + 8.dp.toPx()
                    drawRoundRect(color, Offset(w + 3.dp.toPx(), (size.height - m) / 2), Size(4.dp.toPx(), m), CornerRadius(2.dp.toPx()))
                }
            }
            Txt(
                Fmt.n(value, 1), size = 13, color = if (value == null) p.dim else p.text,
                weight = FontWeight.SemiBold, maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(54.dp * maxOf(fonts, 1f)),
            )
        }
        Unfold(open && use != null) {
            val u = use ?: return@Unfold
            Txt(
                listOfNotNull(tripsText(u.trips), Fmt.km(u.km), if (u.thin) stringResource(R.string.temp_too_few) else null).joinToString(" · "),
                size = 12, color = p.muted, modifier = Modifier.padding(start = labels, bottom = 6.dp),
            )
        }
    }
}

/** Share of the row that the longest bar takes; the rest is for calibrating past the value and the end mark. */
private const val BAR_ROOM = 0.86f
