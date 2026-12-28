package app.plumen.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.db.TripCategory
import app.plumen.domain.MyPlace
import app.plumen.domain.Pricing
import app.plumen.domain.TripGroup
import app.plumen.export.ExportSpan
import app.plumen.export.Exporter
import app.plumen.export.TripAddresses
import app.plumen.export.TripsPdf
import app.plumen.export.TripsReport
import app.plumen.ui.Chip
import app.plumen.ui.ChipFlow
import app.plumen.ui.Divider
import app.plumen.ui.Ic
import app.plumen.ui.LevelBar
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Places
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.ToggleRow
import app.plumen.ui.Txt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where an export with addresses stands. */
internal sealed interface ExportState {
    data object Idle : ExportState
    /** Without addresses to look up: only the file is being made. */
    data object Making : ExportState
    data class Looking(val n: Int, val of: Int) : ExportState
    /** The file could not be made or handed on. */
    data object Failed : ExportState
    data class Done(val added: Int, val missing: Int, val stopped: Boolean, val broken: Boolean) : ExportState
}

/** Which trips are shown, and an export of exactly these. */
@Composable
internal fun FilterSheet(filter: TripCategory?, groups: List<TripGroup>, context: TripsContext, places: List<MyPlace>, car: String, onFilter: (TripCategory?) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var span by rememberSaveable { mutableStateOf(ExportSpan.MONTH) }
    // Off each time the sheet opens: whoever hands the file on decides anew.
    var withAddresses by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf<ExportState>(ExportState.Idle) }
    var stop by remember { mutableStateOf(false) }
    val out = remember(groups, span, context) { span.pick(groups, context.today) }

    fun export(pdf: Boolean) = scope.launch {
        stop = false
        state = ExportState.Making
        val addresses = if (withAddresses) withContext(Dispatchers.IO) { TripAddresses(out, places, context::unsure) { Places.saved(ctx, it.lat, it.lon) } } else null
        addresses?.lookUp({ stop }, { n -> state = ExportState.Looking(n, addresses.toAsk) }) { Places.ask(ctx, it.lat, it.lon) }
        state = ExportState.Making
        state = try {
            val f = withContext(Dispatchers.IO) { make(ctx, pdf, out, context, span, filter, car, addresses) }
            Exporter.share(ctx, f, if (pdf) "application/pdf" else "text/csv")
            if (addresses == null) ExportState.Idle else ExportState.Done(addresses.added, addresses.missing, stop, addresses.broken)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { ExportState.Failed }
    }

    Sheet(stringResource(R.string.filter_export), onDismiss) {
        ExportOptions(
            filter, onFilter, span, { span = it; state = ExportState.Idle }, withAddresses, { withAddresses = it; state = ExportState.Idle },
            out.size, state, onExport = { export(it) }, onStop = { stop = true },
        )
    }
}

private fun make(ctx: Context, pdf: Boolean, out: List<TripGroup>, context: TripsContext, span: ExportSpan, filter: TripCategory?, car: String, addresses: TripAddresses?): java.io.File {
    val names = addresses?.let { it::of }
    if (!pdf) return Exporter.file(ctx, "trips.csv").apply { writeText(Exporter.csv(out, names)) }
    val report = TripsReport(out, context.charges, span, context.today, filter, Pricing.typical(context.settings), context.settings.fuelPrice)
    return Exporter.file(ctx, "trips.pdf").apply { outputStream().use { TripsPdf(ctx, report, car, System.currentTimeMillis() / 1000, names).write(it) } }
}

@Composable
internal fun ExportOptions(
    filter: TripCategory?, onFilter: (TripCategory?) -> Unit, span: ExportSpan, onSpan: (ExportSpan) -> Unit,
    addresses: Boolean, onAddresses: (Boolean) -> Unit, count: Int, state: ExportState, onExport: (pdf: Boolean) -> Unit, onStop: () -> Unit,
) = Column {
    val p = P.c
    val busy = state is ExportState.Looking || state == ExportState.Making
    SectionLabel(stringResource(R.string.show))
    ChipFlow {
        Chip(stringResource(R.string.all), filter == null) { if (!busy) onFilter(null) }
        TripCategory.entries.forEach { c -> Chip(categoryLabel(c), filter == c, dot = categoryColor(c)) { if (!busy) onFilter(c) } }
    }
    Spacer(Modifier.height(14.dp))
    SectionLabel(stringResource(R.string.export_shown))
    ChipFlow {
        listOf(ExportSpan.MONTH to R.string.this_month, ExportSpan.LAST_MONTH to R.string.last_month, ExportSpan.YEAR to R.string.this_year, ExportSpan.ALL to R.string.all)
            .forEach { (s, t) -> Chip(stringResource(t), span == s) { if (!busy) onSpan(s) } }
    }
    Spacer(Modifier.height(10.dp))
    Divider()
    ToggleRow(stringResource(R.string.export_addresses), stringResource(R.string.export_addresses_sub), addresses) { if (!busy) onAddresses(it) }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PButton("PDF", Modifier.weight(1f), icon = Ic.download, main = true, enabled = count > 0 && !busy) { onExport(true) }
        PButton("CSV", Modifier.weight(1f), icon = Ic.download, main = true, enabled = count > 0 && !busy) { onExport(false) }
    }
    Spacer(Modifier.height(8.dp))
    when (state) {
        is ExportState.Looking -> {
            Txt(stringResource(R.string.export_looking, state.n, state.of), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
            LevelBar(state.n / state.of.toFloat(), p.active)
            Spacer(Modifier.height(10.dp))
            PButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onStop)
        }
        ExportState.Failed -> Txt(stringResource(R.string.export_failed), size = 13, color = p.red, modifier = Modifier.padding(horizontal = 4.dp))
        is ExportState.Done -> Txt(doneText(state), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        else -> Txt(tripsText(count), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun doneText(d: ExportState.Done): String = listOfNotNull(
    when {
        d.broken -> stringResource(R.string.export_unreachable)
        d.stopped && d.missing > 0 -> stringResource(R.string.export_stopped)
        else -> null
    },
    if (d.added == 1) stringResource(R.string.export_added_one) else if (d.added > 1) stringResource(R.string.export_added, d.added) else null,
    if (d.missing == 0) stringResource(R.string.export_complete).takeIf { d.added == 0 }
    else if (d.missing == 1) stringResource(R.string.export_missing_one) else stringResource(R.string.export_missing, d.missing),
).joinToString(" ")
