package app.plumen.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.ui.graphics.Color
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
import app.plumen.domain.Stats
import app.plumen.domain.SyncDays
import app.plumen.domain.TripRawLog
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
internal fun RawDays(vm: MainViewModel, openTrips: () -> Unit) {
    val p = P.c
    val saved by vm.rawTrips.collectAsStateWithLifecycle()
    val sync by vm.syncDays.collectAsStateWithLifecycle()
    val chosen by vm.rawDay.collectAsStateWithLifecycle()
    val today = LocalDate.now(Stats.zone)
    val data = remember(saved) { TripRawLog.days(saved) { Stats.date(it) } }
    val failed = remember(sync) { SyncDays.failed(sync) }
    val days = (6L downTo 0L).map { today.minusDays(it) }
    val sel = chosen?.takeIf { it in days } ?: days.lastOrNull { it in data } ?: today
    val max = days.maxOf { data[it]?.chars ?: 0 }.coerceAtLeast(1)

    fun open(d: LocalDate) { vm.rawDay.value = d; if (d in data) { vm.rawDayOnly.value = true; openTrips() } }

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
            days.forEach { d ->
                val amount = data[d]
                val on = d == sel
                val fail = amount == null && d in failed
                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { open(d) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(0.7f).height(70.dp), contentAlignment = Alignment.BottomCenter) {
                        if (amount != null) Box(
                            // Never lower than the end mark needs.
                            Modifier.fillMaxWidth().height((70f * amount.chars / max).coerceAtLeast(14f).dp)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                .background(if (on) p.active else p.border),
                            contentAlignment = Alignment.TopCenter,
                        ) { Box(Modifier.padding(top = 3.dp).size(5.dp).clip(CircleShape).background(if (on) p.background else p.muted)) }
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
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = day)) { append(String.format(Locale.ROOT, "%02d", d.dayOfMonth)) }
            withStyle(SpanStyle(color = dim)) { append("/") }
            withStyle(SpanStyle(color = month, fontWeight = FontWeight.Bold)) { append(String.format(Locale.ROOT, "%02d", d.monthValue)) }
        },
        fontSize = 11.5.sp, maxLines = 1, softWrap = false,
    )
}

/** Every stored answer for each trip, to see whether and when Stellantis delivered a value. */
@Composable
internal fun RawTripsPage(vm: MainViewModel) {
    val p = P.c
    val ctx = LocalContext.current
    val saved by vm.rawTrips.collectAsStateWithLifecycle()
    val day by vm.rawDay.collectAsStateWithLifecycle()
    val only by vm.rawDayOnly.collectAsStateWithLifecycle()
    var factor by remember { mutableStateOf(1.0) }
    LaunchedEffect(saved) { factor = vm.repo.tripFactor() }
    val all = remember(saved, factor) { TripRawLog.trips(saved, factor) }
    val filter = day.takeIf { only }
    val shown = if (filter == null) all else all.mapNotNull { t -> t.copy(answers = t.answers.filter { Stats.date(it.at) == filter }).takeIf { it.answers.isNotEmpty() } }
    // One open answer at a time, by trip and time.
    var open by remember { mutableStateOf<Pair<Long?, Long>?>(null) }

    Txt(stringResource(R.string.raw_trips_explain), size = 13, color = p.muted)
    Spacer(Modifier.height(12.dp))
    day?.let { d ->
        ChipFlow {
            Chip(stringResource(R.string.all), !only) { vm.rawDayOnly.value = false }
            Chip(dayText(d), only) { vm.rawDayOnly.value = true }
        }
        Spacer(Modifier.height(12.dp))
    }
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
                    val text = remember(a) { pretty(a.raw.toString()) }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.surface).padding(10.dp)) {
                        Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = p.muted, modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()))
                        Spacer(Modifier.width(8.dp))
                        Icon(Ic.copy, stringResource(R.string.copy), tint = p.muted, modifier = Modifier.size(22.dp).clickable { copyText(ctx, "trip", text) })
                    }
                    Spacer(Modifier.height(10.dp))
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
                row { BeforeAfter(stringResource(R.string.kilometres), Fmt.km(km), Fmt.km(km - plan.delete.sumOf { it.distanceKm })) }
                row { SheetLine(stringResource(R.string.dup_cleaned), Fmt.n(plan.delete.size.toDouble())) }
                row { SheetLine(stringResource(R.string.dup_left), Fmt.n(plan.leftAlone.toDouble())) }
                row { SheetLine(stringResource(R.string.dup_energy), Fmt.n(plan.energy.toDouble())) }
                row { SheetLine(stringResource(R.string.dup_category), Fmt.n(plan.category.toDouble())) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Step(3, stringResource(R.string.dup_step_confirm), done = false, current = false)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f)) { vm.closeCleanup() }
            val n = plan?.delete?.size ?: 0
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
