package app.plumen.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.domain.MyPlace
import app.plumen.domain.PlaceKind
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.Field
import app.plumen.ui.Found
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Places
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/** Settings › Navigation and map › My places: Home and Work (fixed), own places, and "Add place". */
@Composable
internal fun PlacesList(vm: MainViewModel) {
    val p = P.c
    val places = listOfNotNull(app.plumen.domain.MyPlace("home", app.plumen.domain.PlaceKind.HOME, address = app.plumen.tmpL("1 Sample Street", "Musterstraße 1"), lat = app.plumen.domain.DemoData.HOME_LAT, lon = app.plumen.domain.DemoData.HOME_LON),
        app.plumen.domain.MyPlace("work", app.plumen.domain.PlaceKind.WORK, address = app.plumen.tmpL("5 Example Way", "Beispielweg 5"), lat = app.plumen.domain.DemoData.WORK_LAT, lon = app.plumen.domain.DemoData.WORK_LON).takeIf { app.plumen.tmpPage != "weg2" })
    // The place being edited; a new own place has an id that is not saved yet.
    var editing by remember { mutableStateOf<MyPlace?>(null) }
    fun fixed(kind: PlaceKind) = places.firstOrNull { it.kind == kind }
    Card(padding = 8.dp) {
        listOf(PlaceKind.HOME, PlaceKind.WORK).forEach { k ->
            val pl = fixed(k)
            ListRow(
                placeIcon(k), stringResource(if (k == PlaceKind.HOME) R.string.place_home else R.string.place_work),
                sub = pl?.address?.ifBlank { null },
                value = if (pl == null) stringResource(R.string.place_not_set) else null, valueColor = p.dim,
            ) { editing = pl ?: MyPlace(k.name.lowercase(), k, lat = Double.NaN, lon = Double.NaN) }
            Divider()
        }
        places.filter { it.kind == PlaceKind.CUSTOM }.forEach { pl ->
            ListRow(Ic.pin, pl.name, sub = pl.address.ifBlank { null }) { editing = pl }
            Divider()
        }
        ListRow(Ic.plus, stringResource(R.string.place_add), chevron = false, titleColor = p.active) {
            editing = MyPlace(UUID.randomUUID().toString(), PlaceKind.CUSTOM, lat = Double.NaN, lon = Double.NaN)
        }
        Divider()
        val ready = app.plumen.tmpPage != "weg2"
        var tax by remember { mutableStateOf(ready) }
        app.plumen.ui.ToggleRow(app.plumen.tmpL("Mark commutes as Tax", "Arbeitswege als Steuer"),
            if (ready) app.plumen.tmpL("Direct trips between Home and Work. You can change each one.", "Direkte Fahrten zwischen Zuhause und Arbeit. Du kannst jede ändern.") else app.plumen.tmpL("Set Home and Work first.", "Lege zuerst Zuhause und Arbeit fest."),
            tax, icon = Ic.bookmark, inset = 0.dp, off = !ready) { if (ready) tax = it }
        if (tax) androidx.compose.foundation.layout.Column(Modifier.padding(top = 2.dp, bottom = 0.dp)) {
            Txt(app.plumen.tmpL("Which trips count", "Welche Fahrten zählen"), size = 12, color = p.dim, modifier = Modifier.padding(bottom = 8.dp))
            var one by remember { mutableStateOf(app.plumen.tmpPage == "weg5") }
            val o = listOf(false to app.plumen.tmpL("Both ways", "Hin und zurück"), true to app.plumen.tmpL("First of the day", "Erste Fahrt am Tag"))
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) o.forEach { x -> app.plumen.ui.Segmented<Boolean?>(listOf(x), one.takeIf { it == x.first }, Modifier.padding(bottom = 6.dp)) { one = x.first } }
            else app.plumen.ui.Segmented(o, one) { one = it }
            Spacer(Modifier.height(6.dp))
            ListRow(null, app.plumen.tmpL("Mark past trips", "Frühere Fahrten einstufen"), value = if (one) "24" else "48") { }
        }
        if (app.plumen.tmpPage == "weg3") AskCard(app.plumen.tmpL("Mark 48 past trips as Tax?", "48 frühere Fahrten als Steuer einstufen?"), app.plumen.tmpL("Cancel", "Abbrechen"), app.plumen.tmpL("Mark", "Einstufen"), {}, {})
    }
    SheetNote(stringResource(R.string.place_note))
    editing?.let { e ->
        PlaceSheet(vm, e, isNew = places.none { it.id == e.id }, onDismiss = { editing = null })
    }
}

/** One place: name (fixed for Home and Work), address search or the car's position, Delete and Save. */
@Composable
internal fun PlaceSheet(vm: MainViewModel, start: MyPlace, isNew: Boolean, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by vm.status.collectAsStateWithLifecycle()
    val custom = start.kind == PlaceKind.CUSTOM
    var name by remember { mutableStateOf(start.name) }
    var query by remember { mutableStateOf(start.address) }
    var chosen by remember { mutableStateOf(if (start.lat.isNaN()) null else Found(start.address, start.detail, start.lat, start.lon)) }
    var locating by remember { mutableStateOf(false) }
    val fixedName = if (start.kind == PlaceKind.HOME) stringResource(R.string.place_home) else stringResource(R.string.place_work)
    val carAt = status?.latitude?.let { la -> status?.longitude?.let { lo -> la to lo } }
    Sheet(if (custom) name.ifBlank { stringResource(R.string.place_new) } else fixedName, onDismiss) {
        SectionLabel(stringResource(R.string.place_name))
        if (custom) Field(name, { name = it }, stringResource(R.string.place_name))
        else Txt(fixedName + " · " + stringResource(R.string.place_fixed), size = 15, color = p.muted, modifier = Modifier.padding(4.dp))
        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.place_address))
        AddressSearch(query, { query = it; chosen = null }, picked = chosen != null, near = carAt) { f -> chosen = f; query = f.name }
        chosen?.detail?.takeIf { it.isNotBlank() }?.let { Txt(it, size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp, start = 4.dp)) }
        Spacer(Modifier.height(12.dp))
        var picking by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.place_on_map), Modifier.weight(1f), icon = Ic.map) { picking = true }
            PButton(stringResource(R.string.place_car_pos), Modifier.weight(1f), icon = Ic.locate, enabled = carAt != null && !locating, busy = locating) {
                val (la, lo) = carAt ?: return@PButton
                locating = true
                scope.launch {
                    // Street and town from OpenStreetMap; the position alone when that is not reachable.
                    val label = Places.name(ctx, la, lo) ?: String.format(Locale.US, "%.5f, %.5f", la, lo)
                    chosen = Found(label, "", la, lo); query = label
                    locating = false
                }
            }
        }
        val unsureCar by vm.unsureCar.collectAsStateWithLifecycle()
        if (unsureCar != null) DrivenOnNote(Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp))
        if (picking) {
            // Start at the chosen point, else at the car, else in the middle of Europe.
            val start = chosen?.let { it.lat to it.lon } ?: carAt
            // Without a car position or a choice, start zoomed out over Europe rather than on an empty field.
            val (sl, so) = start ?: (50.0 to 10.0)
            PickOnMapDialog(if (custom) name.ifBlank { stringResource(R.string.place_new) } else fixedName, sl, so, if (start != null) 16.0 else 4.0, onDismiss = { picking = false }) { f ->
                picking = false; chosen = f; query = f.name
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isNew) PButton(stringResource(R.string.place_delete), Modifier.weight(1f)) { vm.deletePlace(start.id); onDismiss() }
            val f = chosen
            PButton(
                stringResource(R.string.save), Modifier.weight(1f), selected = true,
                enabled = f != null && (!custom || name.isNotBlank()),
            ) {
                val c = chosen ?: return@PButton
                vm.savePlace(start.copy(name = if (custom) name.trim() else "", address = c.name, detail = c.detail, lat = c.lat, lon = c.lon))
                onDismiss()
            }
        }
    }
}
