package app.plumen.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.SharedLocation
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
import app.plumen.ui.Fmt
import app.plumen.ui.PButton
import app.plumen.ui.Found
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.P
import app.plumen.ui.PlaceSearch
import app.plumen.ui.SheetCard
import app.plumen.ui.Txt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Address field with suggestions while typing (Photon), the same in the route planner and in
 * My places. The magnifier or the search key searches at once. [picked]: a suggestion was chosen,
 * so no list is shown until the text changes again. [near]: rough position for nearby places first.
 */
@Composable
internal fun AddressSearch(
    query: String,
    onQuery: (String) -> Unit,
    picked: Boolean,
    near: Pair<Double, Double>?,
    shareHint: Boolean = false,
    onPick: (Found) -> Unit,
) {
    val p = P.c
    var hits by remember { mutableStateOf<List<Found>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var run by remember { mutableStateOf(0) }
    var seenRun by remember { mutableStateOf(0) }
    // Pasted coordinates ("48.1374, 11.5755" or a map link) are a hit of their own; no search needed.
    val coords = remember(query) { SharedLocation.parse(query) }
    LaunchedEffect(query, run) {
        val q = query.trim()
        if (q.length < 3 || picked || coords != null) { searching = false; hits = null; return@LaunchedEffect }
        // Typing waits for a short pause; the magnifier searches at once.
        if (run == seenRun) delay(350) else seenRun = run
        searching = true
        runCatching { PlaceSearch.find(q, near?.first, near?.second) }
            // Typing on cancels the running request: that is not a failure, so let it through.
            .onSuccess { hits = it; failed = false }.onFailure { if (it is CancellationException) throw it; failed = true }
        searching = false
    }
    // Picked a whole street although a house number was typed: say so and offer to place the pin.
    var fallback by remember { mutableStateOf<Found?>(null) }
    var moving by remember { mutableStateOf(false) }
    val numbered = PlaceSearch.hasHouseNumber(query)
    val streetLabel = stringResource(R.string.search_street)
    Field(query, { fallback = null; onQuery(it) }, stringResource(R.string.route_search), onSearch = { run++ })
    if (searching && hits == null) Box(Modifier.fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) { DotSpinner(22.dp, p.gold) }
    if (failed && !picked) Txt(stringResource(R.string.route_search_failed), size = 12, color = p.yellow, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
    if (!picked && coords != null) {
        Spacer(Modifier.height(8.dp))
        val name = Fmt.coords(coords.lat, coords.lon)
        val coordsLabel = stringResource(R.string.search_coords)
        SheetCard {
            row { ListRow(Ic.crosshair, coords.label ?: name, sub = if (coords.label != null) name else coordsLabel, chevron = false) { fallback = null; onPick(Found(coords.label ?: name, "", coords.lat, coords.lon)) } }
        }
    }
    val list = hits
    if (!picked && coords == null && list != null && query.trim().length >= 3) {
        Spacer(Modifier.height(8.dp))
        if (list.isEmpty()) Txt(stringResource(R.string.route_no_results), size = 13, color = p.muted, modifier = Modifier.padding(4.dp))
        else SheetCard {
            list.forEach { f ->
                val street = f.streetOnly && numbered
                val sub = listOfNotNull(streetLabel.takeIf { street }, f.detail.ifBlank { null }).joinToString(" · ").ifBlank { null }
                row { ListRow(Ic.pin, f.name, sub = sub, chevron = false) { hits = null; fallback = f.takeIf { street }; onPick(f) } }
            }
        }
    }
    // Opened from a share without a position: explain why, if the shared text finds nothing.
    if (shareHint && !picked && !searching && coords == null && (failed || hits?.isEmpty() == true)) {
        Row(Modifier.padding(top = 8.dp, start = 4.dp), verticalAlignment = Alignment.Top) {
            Icon(Ic.info, null, tint = p.muted, modifier = Modifier.size(16.dp).padding(top = 1.dp))
            Spacer(Modifier.width(8.dp))
            Txt(stringResource(R.string.share_no_location), size = 12, color = p.muted, modifier = Modifier.weight(1f))
        }
    }
    val fb = fallback
    if (picked && fb != null) {
        Row(Modifier.padding(top = 8.dp, start = 4.dp), verticalAlignment = Alignment.Top) {
            Icon(Ic.info, null, tint = p.gold, modifier = Modifier.size(16.dp).padding(top = 1.dp))
            Spacer(Modifier.width(8.dp))
            Txt(stringResource(R.string.search_no_house), size = 12, color = p.gold, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.search_move_pin), Modifier.fillMaxWidth(), icon = Ic.crosshair) { moving = true }
        if (moving) PickOnMapDialog(fb.name, fb.lat, fb.lon, onDismiss = { moving = false }) { f ->
            moving = false; fallback = null
            // Keep the street as the name; the point is now where the user put the pin.
            onPick(fb.copy(name = f.name.takeIf { it != Fmt.coords(f.lat, f.lon) } ?: fb.name, lat = f.lat, lon = f.lon, streetOnly = false))
        }
    }
}
