package app.plumen.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import app.plumen.ui.ToggleRow
import app.plumen.ui.Txt
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/** Settings › Map › My places: Home and Work (fixed), own places, and "Add place". */
@Composable
internal fun PlacesPage(vm: MainViewModel) {
    val p = P.c
    val places by vm.places.collectAsStateWithLifecycle()
    // The place being edited; a new own place has an id that is not saved yet.
    var editing by remember { mutableStateOf<MyPlace?>(null) }
    fun fixed(kind: PlaceKind) = places.firstOrNull { it.kind == kind }
    Card(padding = 8.dp) {
        listOf(PlaceKind.HOME, PlaceKind.WORK).forEachIndexed { i, k ->
            if (i > 0) Divider()
            val pl = fixed(k)
            ListRow(
                placeIcon(k), stringResource(if (k == PlaceKind.HOME) R.string.place_home else R.string.place_work),
                sub = pl?.address?.ifBlank { null },
                value = if (pl == null) stringResource(R.string.place_not_set) else null, valueColor = p.dim,
            ) { editing = pl ?: MyPlace(k.name.lowercase(), k, lat = Double.NaN, lon = Double.NaN) }
        }
    }
    val own = places.filter { it.kind == PlaceKind.CUSTOM }
    if (own.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        SectionLabel(stringResource(R.string.place_yours))
        Card(padding = 8.dp) {
            own.forEachIndexed { i, pl ->
                if (i > 0) Divider()
                ListRow(Ic.pin, pl.name, sub = pl.address.ifBlank { null }) { editing = pl }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    PButton(stringResource(R.string.place_add), Modifier.fillMaxWidth(), icon = Ic.plus) {
        editing = MyPlace(UUID.randomUUID().toString(), PlaceKind.CUSTOM, lat = Double.NaN, lon = Double.NaN)
    }
    Txt(stringResource(R.string.place_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
    Spacer(Modifier.height(16.dp))
    Card(padding = 8.dp) {
        val s by vm.settings.collectAsStateWithLifecycle()
        ToggleRow(stringResource(R.string.show_roads), stringResource(R.string.show_roads_sub), s.dayRoads, icon = Ic.map) { v -> vm.update { it.copy(dayRoads = v, dayRoadsAsked = true) } }
    }
    Spacer(Modifier.height(16.dp))
    MarkSettings(vm)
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
