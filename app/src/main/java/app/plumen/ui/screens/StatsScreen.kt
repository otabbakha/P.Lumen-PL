package app.plumen.ui.screens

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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.db.TripCategory
import app.plumen.domain.Cycle
import app.plumen.domain.Powertrain
import app.plumen.domain.Stats
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.PButton
import androidx.compose.foundation.interaction.collectIsPressedAsState
import app.plumen.ui.glow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.mutableStateMapOf
import app.plumen.ui.Chip
import app.plumen.ui.ChipFlow
import app.plumen.ui.plumenBorder
import app.plumen.ui.DotSpinner
import androidx.compose.ui.draw.alpha
import app.plumen.domain.Pricing
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.Segmented
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.StatTile
import app.plumen.ui.TileGrid
import app.plumen.ui.Txt
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.SheetCard
import java.time.LocalDate
import java.time.temporal.IsoFields

private enum class CycleSpan { WEEKS, MONTHS, YEAR }

@Composable
fun StatsScreen(vm: MainViewModel, again: kotlinx.coroutines.flow.Flow<*>) {
    val p = P.c
    val trips by vm.trips.collectAsStateWithLifecycle()
    val comparable by vm.comparableTrips.collectAsStateWithLifecycle()
    val energy by vm.tripEnergy.collectAsStateWithLifecycle()
    val charges by vm.charges.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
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
    val cap = vm.repo.capacityKwh
    val now = System.currentTimeMillis() / 1000

    val scroll = rememberScrollState()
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
                val seg = trips.filter { it.startTs >= from }
                val l = seg.mapNotNull { it.fuelL }.takeIf { it.isNotEmpty() }?.sum()
                val km = Stats.kmBetween(last?.odometerKm, status?.odometerKm) { seg }
                val usedPct = last?.socEnd?.let { e -> status?.fuelLevel?.let { (e - it).coerceAtLeast(0.0) } }
                val per100 = l?.takeIf { km >= Stats.JUDGE_KM }?.let { it / km * 100 }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SinceFigure(Ic.route, stringResource(R.string.driven), distance(km), "km", Modifier.weight(1f))
                    SinceFigure(Ic.fuel, stringResource(R.string.fuel_used_short), Fmt.n(usedPct), "%", Modifier.weight(1f), sub = l?.let { Fmt.litres(it) })
                    SinceFigure(Ic.gauge, stringResource(R.string.consumption), Fmt.n(per100, 1), "L/100", Modifier.weight(1.25f))
                }
                VersusLine(km, null, per100, remember(trips, from, per100) { per100?.let { Stats.versusOwn(trips, from, it, status?.outsideTemp, fuel = true) } })
                Spacer(Modifier.height(12.dp))
                MoreButton(moreSince) { moreSince = !moreSince }
                if (moreSince) {
                    Spacer(Modifier.height(4.dp))
                    StatLine(Ic.calendar, stringResource(R.string.refuelled_at), last?.let { Fmt.dateTime(it.startTs) } ?: stringResource(R.string.no_refuel_yet))
                    Divider()
                    StatLine(Ic.fuel, stringResource(R.string.refuelled_to), Fmt.pct(last?.socEnd))
                    Divider()
                    StatLine(Ic.fuel, stringResource(R.string.used_litres), Fmt.litres(l))
                    Divider()
                    StatLine(Ic.euro, stringResource(R.string.fuel_price_short), Fmt.n(last?.pricePerKwh ?: settings.fuelPrice, 2) + " €/L")
                }
            } else {
                val since = Stats.sinceLastCharge(trips, charges, status?.soc, cap, status?.odometerKm)
                val from = since.charge?.let { it.endTs ?: it.startTs } ?: 0
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SinceFigure(Ic.route, stringResource(R.string.driven), distance(since.drivenKm), "km", Modifier.weight(1f))
                    SinceFigure(Ic.battery, stringResource(R.string.battery_used), Fmt.n(since.socUsed), "%", Modifier.weight(1f), sub = since.kwhUsed?.let { "≈ " + Fmt.kwh(it) })
                    SinceFigure(Ic.gauge, stringResource(R.string.consumption), Fmt.n(since.kwhPer100, 1), "kWh/100", Modifier.weight(1.25f))
                }
                VersusLine(
                    since.drivenKm, since.socUsed, since.kwhPer100,
                    remember(comparable, from, since.kwhPer100) { since.kwhPer100?.let { Stats.versusOwn(comparable, from, it, status?.outsideTemp, fuel = false) } },
                )
                Spacer(Modifier.height(12.dp))
                MoreButton(moreSince) { moreSince = !moreSince }
                if (moreSince) {
                    Spacer(Modifier.height(4.dp))
                    StatLine(Ic.calendar, stringResource(R.string.charged_at), since.charge?.let { Fmt.dateTime(it.endTs ?: it.startTs) } ?: stringResource(R.string.no_charge_yet))
                    Divider()
                    StatLine(Ic.battery, stringResource(R.string.charged_to), Fmt.pct(since.charge?.socEnd))
                    Divider()
                    StatLine(Ic.bolt, stringResource(R.string.used_kwh), since.kwhUsed?.let { "≈ " + Fmt.kwh(it) } ?: "–")
                    Divider()
                    StatLine(Ic.euro, stringResource(R.string.battery_price), Fmt.n((since.charge?.pricePerKwh ?: Pricing.typical(settings)) * 100, 1) + " ct/kWh")
                    // Which battery size the kWh are worked out with.
                    val measured by vm.repo.usable.collectAsStateWithLifecycle()
                    cap?.let {
                        val note = if (settings.batteryKwh > 0) R.string.size_note_own else if (measured != null && !settings.demo) R.string.size_note_measured else R.string.size_note_nominal
                        Txt(stringResource(note, Fmt.kwh(it)), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
                    }
                    Txt(stringResource(R.string.versus_note), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            MonthConsumption(trips, today, combustion, energy) { chargesOpen = true }
        }

        // ---- statistics by year / month (like the dashboard)
        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.statistics))
        val years = remember(trips) { (trips.map { Stats.date(it.startTs).year } + today.year).distinct().sortedDescending() }
        Card {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val allYears = stringResource(R.string.all_years)
                Picker(if (year == 0) allYears else year.toString(), listOf(0 to allYears) + years.map { it to it.toString() }, Modifier.weight(1f)) { y ->
                    year = y
                    if (y == 0) month = 0
                    if (y == today.year && month > today.monthValue) month = today.monthValue
                }
                if (year != 0) {
                    val months = (1..(if (year == today.year) today.monthValue else 12)).reversed().map { it to Fmt.monthName(it) }
                    Picker(if (month == 0) stringResource(R.string.whole_year) else Fmt.monthName(month), listOf(0 to stringResource(R.string.whole_year)) + months, Modifier.weight(1f)) { month = it }
                }
            }
            val (from, toDate) = when {
                year == 0 -> LocalDate.of(1970, 1, 1) to today.plusDays(1)
                month == 0 -> LocalDate.of(year, 1, 1) to LocalDate.of(year + 1, 1, 1)
                else -> Stats.monthRange(year, month)
            }
            val st = Stats.period(trips, charges, from, toDate, Pricing.typical(settings), settings.fuelPrice)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth()) {
                BigFigure(Ic.route, stringResource(R.string.kilometres), Fmt.n(st.distanceKm), Modifier.weight(1f), unit = "km")
                val use = if (combustion) st.lPer100?.let { Fmt.n(it, 1) } else st.kwhPer100?.let { Fmt.approx(st.kwhEstimated, Fmt.n(it, 1)) }
                BigFigure(Ic.gauge, stringResource(R.string.avg_consumption), use ?: "–", Modifier.weight(1f), unit = (if (combustion) "L/100" else "kWh/100").takeIf { use != null })
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                BigFigure(Ic.euro, stringResource(R.string.trip_costs), if (st.hasCost) Fmt.n(st.cost, 2) else "–", Modifier.weight(1f), unit = "€".takeIf { st.hasCost })
                BigFigure(Ic.flag, stringResource(R.string.trips_count), st.trips.toString(), Modifier.weight(1f))
            }
            if (st.byCategory.values.any { it > 0 }) {
                Spacer(Modifier.height(14.dp))
                CategoryBar(st.byCategory)
            }
            Spacer(Modifier.height(14.dp))
            MoreButton(more) { more = !more }
            if (more) {
                Spacer(Modifier.height(4.dp))
                if (combustion) StatLine(Ic.fuel, stringResource(R.string.fuel_used), Fmt.litres(st.fuelL))
                else StatLine(Ic.bolt, stringResource(R.string.kwh_used), Fmt.kwh(st.kwh, 0))
                Divider()
                StatLine(Ic.coins, stringResource(R.string.avg_cost_100), st.costPer100?.let { Fmt.euro(it) } ?: "–")
                Divider()
                StatLine(Ic.ruler, stringResource(R.string.avg_km_trip), Fmt.km(st.kmPerTrip, 1))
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
        SectionLabel(stringResource(R.string.by_temperature))
        Card { TemperatureChart(trips, combustion, today) }
        BottomBarSpace()
    }

    if (chargesOpen) ChargesSheet(charges, vm) { chargesOpen = false }
    if (cyclesOpen) CyclesSheet(Stats.cycles(comparable, charges, status?.soc, cap, now, status?.odometerKm), trips, today, energy, vm) { cyclesOpen = false }
    if (estimateOpen) EstimateSheet(Stats.cycles(comparable, charges, status?.soc, cap, now, status?.odometerKm), trips, today, energy) { estimateOpen = false }
}

/** What was really driven against the estimate: the months, or one year against another. */
@Composable
private fun EstimateSheet(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, today: LocalDate, energy: app.plumen.domain.TripEnergy, onDismiss: () -> Unit) {
    var span by remember { mutableStateOf(CycleSpan.MONTHS) }
    Sheet(stringResource(R.string.actual_vs_estimate), onDismiss) {
        Segmented(listOf(CycleSpan.MONTHS to stringResource(R.string.months), CycleSpan.YEAR to stringResource(R.string.year)), span) { span = it }
        Spacer(Modifier.height(12.dp))
        if (span == CycleSpan.YEAR) CyclesYear(cycles, trips, today, energy) else CyclesMonths(cycles, trips, today, energy)
    }
}

/** Wide button that unfolds the rest of a card. */
@Composable
private fun MoreButton(open: Boolean, onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(12.dp)
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().height(48.dp).plumenBorder(interaction, open, shape).clip(shape).background(p.surface).clickable(interaction, null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(stringResource(if (open) R.string.less else R.string.more), size = 15, weight = FontWeight.Medium)
        Spacer(Modifier.width(8.dp))
        Icon(Ic.down, null, tint = p.muted, modifier = Modifier.size(16.dp).rotate(if (open) 180f else 0f))
    }
}

@Composable
private fun CyclesSheet(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, today: LocalDate, energy: app.plumen.domain.TripEnergy, vm: MainViewModel, onDismiss: () -> Unit) {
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
            CycleSpan.MONTHS -> CyclesMonths(cycles, trips, today, energy)
            CycleSpan.YEAR -> CyclesYear(cycles, trips, today, energy)
        }
    }
    // Tapping a cycle opens its charge with the charge curve, like in All charges.
    open?.let { c -> ChargeSheet(c, vm) { open = null } }
}

private fun kwh100(v: Double?) = v?.let { Fmt.n(it, 1) } ?: "–"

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
    val withCons = sel.filter { it.kwhPer100 != null && it.drivenKm > 0 }
    val cons = withCons.sumOf { it.kwhUsed ?: 0.0 }.let { k -> withCons.sumOf { it.drivenKm }.takeIf { it > 0 }?.let { k / it * 100 } }
    val done = sel.filter { it.next != null }
    val (real, _) = Stats.rangeAt100(sel)
    TileGrid(
        { m -> StatTile(stringResource(R.string.avg_consumption), kwh100(cons), sub = "kWh/100 km", modifier = m) },
        { m -> StatTile(stringResource(R.string.avg_km_charge), Fmt.n(done.map { it.drivenKm }.average().takeIf { !it.isNaN() }), sub = "km", modifier = m) },
        { m -> StatTile(stringResource(R.string.range_at_100), Fmt.n(real), sub = "km", modifier = m) },
        { m -> StatTile(stringResource(R.string.charges_count), sel.size.toString(), sub = yearSel?.toString() ?: stringResource(R.string.all), modifier = m) },
    )
    Spacer(Modifier.height(12.dp))
    if (sel.isEmpty()) Txt(stringResource(R.string.no_cycles), color = p.muted)
    val expanded = remember { mutableStateMapOf<Int, Boolean>() }
    Stats.byWeek(sel.sortedByDescending { it.charge.startTs }) { it.charge.startTs }.forEachIndexed { index, w ->
        val key = w.year * 100 + w.week
        val isOpen = expanded[key] ?: (index == 0)
        val wc = w.items.filter { it.kwhUsed != null && it.drivenKm > 0 }
        val wCons = wc.sumOf { it.drivenKm }.takeIf { it > 0 }?.let { wc.sumOf { c -> c.kwhUsed!! } / it * 100 }
        val perDay = remember(w) { (0L..6L).map { d -> val day = w.from.plusDays(d); w.items.filter { Stats.date(it.charge.startTs) == day }.sumOf { it.drivenKm } } }
        WeekCardShell(
            w.week, w.from, w.to, isOpen, { expanded[key] = !isOpen },
            total = Fmt.km(w.items.sumOf { it.drivenKm }), perDay = perDay,
            chips = {
                WeekChip(chargesText(w.items.size))
                if (wCons != null) WeekChip(kwh100(wCons) + " kWh/100")
            },
        ) {
            w.items.groupBy { Stats.date(it.charge.startTs) }.forEach { (day, list) ->
                DayLabel(day)
                list.forEach { c -> CycleEntry(c) { onOpen(c.charge) } }
            }
        }
    }
}

/** Estimate colour: green = got further than estimated, gold = up to 10 % short, red = more. */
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
                Txt(stringResource(if (running) R.string.since_charge else R.string.cycle), size = 14, weight = FontWeight.Medium, maxLines = 1)
                Txt(" · " + stringResource(R.string.days_value, Fmt.n(c.days, 1)), size = 14, color = p.dim, maxLines = 1)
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
                "${Fmt.n(top)} → ${Fmt.n(now)} %" + (c.kwhUsed?.let { " · " + stringResource(R.string.cycle_used, Fmt.kwh(it)) } ?: ""),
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
                    Txt(kwh100(k) + " kWh/100" + (score?.let { " · " + Fmt.signedPct(it) } ?: ""), size = 11, color = if (score == null) p.muted else col, weight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Txt(Fmt.km(c.drivenKm, 1), size = 15, weight = FontWeight.SemiBold, maxLines = 1)
            c.estimateKm?.let { e -> Txt(stringResource(R.string.estimate_n, Fmt.n(e) + " km"), size = 11, color = col, maxLines = 1) }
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

/** Months: average consumption, speed, estimated and real range at 100 %, change to the previous month. */
@Composable
private fun CyclesMonths(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, today: LocalDate, energy: app.plumen.domain.TripEnergy) {
    val p = P.c
    val yFrom = LocalDate.of(today.year, 1, 1)
    val yTo = yFrom.plusYears(1)
    val yTrips = Stats.tripsIn(trips, yFrom, yTo)
    val yStats = Stats.period(trips, emptyList(), yFrom, yTo, 0.0, 0.0)
    val (yReal, yEst) = Stats.rangeAt100(Stats.cyclesIn(cycles, yFrom, yTo))
    TileGrid(
        { m -> StatTile(stringResource(R.string.avg_consumption) + " " + today.year, Fmt.approx(yStats.kwhEstimated, kwh100(yStats.kwhPer100)), sub = "kWh/100 km", modifier = m) },
        { m -> StatTile(stringResource(R.string.avg_speed_short), Fmt.n(Stats.avgSpeed(yTrips)), sub = "km/h", modifier = m) },
        { m -> StatTile(stringResource(R.string.range_at_100), Fmt.n(yReal), sub = stringResource(R.string.real_vs_estimate, Fmt.n(yEst)), modifier = m, valueColor = rangeColor(yReal, yEst)) },
        { m -> StatTile(stringResource(R.string.driven), Fmt.n(yStats.distanceKm), sub = "km · " + tripsText(yStats.trips), modifier = m) },
    )
    Spacer(Modifier.height(12.dp))
    val months = trips.map { val d = Stats.date(it.startTs); d.year * 100 + d.monthValue }.distinct().sortedDescending()
    val maxCons = months.mapNotNull { k -> Stats.period(trips, emptyList(), LocalDate.of(k / 100, k % 100, 1), LocalDate.of(k / 100, k % 100, 1).plusMonths(1), 0.0, 0.0).kwhPer100 }.maxOrNull() ?: 1.0
    months.forEach { k ->
        val from = LocalDate.of(k / 100, k % 100, 1)
        val to = from.plusMonths(1)
        val st = Stats.period(trips, emptyList(), from, to, 0.0, 0.0)
        val prev = Stats.period(trips, emptyList(), from.minusMonths(1), from, 0.0, 0.0)
        val rough = energy.mixed(Stats.tripsIn(trips, from.minusMonths(1), to))
        val ch = if (st.kwhPer100 != null && prev.kwhPer100 != null && prev.kwhPer100 > 0) (st.kwhPer100 - prev.kwhPer100) / prev.kwhPer100 * 100 else null
        val (real, est) = Stats.rangeAt100(Stats.cyclesIn(cycles, from, to))
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(if (from.year == today.year) Fmt.monthName(from.monthValue) else Fmt.month(from.year, from.monthValue), size = 15, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Box(Modifier.width(56.dp)) { MiniBar(((st.kwhPer100 ?: 0.0) / maxCons).toFloat(), p.blue) }
                Spacer(Modifier.width(8.dp))
                Txt(Fmt.approx(st.kwhEstimated, kwh100(st.kwhPer100)) + " kWh", size = 14)
                Spacer(Modifier.width(10.dp))
                Txt(ch?.let { Fmt.approx(rough, Fmt.signedPct(it)) } ?: "–", size = 13, weight = FontWeight.SemiBold,
                    color = when { ch == null -> p.dim; rough -> p.muted; ch > 5 -> p.red; ch < -5 -> p.green; else -> p.muted })
            }
            Txt(
                "Ø " + Fmt.n(Stats.avgSpeed(Stats.tripsIn(trips, from, to))) + " km/h · " +
                    stringResource(R.string.estimate_n, est?.let { Fmt.n(it) + " km" } ?: "–") + " · " +
                    stringResource(R.string.real_n, real?.let { Fmt.n(it) + " km" } ?: "–"),
                size = 12, color = if (real != null && est != null) rangeColor(real, est) else p.dim,
            )
        }
        Divider()
    }
    Txt(stringResource(R.string.cycles_months_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun rangeColor(real: Double?, est: Double?): androidx.compose.ui.graphics.Color =
    if (real == null || est == null) P.c.text else if (real >= est) P.c.green else P.c.red

/** Year: one year against another, month by month. */
@Composable
private fun CyclesYear(cycles: List<Cycle>, trips: List<app.plumen.db.Trip>, today: LocalDate, energy: app.plumen.domain.TripEnergy) {
    val p = P.c
    val years = remember(trips) { (trips.map { Stats.date(it.startTs).year } + today.year).distinct().sortedDescending() }
    var a by remember { mutableIntStateOf(years.first()) }
    var b by remember { mutableStateOf<Int?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Picker(a.toString(), years.map { it to it.toString() }, Modifier.weight(1f)) { a = it; if (b == it) b = null }
        Txt(stringResource(R.string.versus), size = 13, color = p.muted)
        val others = years.filter { it != a }
        Picker(b?.toString() ?: stringResource(R.string.no_second_year), listOf<Pair<Int?, String>>(null to stringResource(R.string.no_second_year)) + others.map { it to it.toString() }, Modifier.weight(1f)) { b = it }
    }
    Spacer(Modifier.height(12.dp))
    fun yr(y: Int) = LocalDate.of(y, 1, 1) to LocalDate.of(y + 1, 1, 1)
    val (af, at) = yr(a)
    val sa = Stats.period(trips, emptyList(), af, at, 0.0, 0.0)
    val sb = b?.let { val (f, t) = yr(it); Stats.period(trips, emptyList(), f, t, 0.0, 0.0) }
    val ra = Stats.rangeAt100(Stats.cyclesIn(cycles, af, at))
    val rb = b?.let { val (f, t) = yr(it); Stats.rangeAt100(Stats.cyclesIn(cycles, f, t)) }
    val va = Stats.avgSpeed(Stats.tripsIn(trips, af, at))
    val vb = b?.let { val (f, t) = yr(it); Stats.avgSpeed(Stats.tripsIn(trips, f, t)) }
    fun pair(x: String, y: String?) = if (y == null) x else "$x / $y"
    TileGrid(
        { m -> StatTile(stringResource(R.string.avg_consumption), pair(Fmt.approx(sa.kwhEstimated, kwh100(sa.kwhPer100)), sb?.let { Fmt.approx(it.kwhEstimated, kwh100(it.kwhPer100)) }), sub = "kWh/100 km", modifier = m) },
        { m -> StatTile(stringResource(R.string.avg_speed_short), pair(Fmt.n(va), b?.let { Fmt.n(vb) }), sub = "km/h", modifier = m) },
        { m -> StatTile(stringResource(R.string.range_real), pair(Fmt.n(ra.first), rb?.let { Fmt.n(it.first) }), sub = stringResource(R.string.real_vs_estimate, Fmt.n(ra.second)), modifier = m) },
        { m -> StatTile(stringResource(R.string.driven), pair(Fmt.n(sa.distanceKm), sb?.let { Fmt.n(it.distanceKm) }), sub = "km", modifier = m) },
    )
    Spacer(Modifier.height(12.dp))
    (1..12).forEach { mo ->
        val fa = LocalDate.of(a, mo, 1)
        val ma = Stats.period(trips, emptyList(), fa, fa.plusMonths(1), 0.0, 0.0)
        val mb = b?.let { val f = LocalDate.of(it, mo, 1); Stats.period(trips, emptyList(), f, f.plusMonths(1), 0.0, 0.0) }
        if (ma.trips == 0 && (mb?.trips ?: 0) == 0) return@forEach
        val rma = Stats.rangeAt100(Stats.cyclesIn(cycles, fa, fa.plusMonths(1))).first
        val rough = energy.mixed(Stats.tripsIn(trips, fa, fa.plusMonths(1)) + (b?.let { val f = LocalDate.of(it, mo, 1); Stats.tripsIn(trips, f, f.plusMonths(1)) }).orEmpty())
        val ch = if (ma.kwhPer100 != null && mb?.kwhPer100 != null && mb.kwhPer100 > 0) (ma.kwhPer100 - mb.kwhPer100) / mb.kwhPer100 * 100 else null
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(Fmt.monthName(mo), size = 15, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Txt(pair(Fmt.approx(ma.kwhEstimated, kwh100(ma.kwhPer100)), mb?.let { Fmt.approx(it.kwhEstimated, kwh100(it.kwhPer100)) }) + " kWh", size = 14)
                if (ch != null) Txt("  " + Fmt.approx(rough, Fmt.signedPct(ch)), size = 13, weight = FontWeight.SemiBold, color = if (rough) p.muted else if (ch > 0) p.red else p.green)
            }
            Txt(
                "Ø " + pair(Fmt.n(Stats.avgSpeed(Stats.tripsIn(trips, fa, fa.plusMonths(1)))), null) + " km/h · " +
                    stringResource(R.string.range_short) + " " + (rma?.let { Fmt.n(it) } ?: "–") + " · " +
                    pair(Fmt.n(ma.distanceKm), mb?.let { Fmt.n(it.distanceKm) }) + " km",
                size = 12, color = p.dim,
            )
        }
        Divider()
    }
    Txt(stringResource(R.string.cycles_year_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp))
}

/** This month's average consumption against last month (whole month), like the dashboard. */
@Composable
private fun MonthConsumption(trips: List<app.plumen.db.Trip>, today: LocalDate, combustion: Boolean, energy: app.plumen.domain.TripEnergy, onAll: () -> Unit) {
    val p = P.c
    val first = today.withDayOfMonth(1)
    val cur = Stats.period(trips, emptyList(), first, today.plusDays(1), 0.0, 0.0)
    val prev = Stats.period(trips, emptyList(), first.minusMonths(1), first, 0.0, 0.0)
    val c = if (combustion) cur.lPer100 else cur.kwhPer100
    val pc = if (combustion) prev.lPer100 else prev.kwhPer100
    val unit = if (combustion) "L/100 km" else "kWh/100 km"
    val pct = if (c != null && pc != null && pc > 0) kotlin.math.round((c - pc) / pc * 100) else null
    // like the dashboard: from +3 % red (more), from −3 % green (more efficient), between grey
    // Old and new battery estimates side by side: only roughly comparable, so no verdict.
    val rough = !combustion && energy.mixed(Stats.tripsIn(trips, first.minusMonths(1), today.plusDays(1)))
    val color = when { pct == null || rough -> p.muted; pct >= 3 -> p.red; pct <= -3 -> p.green; else -> p.muted }
    val label = when { pct == null -> null; rough -> R.string.only_rough; pct >= 3 -> R.string.more_consumption; pct <= -3 -> R.string.less_consumption; else -> R.string.same_as_prev }
    val sel = trips.filter { val d = Stats.date(it.startTs); !d.isBefore(first) && !d.isAfter(today) }
    val hours = sel.sumOf { it.durationSec } / 3600.0
    val speed = if (hours > 0) sel.sumOf { it.distanceKm } / hours else null
    // Dashboard animation: grey with turning dots first (layout stays), then number and labels fade
    // in (650 ms) while their colour and the tile's border tint turn to the result colour, and the
    // bars grow with an ease-out (600 ms). Pressing: silver border and slightly pressed in.
    var shown by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(650); shown = true }
    val easeOut = androidx.compose.animation.core.CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
    val fade by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, androidx.compose.animation.core.tween(650), label = "fade")
    val grow by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, androidx.compose.animation.core.tween(600, easing = easeOut), label = "grow")
    val tint by androidx.compose.animation.animateColorAsState(if (shown) color else p.muted, androidx.compose.animation.core.tween(650), label = "tint")
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.99f else 1f, androidx.compose.animation.core.tween(150), label = "press")
    val shape = RoundedCornerShape(14.dp)
    val border = if (pressed) p.silver else tint.copy(alpha = 0.3f)
    Row(
        Modifier.fillMaxWidth().scale(press)
            .then(if (pressed) Modifier.glow(p.silver, shape) else Modifier)
            .border(1.5.dp, border, shape).clip(shape).background(p.surface)
            .clickable(interaction, null, enabled = shown, onClick = onAll).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(96.dp).heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
            if (!shown) DotSpinner(26.dp, p.muted)
            else Column(Modifier.alpha(fade), horizontalAlignment = Alignment.CenterHorizontally) {
                Txt(pct?.let { Fmt.approx(rough, (if (it > 0) "+" else if (it < 0) "−" else "±") + Fmt.n(kotlin.math.abs(it)) + " %") } ?: "–", size = if (rough) 20 else 24, maxLines = 1, weight = FontWeight.Bold, color = tint)
                Txt(stringResource(label ?: R.string.too_little_data).uppercase(), size = 9, weight = FontWeight.SemiBold, color = tint, align = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 3)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(Fmt.monthName(today.monthValue) + " · Ø " + (c?.let { Fmt.approx(!combustion && (cur.kwhEstimated || rough), Fmt.n(it, 1)) + " " + unit } ?: "–"), size = 14, weight = FontWeight.Medium, maxLines = 1,
                color = if (shown) p.text else p.muted)
            Spacer(Modifier.height(8.dp))
            val max = (maxOf(c ?: 0.0, pc ?: 0.0) * 1.08).takeIf { it > 0 } ?: 1.0
            MiniBar(((c ?: 0.0) / max).toFloat() * grow, tint)
            Spacer(Modifier.height(4.dp))
            MiniBar(((pc ?: 0.0) / max).toFloat() * grow, p.muted, height = 4.dp)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().alpha(fade)) {
                Txt("Ø " + (speed?.let { Fmt.n(it) } ?: "–") + " km/h", size = 12, color = p.dim, modifier = Modifier.weight(1f))
                Txt(stringResource(R.string.previous_month_value, pc?.let { Fmt.approx(!combustion && (prev.kwhEstimated || rough), Fmt.n(it, 1)) } ?: "–"), size = 12, color = p.dim)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.all_charges), size = 13, color = p.gold)
                Spacer(Modifier.width(4.dp))
                Icon(Ic.chevron, null, tint = p.gold, modifier = Modifier.size(14.dp))
            }
        }
    }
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
private fun SinceFigure(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, unit: String, modifier: Modifier, sub: String? = null) {
    val p = P.c
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = p.muted, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Txt(label, size = 12, color = p.muted, maxLines = 1)
        }
        Row {
            Txt(value, size = 26, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
            if (value != "–") Txt(" $unit", size = 12, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        if (sub != null) Txt(sub, size = 12, color = p.dim, maxLines = 1)
    }
}

private fun distance(km: Double) = Fmt.n(km, if (km < 100) 1 else 0)

/** How the consumption since the last charge or refuel compares with the own average; [socUsed] is null for fuel. */
@Composable
private fun VersusLine(km: Double, socUsed: Double?, per100: Double?, v: app.plumen.domain.Versus?) {
    val p = P.c
    val short = km < Stats.JUDGE_KM || socUsed != null && socUsed < Stats.JUDGE_SOC
    if (!short && per100 == null) return
    val (icon, color, text) = when {
        short -> Triple(Ic.info, p.muted, stringResource(R.string.versus_too_short))
        v == null -> Triple(Ic.info, p.muted, stringResource(R.string.versus_no_data))
        else -> {
            val avg = Fmt.n(v.average, 1)
            val pct = Fmt.n(kotlin.math.abs(v.pct)) + " %"
            val line = when (v.verdict) {
                -1 -> stringResource(if (v.sameTemperature) R.string.versus_temp_below else R.string.versus_month_below, pct, avg)
                1 -> stringResource(if (v.sameTemperature) R.string.versus_temp_above else R.string.versus_month_above, pct, avg)
                else -> stringResource(if (v.sameTemperature) R.string.versus_temp_like else R.string.versus_month_like, avg)
            }
            Triple(
                when (v.verdict) { -1 -> Ic.arrowDown; 1 -> Ic.arrowUp; else -> Ic.equal },
                when (v.verdict) { -1 -> p.green; 1 -> p.red; else -> p.muted },
                Fmt.approx(km < Stats.ROUGH_KM, line),
            )
        }
    }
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

/** Bordered selector that opens a short list (year, month). */
@Composable
private fun <T> Picker(text: String, options: List<Pair<T, String>>, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        PButton(text, Modifier.fillMaxWidth(), icon = Ic.down, selected = open) { open = true }
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = P.c.card) {
            options.forEach { (v, label) ->
                androidx.compose.material3.DropdownMenuItem(text = { Txt(label, size = 15) }, onClick = { open = false; onPick(v) })
            }
        }
    }
}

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
private fun CategoryBar(byCategory: Map<TripCategory, Double>) {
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
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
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
private fun TemperatureChart(trips: List<app.plumen.db.Trip>, fuel: Boolean, today: LocalDate) {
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
    val values = remember(trips, from, fuel) { Stats.byTemperature(trips, from, fuel) }
    val max = values.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Stats.tempBands.forEachIndexed { i, (label, _) ->
        val v = values[i]
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("$label °C", size = 13, color = p.muted, maxLines = 1, modifier = Modifier.width(72.dp))
            Row(Modifier.weight(1f).height(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (v != null) {
                    // The longest bar still leaves room for its end mark.
                    Box(Modifier.fillMaxWidth((v / max).toFloat().coerceIn(0.04f, 1f) * 0.94f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(p.active))
                    Spacer(Modifier.width(3.dp))
                    Box(Modifier.width(4.dp).height(16.dp).clip(RoundedCornerShape(2.dp)).background(p.active))
                }
            }
            Txt(v?.let { Fmt.n(it, 1) } ?: "–", size = 13, color = if (v == null) p.dim else p.text, weight = FontWeight.SemiBold, maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(48.dp))
        }
    }
    Spacer(Modifier.height(8.dp))
    Txt(stringResource(if (fuel) R.string.by_temperature_hint_fuel else R.string.by_temperature_hint), size = 11, color = p.dim)
}
