package app.plumen.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.plumen.R
import app.plumen.data.Currency
import app.plumen.data.Units
import app.plumen.db.Trip
import app.plumen.domain.Powertrain
import app.plumen.domain.ServiceEntry
import app.plumen.domain.ServiceLog
import app.plumen.domain.ServiceReset
import app.plumen.domain.ServiceWork
import app.plumen.domain.Stats
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Segmented
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.Txt
import app.plumen.ui.Unfold
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

private val ServiceWork.icon: ImageVector get() = when (this) {
    ServiceWork.REGULAR -> Ic.wrench
    ServiceWork.BRAKES -> Ic.brakeDisc
    ServiceWork.TYRES -> Ic.tyre
    ServiceWork.BATTERY_12V -> Ic.battery12v
    ServiceWork.AIR_CON -> Ic.snowflake
    ServiceWork.INSPECTION -> Ic.inspection
    ServiceWork.BRAKE_FLUID -> Ic.brakeFluid
    ServiceWork.OIL -> Ic.oil
    ServiceWork.OTHER -> Ic.dots
}

/** How many entries the Service sheet itself shows. */
private const val SHOWN = 2

/** The part "Service log" of the Service sheet, with the question after the car's counter was set back. */
@Composable
internal fun ServiceLogPart(
    log: List<ServiceEntry>, reset: ServiceReset.Found?, drive: Powertrain?, odometer: Double?, trips: List<Trip>,
    onSave: (ServiceEntry) -> Unit, onDelete: (String) -> Unit, onAnswered: () -> Unit,
) {
    val p = P.c
    var editing by remember { mutableStateOf<ServiceEntry?>(null) }
    var all by remember { mutableStateOf(false) }
    // The question belongs to the entry opened from it.
    var fromReset by remember { mutableStateOf(false) }
    fun new() = ServiceEntry(UUID.randomUUID().toString(), LocalDate.now(Stats.zone).toString())

    ServiceReset.open(reset, log)?.let { found ->
        Spacer(Modifier.height(12.dp))
        ResetCard(onAdd = { fromReset = true; editing = new().copy(date = found.date, km = found.km, work = listOf(ServiceWork.REGULAR.name)) }, onNotNow = onAnswered)
    }
    Spacer(Modifier.height(16.dp))
    SectionLabel(stringResource(R.string.svc_log))
    if (log.isEmpty()) Txt(stringResource(R.string.svc_empty), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
    else SheetCard { log.take(SHOWN).forEach { e -> row { EntryRow(e, log) { editing = e } } } }
    if (log.size > SHOWN) Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { all = true }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(stringResource(R.string.svc_all, log.size), color = p.muted, modifier = Modifier.weight(1f))
        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
    } else Spacer(Modifier.height(10.dp))
    PButton(stringResource(R.string.svc_add), Modifier.fillMaxWidth(), icon = Ic.plus) { fromReset = false; editing = new() }

    if (all) Sheet(stringResource(R.string.svc_log), { all = false }) {
        SheetCard { log.forEach { e -> row { EntryRow(e, log) { editing = e } } } }
    }
    editing?.let { e ->
        ServiceEntrySheet(
            e, isNew = log.none { it.id == e.id }, drive, odometer, trips, onDismiss = { editing = null },
            onSave = { onSave(it); if (fromReset) onAnswered(); editing = null },
            onDelete = { onDelete(e.id); editing = null },
        )
    }
}

/** What P.Lumen noticed, with the two answers. */
@Composable
private fun ResetCard(onAdd: () -> Unit, onNotNow: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.active.copy(alpha = 0.16f)).border(1.5.dp, p.active, shape).padding(14.dp)) {
        Row {
            Icon(Ic.spark, null, tint = p.active, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Txt(stringResource(R.string.svc_reset))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.svc_reset_add), Modifier.weight(1f), main = true, onClick = onAdd)
            PButton(stringResource(R.string.not_now), Modifier.weight(1f), onClick = onNotNow)
        }
    }
}

/** "Brakes, Tyres", from three on "Brakes, Tyres +1". */
@Composable
internal fun workNames(e: ServiceEntry): String {
    val names = e.works.map { stringResource(it.label) }
    return when {
        names.isEmpty() -> stringResource(ServiceWork.OTHER.label)
        names.size <= 2 -> names.joinToString(", ")
        else -> names.take(2).joinToString(", ") + " +" + (names.size - 2)
    }
}

/** With cents only when there are some. */
private fun costText(e: ServiceEntry): String? = e.cost?.let { Fmt.money(it, if (it % 1.0 == 0.0) 0 else 2, e.money ?: Units.currency) }

@Composable
private fun EntryRow(e: ServiceEntry, all: List<ServiceEntry>, onClick: () -> Unit) {
    val p = P.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon((e.works.firstOrNull() ?: ServiceWork.OTHER).icon, null, tint = p.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(workNames(e), size = 15)
            Txt(listOfNotNull(e.day?.let { Fmt.fullDay(it) }, e.km?.let { Fmt.km(it) }).joinToString(" · "), size = 12, color = p.muted)
            val open = remember(e, all) { ServiceLog.open(e, all) }
            val due = e.due
            if (due != null && open.isNotEmpty()) Txt(
                stringResource(R.string.svc_due, open.map { stringResource(it.label) }.joinToString(", "), Fmt.monthYear(due)), size = 12, color = p.active,
            )
        }
        costText(e)?.let { Spacer(Modifier.width(8.dp)); Txt(it, size = 14, weight = FontWeight.Medium, maxLines = 1) }
        Spacer(Modifier.width(6.dp))
        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
    }
}

/** Adds or changes one entry. */
@Composable
internal fun ServiceEntrySheet(
    start: ServiceEntry, isNew: Boolean, drive: Powertrain?, odometer: Double?, trips: List<Trip>,
    onDismiss: () -> Unit, onSave: (ServiceEntry) -> Unit, onDelete: () -> Unit,
) {
    val p = P.c
    val today = remember { LocalDate.now(Stats.zone) }
    val currency = remember { start.money.takeIf { start.cost != null } ?: Units.currency }
    fun suggested(d: LocalDate) = if (isNew) ServiceLog.mileageOn(d, today, odometer, trips) else null
    var day by remember { mutableStateOf(start.day ?: today) }
    // Exact kilometres behind the text: a mileage nobody typed is not rounded by showing it.
    var km by remember { mutableStateOf(if (start.km != null) ServiceLog.Mileage(start.km, false) else suggested(day)) }
    var typed by remember { mutableStateOf(false) }
    fun shown(m: ServiceLog.Mileage?) = m?.let { Math.round(Units.dist(it.km)).toString() }.orEmpty()
    var kmText by remember { mutableStateOf(shown(km)) }
    var work by remember { mutableStateOf(start.work.toSet()) }
    var workshop by remember { mutableStateOf(start.workshop) }
    val costStart = remember { start.cost?.let { Fmt.plain(it) }.orEmpty() }
    var cost by remember { mutableStateOf(costStart) }
    var note by remember { mutableStateOf(start.note) }
    var remind by remember { mutableStateOf(start.remindYears) }
    var details by remember { mutableStateOf(!isNew) }
    var picking by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    val amount = if (cost == costStart) start.cost else ServiceLog.amount(cost)
    val changed = day != (start.day ?: today) || typed || work != start.work.toSet() || workshop != start.workshop || cost != costStart || note != start.note || remind != start.remindYears
    val ready = work.isNotEmpty() && (cost.isBlank() || amount != null)

    Sheet(stringResource(if (isNew) R.string.svc_add else R.string.svc_edit), onDismiss, mayClose = { if (changed) leaving = true; !changed }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EntryLine(stringResource(R.string.svc_date), Ic.calendar, onClick = { picking = true }) { Txt(Fmt.fullDay(day), size = 15, weight = FontWeight.SemiBold) }
            EntryField(
                stringResource(R.string.svc_km), kmText, { t -> kmText = t.filter(Char::isDigit).take(7); typed = true; km = kmText.toDoubleOrNull()?.let { ServiceLog.Mileage(it / Units.distance.per, false) } },
                Ic.road, shown = km?.let { Fmt.approx(it.about, Fmt.km(it.km)) }, keyboard = KeyboardType.Number,
            )
        }
        Spacer(Modifier.height(14.dp))
        Txt(stringResource(R.string.svc_what), size = 15, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        WorkGrid(work, drive) { w -> work = if (w.name in work) work - w.name else work + w.name }
        Spacer(Modifier.height(if (details) 12.dp else 4.dp))
        if (isNew) DetailsLine(details) { details = !details }
        Unfold(details) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EntryField(stringResource(R.string.svc_workshop), workshop, { workshop = it.take(80) })
                EntryField(
                    stringResource(R.string.cost), cost, { t -> cost = t.filter { it.isDigit() || it == ',' || it == '.' }.take(10) }, keyboard = KeyboardType.Decimal,
                    shown = amount?.let { Fmt.money(it, if (it % 1.0 == 0.0) 0 else 2, currency) }, unit = currency.symbol,
                )
                EntryField(stringResource(R.string.svc_note), note, { note = it.take(500) }, lines = 4)
            }
            Spacer(Modifier.height(14.dp))
            Txt(stringResource(R.string.svc_remind), size = 15, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
            Segmented(
                ServiceLog.YEARS.map { n -> n to if (n == 0) stringResource(R.string.svc_off) else if (n == 1) stringResource(R.string.svc_year) else stringResource(R.string.svc_years, n) },
                remind,
            ) { remind = it }
            Txt(stringResource(R.string.svc_remind_hint), size = 12, color = p.muted, modifier = Modifier.padding(start = 4.dp, top = 6.dp, end = 4.dp))
            Spacer(Modifier.height(12.dp))
        }
        PButton(stringResource(R.string.save), Modifier.fillMaxWidth(), main = true, enabled = ready) {
            onSave(start.copy(
                date = day.toString(), km = km?.km, work = work.toList(), workshop = workshop.trim(), cost = amount, currency = if (amount != null) currency.name else null, note = note.trim(),
                remindYears = remind,
            ))
        }
        if (!isNew) Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { deleting = true }, contentAlignment = Alignment.Center) {
            Txt(stringResource(R.string.svc_delete), color = p.red, weight = FontWeight.SemiBold)
        }
    }
    if (picking) PastDayDialog(day, today, { picking = false }) { d ->
        picking = false; day = d
        // Never over what was typed or saved.
        if (isNew && !typed) { km = suggested(d); kmText = shown(km) }
    }
    if (leaving) AskCard(stringResource(R.string.svc_discard_ask), stringResource(R.string.svc_keep), stringResource(R.string.svc_discard), { leaving = false }) { leaving = false; onDismiss() }
    if (deleting) AskCard(stringResource(R.string.svc_delete_ask), stringResource(R.string.cancel), stringResource(R.string.place_delete), { deleting = false }) { deleting = false; onDelete() }
}

/** What was done, two in a row; an oil change only for cars with an engine. */
@Composable
private fun WorkGrid(chosen: Set<String>, drive: Powertrain?, onTap: (ServiceWork) -> Unit) {
    val p = P.c
    val engine = drive != null && drive != Powertrain.ELECTRIC
    val offered = ServiceWork.entries.filter { it != ServiceWork.OIL || engine || it.name in chosen }
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        offered.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { w ->
                    val on = w.name in chosen
                    Row(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(shape).background(if (on) p.active.copy(alpha = 0.16f) else p.card)
                            .border(1.5.dp, if (on) p.active else p.border, shape).toggleable(on, role = Role.Checkbox) { onTap(w) }.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(w.icon, null, tint = if (on) p.active else p.muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Txt(stringResource(w.label))
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DetailsLine(open: Boolean, onClick: () -> Unit) {
    val p = P.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(stringResource(R.string.svc_details), color = p.muted, modifier = Modifier.weight(1f))
        Icon(Ic.down, null, tint = p.dim, modifier = Modifier.size(18.dp).rotate(if (open) 180f else 0f))
    }
}

/** Framed line with its name on the left and the value on the right. */
@Composable
private fun EntryLine(label: String, icon: ImageVector? = null, active: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit, value: @Composable () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).border(1.5.dp, if (active) p.active else p.border, shape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = p.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)) }
        Txt(label, size = 13, color = p.muted, maxLines = 1)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { value() }
    }
}

/** An [EntryLine] to type into. [shown]: the value as it reads while nobody types; [unit] stands behind it meanwhile. */
@Composable
private fun EntryField(
    label: String, value: String, onChange: (String) -> Unit, icon: ImageVector? = null, shown: String? = null, unit: String? = null,
    keyboard: KeyboardType = KeyboardType.Text, lines: Int = 1,
) {
    val p = P.c
    val focus = remember { FocusRequester() }
    var typing by remember { mutableStateOf(false) }
    // Only after a touch: an opening sheet would give the focus to its first field, and the keyboard would cover the choices.
    var touched by remember { mutableStateOf(false) }
    val touch = Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touched = true } } }
    EntryLine(label, icon, typing, touch, onClick = { touched = true; focus.requestFocus() }) {
        val covered = shown != null && !typing
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value, onChange,
                Modifier.weight(1f).focusProperties { canFocus = touched }.focusRequester(focus).onFocusChanged { typing = it.isFocused }.alpha(if (covered) 0f else 1f).semantics { contentDescription = label },
                textStyle = TextStyle(color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End),
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, capitalization = if (keyboard == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
                singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(p.active),
            )
            if (unit != null && typing) Txt(" $unit", size = 15, color = p.muted)
        }
        if (covered) Txt(shown.orEmpty(), size = 15, weight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A calendar without the days to come. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PastDayDialog(day: LocalDate, today: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val p = P.c
    fun utc(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = utc(day), yearRange = 2000..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= utc(today)
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    val colors = DatePickerDefaults.colors(
        containerColor = p.card, titleContentColor = p.muted, headlineContentColor = p.text, weekdayContentColor = p.muted, subheadContentColor = p.muted, navigationContentColor = p.text,
        yearContentColor = p.text, currentYearContentColor = p.active, selectedYearContentColor = p.text, selectedYearContainerColor = p.active.copy(alpha = 0.3f),
        dayContentColor = p.text, disabledDayContentColor = p.dim.copy(alpha = 0.5f), selectedDayContentColor = p.text, selectedDayContainerColor = p.active.copy(alpha = 0.3f),
        todayContentColor = p.active, todayDateBorderColor = p.active, dividerColor = p.border,
    )
    DatePickerDialog(
        onDismiss, colors = colors,
        confirmButton = {
            Row(Modifier.padding(end = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton(stringResource(R.string.cancel), onClick = onDismiss)
                val picked = state.selectedDateMillis
                PButton(stringResource(R.string.done), main = true, enabled = picked != null) { if (picked != null) onPick(Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate()) }
            }
        },
    ) { DatePicker(state, title = { Spacer(Modifier.height(16.dp)) }, showModeToggle = false, colors = colors) }
}

/** A short question before something is lost, or much is changed. */
@Composable
internal fun AskCard(question: String, stay: String, go: String, onStay: () -> Unit, accent: Color? = P.c.red, onGo: () -> Unit) = Dialog(onStay) {
    val p = P.c
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border, shape).verticalScroll(rememberScrollState()).padding(18.dp)) {
        Txt(question, size = 18, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stay, Modifier.weight(1f), onClick = onStay)
            PButton(go, Modifier.weight(1f), accent = accent, onClick = onGo)
        }
    }
}
