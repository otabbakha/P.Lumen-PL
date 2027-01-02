package app.plumen.ui.screens

import app.plumen.ui.largeFont
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import app.plumen.ui.Stat
import app.plumen.ui.StatRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import app.plumen.R
import app.plumen.db.Charge
import app.plumen.domain.ChargeCalc
import app.plumen.domain.MyPlaces
import app.plumen.domain.Stats
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.Txt

/** Details of one session: plugged in → unplugged, level, energy, price, cost. */
@Composable
fun ChargeSheet(shown: Charge, vm: app.plumen.ui.MainViewModel, /** Opens to type the price. */ atPrice: Boolean = false, onDismiss: () -> Unit) {
    val p = P.c
    // Changes (AC/DC, price) are saved at once and shown here straight away.
    var c by remember(shown.id) { mutableStateOf(shown) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val charge = c.kind == "charge"
    var priceText by remember(shown.id) { mutableStateOf(c.pricePerKwh?.takeIf { !atPrice || c.priceManual }?.let { Fmt.n(it, 2) } ?: "") }
    val priceField = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Where it was charged (plug-in position, seen from Home) and the price the app would use.
    val places by vm.places.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val atHome = MyPlaces.atHome(MyPlaces.home(places), c.latitude, c.longitude)
    val source = MyPlaces.priceSource(c.dc, atHome)
    val appPrice by androidx.compose.runtime.produceState<Double?>(null, c.dc, atHome, settings) { value = vm.repo.appPrice(c) }
    Sheet(stringResource(if (charge) R.string.charging_session else R.string.refuel), onDismiss) {
        if (!charge) {
            SheetCard {
                row { SheetLine(stringResource(R.string.start), Fmt.dateTime(c.startTs), icon = Ic.plug) }
                row { SheetLine(stringResource(R.string.level), "${Fmt.n(c.socStart)} → ${Fmt.n(c.socEnd)} %", icon = Ic.battery) }
                row { SheetLine(stringResource(R.string.cost), Fmt.money(c.cost), icon = Ic.coins) }
                row { SheetLine(stringResource(R.string.row_odometer), Fmt.km(c.odometerKm), icon = Ic.gauge) }
            }
            return@Sheet
        }
        val day = Stats.date(c.startTs)
        Row(Modifier.padding(start = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(listOfNotNull(Fmt.weekday(day) + ", " + Fmt.shortDate(day), atHome?.let { stringResource(if (it) R.string.place_home else R.string.on_the_road) }).joinToString(" · "), size = 13, color = p.muted)
            if (c.provisional) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.border(1.dp, p.border, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) { Txt(stringResource(R.string.charge_provisional), size = 12, color = p.dim) }
            }
        }
        ChargeTimes(c)
        Spacer(Modifier.height(12.dp))
        val status = vm.status.collectAsStateWithLifecycle().value
        val running = c.endTs == null && c.chargeEndTs == null && status?.charging == true
        val course by androidx.compose.runtime.produceState(app.plumen.domain.ChargeSections.Course(), c, status) { value = vm.repo.chargeCourse(c) }
        ChargeValues(c, status, course.pauses, course.about)
        val note = when {
            c.provisional -> R.string.charge_note_provisional
            c.source == ChargeCalc.EVCC -> R.string.charge_note_meter
            c.source == ChargeCalc.LEVEL -> R.string.charge_note_level
            else -> null
        }
        if (note != null) Txt(stringResource(note), size = 12, color = p.dim, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
        Spacer(Modifier.height(12.dp))
        if (course.sections.isNotEmpty()) {
            ChargeBar(course, running, settings.chargeLimit.takeIf { it > 0 })
            Spacer(Modifier.height(12.dp))
        }
        app.plumen.ui.Segmented(listOf(false to stringResource(R.string.charge_ac), true to stringResource(R.string.charge_dc)), c.dc == true) { v ->
            scope.launch {
                c = vm.repo.setChargeDc(c, v)
                if (!c.priceManual) priceText = c.pricePerKwh?.let { Fmt.n(it, 2) } ?: ""
            }
        }
        Txt(stringResource(R.string.charge_kind_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
        Spacer(Modifier.height(12.dp))
        app.plumen.ui.Field(priceText, { v ->
            priceText = v
            val t = v.trim().replace(',', '.')
            // Empty = the app chooses the price again; otherwise only valid numbers are saved.
            if (t.isEmpty()) scope.launch { c = vm.repo.setChargePrice(c, null) }
            else t.toDoubleOrNull()?.takeIf { it >= 0 }?.let { eur -> scope.launch { c = vm.repo.setChargePrice(c, eur) } }
        }, stringResource(R.string.charge_price, Fmt.priceUnit()), Modifier.focusRequester(priceField), number = true)
        // Once the sheet has come up; the field scrolls into view by itself.
        if (atPrice) androidx.compose.runtime.LaunchedEffect(shown.id) { kotlinx.coroutines.delay(450); runCatching { priceField.requestFocus(); keyboard?.show() } }
        Txt(stringResource(R.string.charge_price_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
        if (priceText.isBlank()) appPrice?.let { ap ->
            val v = Fmt.price(ap)
            Txt(
                when (source) {
                    MyPlaces.Source.HOME -> stringResource(R.string.charge_price_empty_home, v)
                    MyPlaces.Source.AC_ROAD -> stringResource(R.string.charge_price_empty_ac, v)
                    MyPlaces.Source.DC -> stringResource(R.string.charge_price_empty_dc, v)
                },
                size = 12, color = p.dim, modifier = Modifier.padding(top = 2.dp, start = 4.dp),
            )
        }
    }
}

/** Plugged in, charging, unplugged: the three times of a charge. Charges of older app versions only know the first and the last. */
@Composable
private fun ChargeTimes(c: Charge) {
    val p = P.c
    // The date only where it is not that of the header.
    fun at(ts: Long) = if (Stats.date(ts) == Stats.date(c.startTs)) Fmt.time(ts) else Fmt.dateTime(ts)
    @Composable
    fun line(label: String, value: String, active: Boolean) {
        val col = if (active) p.text else p.muted
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).then(if (active) Modifier.background(p.green, CircleShape) else Modifier.border(2.dp, p.muted, CircleShape)))
            Spacer(Modifier.width(12.dp))
            Txt(label, size = 14, color = col, modifier = Modifier.weight(1f))
            Txt(value, size = 14, color = col)
        }
    }
    app.plumen.ui.Card(padding = 8.dp, background = p.surface.copy(alpha = if (p.dark) 0.55f else 0.7f), borderColor = p.border) {
        line(stringResource(R.string.plugged_in), at(c.startTs), false)
        c.chargeStartTs?.let { from -> line(stringResource(R.string.state_charging), at(from) + " – " + (c.chargeEndTs?.let(::at) ?: stringResource(R.string.running)), true) }
        line(stringResource(R.string.unplugged), c.endTs?.let(::at) ?: "–", false)
    }
}

@Composable
private fun ChargeValues(c: Charge, s: app.plumen.domain.VehicleStatus?, pauses: Long, about: Boolean) {
    val p = P.c
    // Without a meter, energy and cost are only as good as the battery level.
    val estimated = c.source == ChargeCalc.LEVEL
    val now = System.currentTimeMillis() / 1000
    val parts = remember(c.priceParts) { ChargeCalc.decode(c.priceParts) }
    var open by remember(c.id) { mutableStateOf(false) }
    SheetCard {
        // Pauses, and a start before the first reading, are only known roughly, because the app looks at the car now and then.
        ChargeCalc.seconds(c, now, pauses)?.let { sec -> row { SheetLine(stringResource(if (pauses > 0) R.string.charging_time else R.string.duration), Fmt.approx(about, Fmt.duration(sec)), icon = Ic.clock) } }
        // While it charges the same value as on Home.
        val running = s?.takeIf { c.endTs == null && it.charging }
        (if (running != null) ChargeCalc.runningKw(c, running, now, pauses)?.let(Fmt::aboutKw) else ChargeCalc.averageKw(c, now, pauses)?.let { Fmt.approx(about, Fmt.n(it, 1) + " kW") })
            ?.let { kw -> row { SheetLine(stringResource(R.string.avg_power), kw, icon = Ic.gauge) } }
        // Without its session, the meter may only know a part of the charge.
        c.meterKwh?.takeIf { c.source == ChargeCalc.EVCC }?.let { v -> row { SheetLine(stringResource(R.string.charge_from_wallbox), Fmt.kwh(v), icon = Ic.plug) } }
        if (c.source == null) row { SheetLine(stringResource(R.string.energy), Fmt.kwh(c.kwh), icon = Ic.bolt) }
        c.batteryKwh?.let { v -> row { SheetLine(stringResource(R.string.charge_into_battery), Fmt.approx(true, Fmt.kwh(v)), valueColor = p.muted, icon = Ic.battery) } }
        row { SheetLine(stringResource(R.string.charge_level), "${Fmt.n(c.socStart)} → ${Fmt.n(c.socEnd)} %", icon = Ic.battery) }
        row {
            Column(Modifier.then(if (parts.size > 1) Modifier.clickable { open = !open } else Modifier)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val price = c.pricePerKwh?.let { (if (c.priceManual || c.source == null) "" else "Ø ") + Fmt.cents(it) } ?: "–"
                    Box(Modifier.weight(1f)) { SheetLine(stringResource(R.string.charge_price_row), Fmt.approx(estimated && !c.priceManual && c.pricePerKwh != null, price), icon = Ic.money) }
                    if (parts.size > 1) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(16.dp).rotate(if (open) -90f else 90f))
                    }
                }
                if (open) Column(Modifier.padding(start = 32.dp, bottom = 10.dp)) {
                    parts.forEach { Txt(stringResource(R.string.charge_share, Fmt.kwh(it.kwh), Fmt.cents(it.price)), size = 13, color = p.muted, modifier = Modifier.padding(vertical = 2.dp)) }
                }
            }
        }
        row { SheetLine(stringResource(R.string.cost), Fmt.approx(estimated && c.cost != null, Fmt.money(c.cost)), icon = Ic.coins) }
        if (c.source != null && !c.provisional) row { SheetLine(stringResource(R.string.charge_source), if (c.source == ChargeCalc.EVCC) "evcc" else stringResource(R.string.charge_level), icon = Ic.cloud) }
        c.odometerKm?.let { v -> row { SheetLine(stringResource(R.string.row_odometer), Fmt.km(v), icon = Ic.gauge) } }
    }
}

/**
 * All charging and refuelling sessions, laid out like the trips: three tiles for the last 30 days,
 * then one card per calendar week (first one open) with the sessions by day.
 */
@Composable
fun ChargesSheet(charges: List<Charge>, vm: app.plumen.ui.MainViewModel, onDismiss: () -> Unit) {
    val p = P.c
    var open by remember { mutableStateOf<Charge?>(null) }
    val expanded = remember { mutableStateMapOf<Int, Boolean>() }
    val places by vm.places.collectAsStateWithLifecycle()
    val home = MyPlaces.home(places)
    val weeks = remember(charges) { Stats.byWeek(charges.sortedByDescending { it.startTs }) { it.startTs } }
    Sheet(stringResource(R.string.all_charges), onDismiss) {
        if (weeks.isEmpty()) Txt(stringResource(R.string.no_charge_yet), color = p.muted, modifier = Modifier.padding(vertical = 16.dp))
        else {
            val since = System.currentTimeMillis() / 1000 - 30 * 86400L
            val last30 = charges.filter { it.startTs >= since }
            val sessions = last30.filter { it.kind == "charge" }
            val cost = last30.mapNotNull { it.cost }
            StatRow(
                Stat(stringResource(R.string.charges_30d), sessions.size.toString()),
                Stat(stringResource(R.string.energy), Fmt.kwh(sessions.mapNotNull { it.kwh }.sum(), 0)),
                Stat(stringResource(R.string.cost), if (cost.isEmpty()) "–" else Fmt.money(cost.sum())),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
        }
        weeks.forEachIndexed { index, w ->
            val key = w.year * 100 + w.week
            val isOpen = expanded[key] ?: (index == 0)
            val perDay = remember(w) { (0L..6L).map { d -> val day = w.from.plusDays(d); w.items.filter { Stats.date(it.startTs) == day }.sumOf { it.kwh ?: 0.0 } } }
            val cost = w.items.mapNotNull { it.cost }
            val n = w.items.count { it.kind == "charge" }
            WeekCardShell(
                w.week, w.from, w.to, isOpen, { expanded[key] = !isOpen },
                total = Fmt.kwh(w.items.mapNotNull { it.kwh }.sum(), 1), perDay = perDay,
                chips = {
                    if (n > 0) WeekChip(chargesText(n))
                    val refuels = w.items.size - n
                    if (refuels > 0) WeekChip(if (refuels == 1) stringResource(R.string.one_refuel) else stringResource(R.string.n_refuels, refuels))
                    if (cost.isNotEmpty()) WeekChip(Fmt.money(cost.sum()))
                },
            ) {
                w.items.groupBy { Stats.date(it.startTs) }.forEach { (day, list) ->
                    DayLabel(day)
                    list.forEach { c -> ChargeEntry(c, MyPlaces.atHome(home, c.latitude, c.longitude)) { open = c } }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    open?.let { c -> ChargeSheet(c, vm) { open = null } }
}

/**
 * One session in the week card: round icon (home or pin when Home is set; gold ring while charging), time from → to with a
 * "running" pill, a bar from the level before (light) to the level after (green; fuel stays
 * yellow), and energy and cost on the right.
 */
@Composable
private fun ChargeEntry(c: Charge, atHome: Boolean?, onClick: () -> Unit) {
    val p = P.c
    val refuel = c.kind == "refuel"
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Divider()
    Row(
        Modifier.fillMaxWidth().clickable(interactionSource = none, indication = null, onClick = onClick).padding(vertical = 10.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).border(1.5.dp, if (c.running) p.gold else p.border, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(when { refuel -> Ic.fuel; atHome == true -> Ic.home; atHome == false -> Ic.pin; else -> Ic.bolt }, null, tint = if (c.running) p.gold else p.muted, modifier = Modifier.size(17.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(Fmt.time(c.startTs), size = 14, weight = FontWeight.Medium, maxLines = 1)
                // With a large font "running" needs the room; it says the same.
                if (!refuel && !(c.running && largeFont)) Txt(" → " + (if (c.running) "–" else Fmt.time(c.endTs)), size = 14, color = p.dim, maxLines = 1)
                if (!refuel) {
                    // AC or DC; not known counts as AC, like the cable on the car picture
                    val dc = c.dc == true
                    val col = if (dc) p.active else p.silver
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.clip(RoundedCornerShape(10.dp)).border(1.5.dp, col, RoundedCornerShape(10.dp)).padding(horizontal = 7.dp)) {
                        Txt(stringResource(if (dc) R.string.charge_dc else R.string.charge_ac), size = 11, color = col, weight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (c.running) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(p.gold.copy(alpha = 0.16f))
                            .border(1.5.dp, p.gold, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp),
                    ) { Txt(stringResource(R.string.running), size = 11, color = p.gold, weight = FontWeight.SemiBold, maxLines = 1) }
                }
            }
            Spacer(Modifier.height(6.dp))
            SessionBar(c.socStart, c.socEnd, if (refuel) p.yellow else p.green)
            Spacer(Modifier.height(3.dp))
            Txt("${Fmt.n(c.socStart)} → ${Fmt.n(c.socEnd)} %", size = 11, color = p.dim, maxLines = 1)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Txt(if (refuel) Fmt.money(c.cost) else Fmt.kwh(c.kwh, 1), size = 15, weight = FontWeight.SemiBold, maxLines = 1)
            if (!refuel) Txt(Fmt.money(c.cost), size = 11, color = p.dim, maxLines = 1)
        }
    }
}

/** Level before (light) and what was added (colour) on one thin track, with the end dot of all bars. */
@Composable
private fun SessionBar(from: Double?, to: Double?, color: androidx.compose.ui.graphics.Color) {
    val p = P.c
    val empty = if (p.dark) p.surface else androidx.compose.ui.graphics.Color(0xFFD5D9DF)
    val a = ((from ?: 0.0) / 100).toFloat().coerceIn(0f, 1f)
    val b = ((to ?: from ?: 0.0) / 100).toFloat().coerceIn(a, 1f)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val h = size.height; val r = androidx.compose.ui.geometry.CornerRadius(h / 2f)
        drawRoundRect(empty, cornerRadius = r)
        if (a > 0f) drawRoundRect(p.muted.copy(alpha = 0.35f), size = androidx.compose.ui.geometry.Size(size.width * b, h), cornerRadius = r)
        if (b > a) drawRoundRect(color, androidx.compose.ui.geometry.Offset(size.width * a, 0f), androidx.compose.ui.geometry.Size(size.width * (b - a), h), r)
        if (b < 0.97f) drawCircle(p.gold, 2.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width - h / 2f, h / 2f))
    }
}

@Composable internal fun TmpCharge() {
    fun c(run: Boolean, dc: Boolean) = Charge(vehicleId = "v", startTs = 1_798_000_000L, endTs = if (run) null else 1_798_009_000L, socStart = 28.0, socEnd = if (run) 64.0 else 100.0, kwh = 33.4, pricePerKwh = 0.59, dc = dc)
    Column(Modifier.fillMaxWidth().background(P.c.background).padding(top = 60.dp, start = 20.dp, end = 20.dp)) { ChargeEntry(c(true, true), true) {}; ChargeEntry(c(true, false), true) {}; ChargeEntry(c(false, true), false) {}; ChargeEntry(c(false, false), true) {} }
}
