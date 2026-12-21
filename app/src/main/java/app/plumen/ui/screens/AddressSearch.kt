package app.plumen.ui.screens

import androidx.compose.foundation.layout.Box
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
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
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
    onPick: (Found) -> Unit,
) {
    val p = P.c
    var hits by remember { mutableStateOf<List<Found>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var run by remember { mutableStateOf(0) }
    var seenRun by remember { mutableStateOf(0) }
    LaunchedEffect(query, run) {
        val q = query.trim()
        if (q.length < 3 || picked) { searching = false; return@LaunchedEffect }
        // Typing waits for a short pause; the magnifier searches at once.
        if (run == seenRun) delay(350) else seenRun = run
        searching = true
        runCatching { PlaceSearch.find(q, near?.first, near?.second) }
            // Typing on cancels the running request: that is not a failure, so let it through.
            .onSuccess { hits = it; failed = false }.onFailure { if (it is CancellationException) throw it; failed = true }
        searching = false
    }
    Field(query, { onQuery(it) }, stringResource(R.string.route_search), onSearch = { run++ })
    if (searching && hits == null) Box(Modifier.fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) { DotSpinner(22.dp, p.gold) }
    if (failed && !picked) Txt(stringResource(R.string.route_search_failed), size = 12, color = p.yellow, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
    val list = hits
    if (!picked && list != null && query.trim().length >= 3) {
        Spacer(Modifier.height(8.dp))
        if (list.isEmpty()) Txt(stringResource(R.string.route_no_results), size = 13, color = p.muted, modifier = Modifier.padding(4.dp))
        else SheetCard {
            list.forEach { f -> row { ListRow(Ic.pin, f.name, sub = f.detail.ifBlank { null }, chevron = false) { hits = null; onPick(f) } } }
        }
    }
}
