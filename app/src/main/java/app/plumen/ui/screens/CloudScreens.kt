package app.plumen.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.core.arr
import app.plumen.core.bool
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.str
import app.plumen.data.AppSettings
import app.plumen.domain.RawAnswer
import app.plumen.domain.RawKind
import app.plumen.domain.Redact
import app.plumen.domain.Stats
import app.plumen.domain.StatusParser
import app.plumen.domain.SyncDays
import app.plumen.domain.TripRawLog
import app.plumen.domain.VehicleStatus
import app.plumen.remote.Command
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.ChipFlow
import app.plumen.ui.CleanupUi
import app.plumen.ui.Divider
import app.plumen.ui.DotSpinner
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.Txt
import app.plumen.ui.label
import kotlinx.serialization.json.JsonElement
import java.time.LocalDate
import java.util.Locale

/** Copies [text] to the clipboard. */
internal fun copyText(ctx: Context, label: String, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun dayText(d: LocalDate) = Fmt.weekday(d) + ", " + Fmt.shortDate(d)

/**
 * The stored raw answers of the last 7 days as bars (height = amount of data). A day without data
 * has no bar; when nothing could be read on it, a warning icon stands there instead.
 */
@Composable
internal fun RawDays(vm: MainViewModel) {
    val p = P.c
    val saved by vm.rawTrips.collectAsStateWithLifecycle()
    val answers by vm.rawAnswers.collectAsStateWithLifecycle()
    val only by vm.rawDayOnly.collectAsStateWithLifecycle()
    val sync by vm.syncDays.collectAsStateWithLifecycle()
    val chosen by vm.rawDay.collectAsStateWithLifecycle()
    val today = LocalDate.now(Stats.zone)
    // All kinds together.
    val data = remember(saved, answers) {
        val out = TripRawLog.days(saved) { Stats.date(it) }.toMutableMap()
        answers.values.flatten().groupBy { Stats.date(it.at) }.forEach { (d, l) ->
            val old = out[d]
            out[d] = TripRawLog.Day((old?.chars ?: 0) + l.sumOf { if (it.changed) it.text?.length ?: 0 else 12 }, (old?.answers ?: 0) + l.size)
        }
        out
    }
    val failed = remember(sync) { SyncDays.failed(sync) }
    val days = (6L downTo 0L).map { today.minusDays(it) }
    val sel = chosen?.takeIf { it in days } ?: days.lastOrNull { it in data } ?: today
    val max = days.maxOf { data[it]?.chars ?: 0 }.coerceAtLeast(1)

    // Bars grow once from the base line, as on the trips page.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    // Tapping the chosen day again shows all days.
    fun open(d: LocalDate) { vm.rawDayOnly.value = !(only && d == chosen); vm.rawDay.value = d }

    SectionLabel(stringResource(R.string.raw_days))
    Card(padding = 12.dp) {
        Row(Modifier.fillMaxWidth().clickable { open(sel) }.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(dayText(sel), size = 12, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val d = data[sel]
            Txt(
                when {
                    d != null -> Fmt.n(d.chars / 1024.0, if (d.chars < 10_240) 1 else 0) + " kB · " +
                        if (d.answers == 1) stringResource(R.string.raw_answer_one) else stringResource(R.string.raw_answers_n, d.answers)
                    sel in failed -> stringResource(R.string.raw_sync_failed)
                    else -> stringResource(R.string.raw_nothing_new)
                },
                size = 12, color = p.muted,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEachIndexed { i, d ->
                val amount = data[d]
                val on = d == sel
                val fail = amount == null && d in failed
                // Never lower than the end mark needs.
                val h by animateFloatAsState(
                    if (shown && amount != null) (70f * amount.chars / max).coerceAtLeast(14f) else 0f,
                    tween(durationMillis = 520, delayMillis = 30 * i, easing = FastOutSlowInEasing), label = "bar",
                )
                val fill by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 450 else 200, easing = FastOutSlowInEasing), label = "fill")
                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { open(d) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(0.7f).height(70.dp), contentAlignment = Alignment.BottomCenter) {
                        if (amount != null) Box(
                            Modifier.fillMaxWidth().height(h.dp)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                .drawBehind {
                                    drawRect(p.border)
                                    val top = size.height * (1 - fill)
                                    drawRect(p.active, Offset(0f, top), Size(size.width, size.height - top))
                                },
                            contentAlignment = Alignment.TopCenter,
                        ) { Box(Modifier.padding(top = 3.dp).size(5.dp).clip(CircleShape).background(lerp(p.muted, p.background, fill))) }
                        else if (fail) Icon(Ic.alert, stringResource(R.string.raw_sync_failed), tint = p.red, modifier = Modifier.padding(bottom = 4.dp).size(22.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    DayMonth(d, if (amount != null) p.active else if (fail) p.text else p.dim, if (amount != null || fail) p.text else p.dim)
                }
            }
        }
    }
    ChipFlow(Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { DayMonth(today, p.active, p.text); Txt(stringResource(R.string.raw_data), size = 12, color = p.muted) }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { DayMonth(today, p.dim, p.dim); Txt(stringResource(R.string.raw_nothing_new), size = 12, color = p.muted) }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.alert, null, tint = p.red, modifier = Modifier.size(14.dp)); Txt(stringResource(R.string.raw_sync_failed), size = 12, color = p.muted)
        }
    }
    Txt(stringResource(R.string.raw_days_note), size = 12, color = p.dim, modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 12.dp))
}

/** "21/12": the day in its own colour, the month always bold. */
@Composable
private fun DayMonth(d: LocalDate, day: Color, month: Color) {
    val dim = P.c.dim
    // Seven of them share the width of the screen: they grow with the system font only as far as they fit.
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = day)) { append(String.format(Locale.ROOT, "%02d", d.dayOfMonth)) }
            withStyle(SpanStyle(color = dim)) { append("/") }
            withStyle(SpanStyle(color = month, fontWeight = FontWeight.Bold)) { append(String.format(Locale.ROOT, "%02d", d.monthValue)) }
        },
        fontSize = (11.5f * minOf(scale, 1.2f) / scale).sp, maxLines = 1, softWrap = false,
    )
}

internal val RawKind.icon: ImageVector get() = when (this) {
    RawKind.STATUS -> Ic.battery; RawKind.TRIPS -> Ic.trips; RawKind.VEHICLES -> Ic.car
    RawKind.MAINTENANCE -> Ic.wrench; RawKind.ALERTS -> Ic.alert; RawKind.COMMANDS -> Ic.remote
}

internal val RawKind.title: Int get() = when (this) {
    RawKind.STATUS -> R.string.cloud_status; RawKind.TRIPS -> R.string.tab_trips; RawKind.VEHICLES -> R.string.cloud_vehicles
    RawKind.MAINTENANCE -> R.string.cloud_maintenance; RawKind.ALERTS -> R.string.cloud_alerts; RawKind.COMMANDS -> R.string.cloud_commands
}

/** Stored answers per kind, on the chosen day or on all days. */
@Composable
internal fun rawCounts(vm: MainViewModel): Map<RawKind, Int> {
    val trips by vm.rawTrips.collectAsStateWithLifecycle()
    val answers by vm.rawAnswers.collectAsStateWithLifecycle()
    val day by vm.rawDay.collectAsStateWithLifecycle()
    val only by vm.rawDayOnly.collectAsStateWithLifecycle()
    return remember(trips, answers, day, only) {
        val d = day.takeIf { only }
        val byDay = TripRawLog.days(trips) { Stats.date(it) }
        answers.mapValues { (_, l) -> if (d == null) l.size else l.count { Stats.date(it.at) == d } } +
            (RawKind.TRIPS to (if (d == null) byDay.values.sumOf { it.answers } else byDay[d]?.answers ?: 0))
    }
}

/** "All" and the chosen day. */
@Composable
private fun DayChips(vm: MainViewModel) {
    val day by vm.rawDay.collectAsStateWithLifecycle()
    val only by vm.rawDayOnly.collectAsStateWithLifecycle()
    day?.let { d ->
        ChipFlow {
            Chip(stringResource(R.string.all), !only) { vm.rawDayOnly.value = false }
            Chip(dayText(d), only) { vm.rawDayOnly.value = true }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** The stored answers of the open kind. */
@Composable
internal fun RawPage(vm: MainViewModel) {
    val kind by vm.rawKind.collectAsStateWithLifecycle()
    if (kind == RawKind.TRIPS) RawTripsPage(vm) else androidx.compose.runtime.key(kind) { RawKindPage(vm, kind) }
}

private const val ROWS = 40

/** One card per day with every fetch; a tap shows the answer and what the app saved from it. */
@Composable
private fun RawKindPage(vm: MainViewModel, kind: RawKind) {
    val p = P.c
    val all by vm.rawAnswers.collectAsStateWithLifecycle()
    val day by vm.rawDay.collectAsStateWithLifecycle()
    val only by vm.rawDayOnly.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val list = all[kind].orEmpty()
    // Newest day and newest answer first; each answer with the one before it, to say what changed.
    val days = remember(list, day, only) {
        list.mapIndexed { i, a -> a to list.getOrNull(i - 1) }.asReversed().groupBy { Stats.date(it.first.at) }.filterKeys { !only || it == day }
    }
    var open by remember { mutableStateOf<Long?>(null) }
    val rows = remember { androidx.compose.runtime.mutableStateMapOf<LocalDate, Int>() }

    DayChips(vm)
    if (days.isEmpty()) Txt(stringResource(R.string.no_data), color = p.muted)
    days.entries.forEachIndexed { index, (d, answers) ->
        // Only the newest day starts open: a day can hold hundreds of answers.
        val shown = rows[d] ?: if (index == 0) ROWS else 0
        Card(padding = 12.dp) {
            Row(Modifier.fillMaxWidth().clickable { rows[d] = if (shown > 0) 0 else ROWS }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt(dayText(d), size = 14, weight = FontWeight.SemiBold)
                    val n = if (answers.size == 1) stringResource(R.string.raw_answer_one) else stringResource(R.string.raw_answers_n, answers.size)
                    Txt(n + " · " + stringResource(R.string.raw_changes_n, answers.count { it.first.changed }), size = 12, color = p.muted, modifier = Modifier.padding(top = 2.dp))
                }
                Icon(if (shown > 0) Ic.down else Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
            }
            if (shown > 0) Spacer(Modifier.height(6.dp))
            answers.take(shown).forEach { (a, before) ->
                val isOpen = open == a.at
                Divider()
                Row(Modifier.fillMaxWidth().clickable { open = if (isOpen) null else a.at }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt(stringResource(if (kind == RawKind.COMMANDS) R.string.raw_sent else R.string.raw_fetched, Fmt.time(a.at)), size = 13)
                    Spacer(Modifier.width(10.dp))
                    Txt(
                        if (a.changed) rawSummary(kind, a, before, s) else stringResource(R.string.raw_nothing_new), size = 13, maxLines = 1,
                        color = if (a.changed) p.text else p.dim, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (a.changed) p.green else p.border))
                    Spacer(Modifier.width(4.dp))
                    Icon(if (isOpen) Ic.down else Ic.chevron, null, tint = p.dim, modifier = Modifier.size(16.dp))
                }
                if (isOpen) {
                    val json = a.json
                    if (json == null) Txt(stringResource(R.string.raw_too_much), size = 12, color = p.muted, modifier = Modifier.padding(bottom = 10.dp))
                    else {
                        RawText(json)
                        SavedLines(savedFrom(kind, json, a.at, s))
                    }
                }
            }
            if (shown in 1 until answers.size) {
                Divider()
                Row(Modifier.fillMaxWidth().clickable { rows[d] = shown + 2 * ROWS }.padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center) {
                    Txt(stringResource(R.string.show_more, answers.size - shown), size = 13, color = p.active)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (days.isNotEmpty()) Txt(stringResource(R.string.raw_note), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp))
}

/** An answer as it came, with a copy button. The copy holds no VIN, account or location. */
@Composable
private fun RawText(json: JsonElement) {
    val p = P.c
    val ctx = LocalContext.current
    val text = remember(json) { pretty(json.toString()) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.surface).padding(10.dp)) {
        Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = p.muted, modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()))
        Spacer(Modifier.width(8.dp))
        Icon(Ic.copy, stringResource(R.string.copy), tint = p.muted, modifier = Modifier.size(22.dp).clickable { copyText(ctx, "answer", pretty(Redact.json(json).toString())) })
    }
}

/** The values the app took from an answer. */
@Composable
private fun SavedLines(lines: List<Pair<Int, String>>) {
    if (lines.isNotEmpty()) {
        Txt(stringResource(R.string.raw_saved), size = 12, color = P.c.dim, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
        lines.forEach { (label, value) -> app.plumen.ui.KeyValueLine(stringResource(label), value, vertical = 4.dp) }
    }
    Spacer(Modifier.height(10.dp))
}

private fun status(json: JsonElement?, at: Long, s: AppSettings): VehicleStatus? =
    json?.let { j -> runCatching { StatusParser.parse(j, at, s.kwhCorrection, s.batteryKwh.takeIf { it > 0 }) }.getOrNull() }

/** "6.4 kWh = 4.77 × 1.343", or only the value when nothing was converted. */
private fun formula(value: Double, factor: Double, digits: Int): String =
    if (factor == 1.0) Fmt.kwh(value, digits) else Fmt.kwh(value, digits) + " = " + Fmt.n(value / factor, 2) + " × " + Fmt.n(factor, 3)

@Composable
private fun rawSummary(kind: RawKind, a: RawAnswer, before: RawAnswer?, s: AppSettings): String {
    val j = a.json ?: return "–"
    return when (kind) {
        RawKind.STATUS -> {
            val now = remember(a, s) { status(j, a.at, s) } ?: return "–"
            val old = remember(before, s) { before?.let { status(it.json, it.at, s) } }
            val level = now.soc ?: now.fuelLevel
            when {
                old != null && now.charging && !old.charging -> stringResource(R.string.raw_charge_started) + " · " + Fmt.pct(level)
                old != null && !now.charging && old.charging -> stringResource(R.string.raw_charge_stopped) + " · " + Fmt.pct(level)
                else -> listOfNotNull(level?.let { stringResource(R.string.raw_level, Fmt.pct(it)) }, now.rangeTotalKm?.let { stringResource(R.string.raw_range, Fmt.km(it)) })
                    .joinToString(" · ").ifEmpty { "–" }
            }
        }
        RawKind.VEHICLES -> vehicleNames(j).joinToString().ifEmpty { "–" }
        RawKind.MAINTENANCE -> listOfNotNull(j.num("mileageBeforeMaintenance")?.let { Fmt.km(it) }, j.num("daysBeforeMaintenance")?.let { daysText(it.toInt()) })
            .joinToString(" · ").ifEmpty { "–" }
        RawKind.ALERTS -> alertTexts(j).let { l -> if (l.isEmpty()) stringResource(R.string.none) else l.size.toString() }
        RawKind.COMMANDS -> {
            val cmd = j.str("command")?.let { c -> Command.entries.firstOrNull { it.name == c } }
            listOfNotNull(cmd?.let { stringResource(it.label) }, stringResource(if (j.bool("accepted") == true) R.string.raw_accepted else R.string.raw_failed)).joinToString(" · ")
        }
        RawKind.TRIPS -> ""
    }
}

private fun vehicleNames(j: JsonElement): List<String> =
    j.obj("_embedded").arr("vehicles").orEmpty().mapNotNull { v -> listOfNotNull(v.str("brand"), v.str("label") ?: v.str("model")).joinToString(" ").ifEmpty { null } }

private fun alertTexts(j: JsonElement): List<String> =
    (j.obj("_embedded").arr("alerts") ?: j as? kotlinx.serialization.json.JsonArray).orEmpty()
        .filter { it.bool("active") != false }.mapNotNull { it.str("message") ?: it.str("label") ?: it.str("description") ?: it.str("type") }

/** Label and value of everything the app keeps from an answer. */
private fun savedFrom(kind: RawKind, j: JsonElement, at: Long, s: AppSettings): List<Pair<Int, String>> = when (kind) {
    RawKind.STATUS -> status(j, at, s)?.let { v ->
        val f = if (v.kwhCorrected) StatusParser.KWH_FACTOR else 1.0
        listOfNotNull(
            v.soc?.let { R.string.battery to Fmt.pct(it) },
            v.energyNowKwh?.let { R.string.energy to formula(it, f, 1) },
            v.energyCapacityKwh?.let { R.string.battery_nominal to formula(it, f, 1) },
            // What the battery really holds, from this answer alone.
            j.let(StatusParser::batteryLoad)?.let { l -> v.soc?.let { app.plumen.domain.ChargeCalc.usable(app.plumen.domain.SocPoint(v.updatedAt ?: at, it, load = l), f) } }
                ?.let { u -> R.string.battery_usable to "${Fmt.kwh(u.kwh)} = ${Fmt.n(u.leftKwh, 1)} ÷ ${Fmt.pct(u.level)}" },
            v.soh?.let { R.string.row_battery_health to Fmt.pct(it) },
            v.fuelLevel?.let { R.string.fuel to Fmt.pct(it) },
            v.rangeTotalKm?.let { R.string.range to Fmt.km(it) },
            v.odometerKm?.let { R.string.row_odometer to Fmt.km(it) },
            v.outsideTemp?.let { R.string.row_outside to Fmt.n(it) + " °C" },
        )
    }.orEmpty()
    RawKind.VEHICLES -> vehicleNames(j).map { R.string.set_vehicle to it }
    RawKind.MAINTENANCE -> listOfNotNull(
        j.num("mileageBeforeMaintenance")?.let { R.string.distance to Fmt.km(it) },
        j.num("daysBeforeMaintenance")?.let { R.string.raw_days_left to Fmt.n(it) },
    )
    RawKind.ALERTS -> alertTexts(j).map { R.string.notif_alert_title to it }
    // A command changes nothing that is saved; the car's next answer does.
    RawKind.COMMANDS, RawKind.TRIPS -> emptyList()
}

/** Every stored answer for each trip, to see whether and when Stellantis delivered a value. */
@Composable
internal fun RawTripsPage(vm: MainViewModel) {
    val p = P.c
    val saved by vm.rawTrips.collectAsStateWithLifecycle()
    val one by vm.rawTrip.collectAsStateWithLifecycle()
    val day by vm.rawDay.collectAsStateWithLifecycle()
    val only by vm.rawDayOnly.collectAsStateWithLifecycle()
    var factor by remember { mutableStateOf(1.0) }
    LaunchedEffect(saved) { factor = vm.repo.tripFactor() }
    val all = remember(saved, factor) { TripRawLog.trips(saved, factor) }
    val filter = day.takeIf { only }
    val shown = if (one != null) all.filter { t -> t.start != null && t.start in one!! } else if (filter == null) all else all.mapNotNull { t -> t.copy(answers = t.answers.filter { Stats.date(it.at) == filter }).takeIf { it.answers.isNotEmpty() } }
    // One open answer at a time, by trip and time.
    var open by remember { mutableStateOf<Pair<Long?, Long>?>(null) }

    Txt(stringResource(R.string.raw_trips_explain), size = 13, color = p.muted)
    Spacer(Modifier.height(12.dp))
    if (one != null) {
        ChipFlow {
            Chip(stringResource(R.string.all), false) { vm.rawTrip.value = null }
            Chip(stringResource(R.string.raw_this_trip), true) { }
        }
        Spacer(Modifier.height(12.dp))
    } else DayChips(vm)
    if (shown.isEmpty()) Txt(stringResource(R.string.no_data), color = p.muted)
    shown.forEach { t ->
        Card(padding = 12.dp) {
            Txt(t.start?.let { dayText(Stats.date(it)) + " · " + Fmt.time(it) } ?: "–", size = 14, weight = FontWeight.SemiBold)
            val value = t.answers.lastOrNull { it.kwh != null || it.fuelL != null }
            Txt(Fmt.km(t.km, 1) + " · " + (value?.let { energyText(it) } ?: stringResource(R.string.raw_none)), size = 12, color = p.muted, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
            t.answers.forEach { a ->
                val key = t.start to a.at
                val isOpen = open == key
                Divider()
                Row(Modifier.fillMaxWidth().clickable { open = if (isOpen) null else key }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Answers can come days later: then the date stands in front of the time.
                    val at = if (t.start != null && Stats.date(a.at) != Stats.date(t.start)) Fmt.dateTime(a.at) else Fmt.time(a.at)
                    Txt(stringResource(R.string.raw_fetched, at), size = 13, modifier = Modifier.weight(1f))
                    if (a.first) { Box(Modifier.size(7.dp).clip(CircleShape).background(p.green)); Spacer(Modifier.width(6.dp)) }
                    Txt(energyText(a)?.let { stringResource(R.string.raw_energy, it) } ?: stringResource(R.string.raw_energy_none), size = 13, color = if (energyText(a) != null) p.text else p.dim)
                }
                if (isOpen) {
                    RawText(a.raw)
                    SavedLines(listOfNotNull(
                        a.raw.num("distance")?.let { R.string.distance to Fmt.km(it, 1) },
                        a.kwh?.let { R.string.energy to formula(it, factor, 1) },
                        a.fuelL?.let { R.string.fuel_used to Fmt.litres(it) },
                    ))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (shown.isNotEmpty()) Txt(stringResource(R.string.raw_trips_note), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp))
}

private fun energyText(a: TripRawLog.Answer): String? =
    listOfNotNull(a.kwh?.let { Fmt.kwh(it) }, a.fuelL?.let { Fmt.litres(it) }).takeIf { it.isNotEmpty() }?.joinToString(" + ")

/** Removing double trips in three steps: backup (automatic), preview, question. */
@Composable
internal fun CleanupSheet(c: CleanupUi, vm: MainViewModel) {
    val p = P.c
    Sheet(stringResource(R.string.dup_title), { vm.closeCleanup() }) {
        Txt(stringResource(R.string.dup_explain), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(16.dp))
        val plan = c.plan
        Step(1, stringResource(R.string.dup_step_backup), done = c.saved != null, current = c.saved == null)
        when {
            c.failed -> StepText(stringResource(R.string.dup_backup_failed), p.red)
            c.saved == null -> Row(Modifier.padding(start = 36.dp, top = 4.dp)) { DotSpinner(20.dp, p.gold) }
            else -> StepText(stringResource(R.string.dup_created, Fmt.dateTime(c.saved.created), c.saved.name), p.muted)
        }
        Spacer(Modifier.height(16.dp))
        Step(2, stringResource(R.string.dup_step_preview), done = false, current = plan != null)
        if (plan != null) {
            Spacer(Modifier.height(8.dp))
            val km = c.trips.sumOf { it.distanceKm }
            SheetCard {
                row { BeforeAfter(stringResource(R.string.tab_trips), Fmt.n(c.trips.size.toDouble()), Fmt.n((c.trips.size - plan.delete.size).toDouble())) }
                row { BeforeAfter(stringResource(distanceName()), Fmt.km(km), Fmt.km(km - plan.delete.sumOf { it.distanceKm })) }
                row { SheetLine(stringResource(R.string.dup_cleaned), Fmt.n(plan.delete.size.toDouble())) }
                row { SheetLine(stringResource(R.string.dup_left), Fmt.n(plan.leftAlone.toDouble())) }
                row { SheetLine(stringResource(R.string.dup_energy), Fmt.n(plan.energy.toDouble())) }
                row { SheetLine(stringResource(R.string.dup_category), Fmt.n(plan.category.toDouble())) }
            }
        }
        Spacer(Modifier.height(16.dp))
        val n = plan?.delete?.size ?: 0
        Step(3, stringResource(R.string.dup_step_confirm), done = false, current = n > 0)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f)) { vm.closeCleanup() }
            PButton(
                if (n == 1) stringResource(R.string.dup_delete_one) else stringResource(R.string.dup_delete, n),
                Modifier.weight(1.4f), selected = n > 0, enabled = n > 0 && !c.busy, busy = plan != null && c.busy,
            ) { vm.confirmCleanup() }
        }
        Txt(stringResource(R.string.dup_backup_note), size = 12, color = p.dim, modifier = Modifier.padding(start = 4.dp, top = 10.dp, end = 4.dp))
    }
}

/** Numbered step: mint with a check when done, active colour now, dim when still to come. */
@Composable
private fun Step(n: Int, text: String, done: Boolean, current: Boolean) {
    val p = P.c
    val c = when { done -> p.green; current -> p.active; else -> p.dim }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).clip(CircleShape).border(1.5.dp, c, CircleShape), contentAlignment = Alignment.Center) {
            if (done) Icon(Ic.check, null, tint = c, modifier = Modifier.size(14.dp)) else Txt(n.toString(), size = 12, color = c, weight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(12.dp))
        Txt(text, size = 15, weight = FontWeight.SemiBold, color = if (done || current) p.text else p.dim)
    }
}

@Composable
private fun StepText(text: String, color: Color) = Txt(text, size = 12, color = color, modifier = Modifier.padding(start = 36.dp, top = 2.dp))

@Composable
private fun BeforeAfter(label: String, before: String, after: String) {
    val p = P.c
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(label, size = 14, color = p.muted, modifier = Modifier.weight(1f))
        Txt(before, size = 14, color = p.dim)
        Txt("  →  ", size = 14, color = p.dim)
        Txt(after, size = 14, weight = FontWeight.Bold)
    }
}
