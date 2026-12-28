package app.plumen.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.domain.Stats
import app.plumen.ui.Fmt
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.Txt
import app.plumen.weather.WeatherClient

/** The trips that get a temperature, with it. Nothing changes before "Apply". */
@Composable
internal fun TempsSheet(t: MainViewModel.TempsUi, vm: MainViewModel) {
    val p = P.c
    val settings by vm.settings.collectAsStateWithLifecycle()
    val note = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp)
    Sheet(stringResource(R.string.temps_title), { vm.closeTemps() }) {
        Txt(stringResource(R.string.temps_explain), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(12.dp))
        SheetCard {
            t.plan.changes.forEach { (_, trip) ->
                row { SheetLine(Fmt.listDay(Stats.date(trip.startTs)) + ", " + Fmt.time(trip.startTs) + " · " + Fmt.km(trip.distanceKm), WeatherClient.format(trip.temp!!, settings.fahrenheit)) }
            }
        }
        if (t.plan.missing > 0) Txt(if (t.plan.missing == 1) stringResource(R.string.temps_missing_one) else stringResource(R.string.temps_missing, t.plan.missing), size = 12, color = p.muted, modifier = note)
        t.error?.let { Txt(stringResource(it), size = 13, color = p.red, modifier = note) }
        Txt(stringResource(R.string.temps_note), size = 12, color = p.dim, modifier = note)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f), enabled = !t.busy) { vm.closeTemps() }
            val any = t.plan.changes.isNotEmpty()
            PButton(stringResource(R.string.match_apply), Modifier.weight(1f), selected = any, enabled = any && !t.busy, busy = t.busy) { vm.confirmTemps() }
        }
    }
}
