package app.plumen.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.car.ChargerLoad
import app.plumen.car.StoredCountry
import app.plumen.db.KvStored
import app.plumen.domain.Readings
import app.plumen.domain.Stats
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.RemoveButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.Txt
import app.plumen.ui.Unfold
import app.plumen.ui.mapStoreSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

/** One country in the list: [saved] is what is on the phone, [load] what is happening to it. */
internal data class SavedRow(val code: String, val saved: StoredCountry?, val load: ChargerLoad?, val here: Boolean)

/** The countries on the phone and on their way, the one with the car first, the others by [name]. */
internal fun savedRows(stored: List<StoredCountry>, loads: Map<String, ChargerLoad>, here: String?, name: (String) -> String): List<SavedRow> {
    val known = stored.associateBy { it.code }
    val coming = loads.filter { (cc, l) -> cc !in known && !l.failed }.keys
    return (known.keys + coming).map { SavedRow(it, known[it], loads[it], it == here) }.sortedWith(compareBy({ !it.here }, { name(it.code) }))
}

private fun countryName(code: String): String = Locale("", code).getDisplayCountry(app.plumen.core.wordLocale()).ifEmpty { code }

private fun dayOf(date: String): String = runCatching { Fmt.day(LocalDate.parse(date.take(10))) }.getOrDefault(date)

/** Bytes of everything on the page; null until it is known. */
@Composable
internal fun savedSize(vm: MainViewModel): Long? {
    val ctx = LocalContext.current
    val version by vm.savedVersion.collectAsStateWithLifecycle()
    val loads by vm.repo.chargerFiles.loads.collectAsStateWithLifecycle()
    val size by produceState<Long?>(null, version, loads.keys) {
        value = withContext(Dispatchers.IO) { vm.repo.chargerFiles.stored().sumOf { it.bytes } + mapStoreSize(ctx) + vm.repo.db.kv().stored(Readings.KEY).bytes }
    }
    return size
}

/** What the app loaded and can load again, charging stations per country and the map as a whole, and the battery readings of 12 months. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SavedDataPage(vm: MainViewModel) {
    val p = P.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by vm.savedVersion.collectAsStateWithLifecycle()
    val loads by vm.repo.chargerFiles.loads.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    var stored by remember { mutableStateOf<List<StoredCountry>?>(null) }
    var map by remember { mutableStateOf(0L) }
    var readings by remember { mutableStateOf<KvStored?>(null) }
    var here by remember { mutableStateOf<String?>(null) }
    // Rows that are closing: gone from the phone, but not yet from the page.
    var leaving by remember { mutableStateOf(emptySet<String>()) }
    var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(version, loads.mapValues { it.value.failed }) {
        if (version == 0) { val now = System.currentTimeMillis() / 1000; for (d in 0L..40L) { val t = now - d * 86400; vm.repo.putKv(Readings.key(t, "V"), (0..80).fold(null as String?) { e, i -> Readings.add(e, Readings.Reading(t / 86400 * 86400 + i * 400, 90.0 - i, 20000.5 + i * 3, 7.5)) ?: e }!!) } }
        if (leaving.isNotEmpty()) delay(CLOSE_MS)
        val (s, m) = withContext(Dispatchers.IO) { vm.repo.chargerFiles.stored() to mapStoreSize(ctx) }
        readings = vm.repo.db.kv().stored(Readings.KEY)
        stored = s; map = m
        leaving = emptySet()
    }
    LaunchedEffect(status?.latitude, status?.longitude, stored) {
        val la = status?.latitude; val lo = status?.longitude
        here = if (la != null && lo != null) vm.repo.chargerFiles.countryAt(la, lo) else null
    }
    val rows = savedRows(stored ?: return, loads, here, ::countryName)

    if (rows.isEmpty() && map == 0L && readings?.first == null) {
        Card(padding = 18.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Ic.storage, null, tint = p.dim, modifier = Modifier.size(30.dp))
                Spacer(Modifier.height(10.dp))
                Txt(stringResource(R.string.data_empty), color = p.muted, align = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    if (rows.isNotEmpty()) {
        SectionLabel(stringResource(R.string.data_stations))
        Card(padding = 8.dp) {
            rows.forEachIndexed { i, r ->
                key(r.code) {
                    Unfold(r.code !in leaving) {
                        if (i > 0) Divider()
                        CountryRow(r) { open = r.code }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
    if (map > 0) {
        Unfold(MAP !in leaving) {
            SectionLabel(stringResource(R.string.data_map))
            Card(padding = 8.dp) {
                ListRow(Ic.globe, stringResource(R.string.data_map), sub = stringResource(R.string.data_all_countries), value = Fmt.size(map)) { open = MAP }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
    val kept = readings?.takeIf { it.first != null }
    if (kept != null) {
        Unfold(READINGS !in leaving) {
            SectionLabel(stringResource(R.string.data_readings))
            Card(padding = 8.dp) {
                ListRow(Ic.battery, stringResource(R.string.data_readings), sub = stringResource(R.string.data_readings_sub), value = Fmt.size(kept.bytes)) { open = READINGS }
            }
        }
    }
    Txt(stringResource(R.string.data_kept), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp))

    val readingsName = stringResource(R.string.data_readings)
    val delete = { what: String ->
        open = null
        scope.launch {
            // First the sheet closes, then the row.
            delay(200)
            leaving = leaving + what
            if (what == MAP) vm.deleteMapStore() else if (what == READINGS) vm.deleteReadings(readingsName) else vm.deleteStations(what, countryName(what))
        }
        Unit
    }
    if (open == MAP) Sheet(stringResource(R.string.data_map), { open = null }) {
        Txt(stringResource(R.string.data_all_countries), size = 13, color = p.muted, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        SheetCard {
            row { SheetLine(stringResource(R.string.data_saved), stringResource(R.string.data_areas)) }
            row { SheetLine(stringResource(R.string.data_size), Fmt.size(map)) }
        }
        SheetNote(stringResource(R.string.data_map_again))
        Spacer(Modifier.height(14.dp))
        RemoveButton(stringResource(R.string.data_delete), Modifier.fillMaxWidth()) { delete(MAP) }
    }
    if (open == READINGS && kept != null) Sheet(readingsName, { open = null }) {
        Txt(stringResource(R.string.data_readings_sub), size = 13, color = p.muted, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        SheetCard {
            // Long: below the label when both have no room beside each other.
            row {
                FlowRow(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt(stringResource(R.string.data_saved), size = 14, color = p.muted, modifier = Modifier.padding(end = 12.dp))
                    Txt(stringResource(R.string.data_readings_what), size = 14)
                }
            }
            kept.first?.let(Readings::dayOf)?.let { from -> row { SheetLine(stringResource(R.string.data_since), Fmt.day(Stats.date(from))) } }
            row { SheetLine(stringResource(R.string.data_size), Fmt.size(kept.bytes)) }
        }
        SheetNote(stringResource(R.string.data_readings_note))
        Spacer(Modifier.height(14.dp))
        RemoveButton(stringResource(R.string.data_delete), Modifier.fillMaxWidth()) { delete(READINGS) }
    }
    rows.firstOrNull { it.code == open }?.let { r ->
        val s = r.saved ?: return@let
        Sheet(countryName(r.code), { open = null }) {
            if (r.here) Txt(stringResource(R.string.data_car_here), size = 13, color = p.muted, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
            SheetCard {
                row { SheetLine(stringResource(R.string.data_saved), stringResource(R.string.data_stations)) }
                row { SheetLine(stringResource(R.string.data_count), Fmt.n(s.stations.toDouble())) }
                row { SheetLine(stringResource(R.string.data_date), dayOf(s.date)) }
                row { SheetLine(stringResource(R.string.data_size), Fmt.size(s.bytes)) }
            }
            SheetNote(stringResource(R.string.data_again))
            Spacer(Modifier.height(14.dp))
            RemoveButton(stringResource(R.string.data_delete), Modifier.fillMaxWidth()) { delete(r.code) }
        }
    }
}

private const val MAP = "map"
private const val READINGS = "readings"
private const val CLOSE_MS = 320L

@Composable
private fun CountryRow(r: SavedRow, onClick: () -> Unit) {
    val p = P.c
    val loading = r.load != null && !r.load.failed
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = r.saved != null, onClick = onClick).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.pin, null, tint = p.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(countryName(r.code), size = 15, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (r.here) {
                    Spacer(Modifier.width(8.dp))
                    Txt(
                        stringResource(R.string.data_here), size = 11, color = p.active, weight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.border(1.dp, p.active, RoundedCornerShape(9.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
                    )
                }
            }
            if (loading) {
                Txt(stringResource(R.string.data_loading), size = 12, color = p.dim)
                LoadBar(r.load!!.part)
            } else if (r.saved != null) {
                if (r.load?.failed == true) Txt(stringResource(R.string.data_failed, dayOf(r.saved.date)), size = 12, color = p.red)
                else Txt(stringResource(R.string.data_stations) + " · " + stringResource(R.string.data_updated, dayOf(r.saved.date)), size = 12, color = p.dim)
            }
        }
        if (r.saved != null) {
            Spacer(Modifier.width(8.dp))
            if (!loading) Txt(Fmt.size(r.saved.bytes), size = 14, color = p.muted, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
        }
    }
}

/** A thin bar with a point at its end. */
@Composable
private fun LoadBar(part: Float) {
    val p = P.c
    val done by androidx.compose.animation.core.animateFloatAsState(part.coerceIn(0f, 1f), label = "load")
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 7.dp, end = 10.dp).height(8.dp), contentAlignment = Alignment.CenterStart) {
        val end = (maxWidth - 8.dp) * done
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.border))
        Box(Modifier.width(end + 4.dp).height(4.dp).clip(CircleShape).background(p.active))
        Box(Modifier.offset(x = end).size(8.dp).clip(CircleShape).background(p.active))
    }
}
