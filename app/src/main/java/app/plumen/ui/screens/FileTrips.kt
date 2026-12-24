package app.plumen.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.db.Trip
import app.plumen.domain.Powertrain
import app.plumen.domain.Stats
import app.plumen.domain.TripFile
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.DotSpinner
import app.plumen.ui.FileUi
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.RemoveButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt

/** One file whose trips were added: when, and how many of them are still there. */
internal data class AddedFile(val id: Long, val trips: Int)

/** Where older trips come from: the server, or a file of the brand's app. */
@Composable
internal fun TripSources(vm: MainViewModel) {
    val busy by vm.refreshing.collectAsStateWithLifecycle()
    val trips by vm.trips.collectAsStateWithLifecycle()
    val state by vm.tripFile.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    var remove by remember { mutableStateOf<AddedFile?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.readTripFile(uri) }
    // Phones name the type of a CSV file in many ways, so all files can be picked; the content decides.
    fun choose() = pick.launch(arrayOf("*/*"))
    val files = remember(trips) { trips.filter { it.source == TripFile.SOURCE && it.fileId != null }.groupBy { it.fileId!! }.map { (id, t) -> AddedFile(id, t.size) }.sortedByDescending { it.id } }
    SectionLabel(stringResource(R.string.tab_trips))
    TripSourcesCard(files, onImport = { if (!busy) vm.importTrips() }, onFile = ::choose, onRemove = { remove = it })
    state?.let { s -> TripFileSheet(s, status?.powertrain, onAdd = vm::addTripFile, onOther = { vm.closeTripFile(); choose() }, onDismiss = vm::closeTripFile) }
    remove?.let { f ->
        Sheet(stringResource(R.string.file_remove_ask), { remove = null }) { RemoveFile(f, { remove = null }) { remove = null; vm.removeTripFile(f.id) } }
    }
}

@Composable
internal fun TripSourcesCard(files: List<AddedFile>, onImport: () -> Unit, onFile: () -> Unit, onRemove: (AddedFile) -> Unit) = Card(padding = 8.dp) {
    ListRow(Ic.cloud, stringResource(R.string.import_history), sub = stringResource(R.string.import_history_sub), onClick = onImport)
    Divider()
    ListRow(Ic.doc, stringResource(R.string.file_add), sub = stringResource(R.string.file_add_sub), onClick = onFile)
    files.forEach { f ->
        Divider()
        ListRow(
            Ic.trash, stringResource(R.string.file_remove), sub = stringResource(R.string.file_added_on, tripsText(f.trips), Fmt.date(Stats.date(f.id))),
            chevron = false, titleColor = P.c.red,
        ) { onRemove(f) }
    }
}

@Composable
internal fun ColumnScope.RemoveFile(f: AddedFile, onCancel: () -> Unit, onRemove: () -> Unit) {
    Txt(stringResource(R.string.file_remove_text, tripsText(f.trips)), size = 14, color = P.c.muted, modifier = Modifier.padding(horizontal = 4.dp))
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PButton(stringResource(R.string.cancel), Modifier.weight(1f), onClick = onCancel)
        RemoveButton(stringResource(R.string.remove), Modifier.weight(1f), onClick = onRemove)
    }
}

@Composable
internal fun TripFileSheet(s: FileUi, drive: Powertrain?, onAdd: () -> Unit, onOther: () -> Unit, onDismiss: () -> Unit) =
    Sheet(stringResource(R.string.file_title), onDismiss) { TripFileContent(s, drive, onAdd, onOther, onDismiss) }

@Composable
internal fun ColumnScope.TripFileContent(s: FileUi, drive: Powertrain?, onAdd: () -> Unit, onOther: () -> Unit, onDismiss: () -> Unit) {
    val p = P.c
    when (s) {
        FileUi.Reading, FileUi.Server -> Row(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            DotSpinner(20.dp, p.gold)
            Spacer(Modifier.width(12.dp))
            Txt(stringResource(if (s == FileUi.Server) R.string.file_server else R.string.file_reading), size = 14, color = p.muted)
        }
        is FileUi.Bad -> {
            Row(Modifier.fillMaxWidth().border(1.5.dp, p.red, RoundedCornerShape(12.dp)).padding(12.dp)) {
                Icon(Ic.alert, null, tint = p.red, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Txt(stringResource(s.text), size = 14, color = p.red, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            PButton(stringResource(R.string.file_other), Modifier.fillMaxWidth(), main = true, onClick = onOther)
        }
        is FileUi.Ready -> {
            val plan = s.plan; val n = plan.fresh.size
            Txt(stringResource(R.string.file_span, Fmt.date(Stats.date(plan.from)), Fmt.date(Stats.date(plan.to))), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Count(n, stringResource(R.string.file_new), n > 0)
                Count(plan.saved, stringResource(R.string.file_saved))
                Count(plan.zero, stringResource(R.string.file_zero))
            }
            note(plan.fresh, drive)?.let { InfoLine(stringResource(it), Modifier.padding(top = 12.dp)) }
            Spacer(Modifier.height(14.dp))
            if (n > 0) {
                PButton(if (n == 1) stringResource(R.string.file_add_one) else stringResource(R.string.file_add_n, n), Modifier.fillMaxWidth(), main = true, busy = s.saving, onClick = onAdd)
                Spacer(Modifier.height(8.dp))
            }
            PButton(stringResource(if (n > 0) R.string.cancel else R.string.close), Modifier.fillMaxWidth(), enabled = !s.saving, onClick = onDismiss)
        }
    }
}

/** What the new trips lack, or that there are none. */
private fun note(fresh: List<Trip>, drive: Powertrain?): Int? = when {
    fresh.isEmpty() -> R.string.file_nothing
    drive == Powertrain.COMBUSTION -> null
    fresh.none { it.fuelL != null } -> R.string.file_no_use
    else -> R.string.file_no_electric
}

@Composable
private fun RowScope.Count(n: Int, label: String, strong: Boolean = false) {
    val p = P.c
    Column(
        Modifier.weight(1f).fillMaxHeight().border(if (strong) 1.5.dp else 1.dp, if (strong) p.active else p.border, RoundedCornerShape(12.dp)).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt(Fmt.n(n.toDouble()), size = 20, weight = FontWeight.SemiBold)
        Txt(label, size = 12, color = p.muted, align = TextAlign.Center)
    }
}

/** A small explanation with the info icon at its first line. */
@Composable
internal fun InfoLine(text: String, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
    Icon(Ic.info, null, tint = P.c.muted, modifier = Modifier.padding(top = 1.dp).size(16.dp))
    Spacer(Modifier.width(8.dp))
    Txt(text, size = 13, color = P.c.muted, modifier = Modifier.weight(1f))
}

/** Below energy and cost of a period with trips from a file; nothing when there are none. */
@Composable
internal fun WithoutUse(n: Int) {
    if (n > 0) InfoLine(if (n == 1) stringResource(R.string.no_use_one) else stringResource(R.string.no_use_n, n), Modifier.padding(top = 14.dp))
}
