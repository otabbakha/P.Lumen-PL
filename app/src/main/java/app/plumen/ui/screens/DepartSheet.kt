package app.plumen.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.domain.Departure
import app.plumen.domain.DeparturePlan
import app.plumen.domain.Stats
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.StepSlider
import app.plumen.ui.TimeWheelDialog
import app.plumen.ui.ToggleRow
import app.plumen.ui.Txt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

/** "Today, 07:30" or "Tomorrow, 07:30" for a departure time. */
@Composable
fun departLabel(ts: Long): String {
    val day = Instant.ofEpochSecond(ts).atZone(Stats.zone).toLocalDate()
    val time = Fmt.time(ts)
    return when (day) {
        LocalDate.now(Stats.zone) -> stringResource(R.string.depart_today, time)
        LocalDate.now(Stats.zone).plusDays(1) -> stringResource(R.string.depart_tomorrow, time)
        else -> Fmt.dateTime(ts)
    }
}

/**
 * Plan a departure: time, battery level, preconditioning. Shows what P.Lumen will do (start of
 * charging, ready time, climate) before saving. Works while the car is plugged in.
 */
@Composable
fun DepartSheet(vm: MainViewModel, ready: Boolean, needSetup: () -> Unit, away: Boolean = false, onDismiss: () -> Unit) {
    val p = P.c
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val saved by vm.departure.collectAsStateWithLifecycle()
    val s = status
    val now = System.currentTimeMillis() / 1000
    var departTs by remember(saved) { mutableStateOf(saved?.departTs ?: Departure.next(now, 7, 30)) }
    var target by remember(saved) { mutableStateOf(saved?.target ?: settings.chargeLimit.takeIf { it > 0 } ?: 80) }
    var precondition by remember(saved) { mutableStateOf(saved?.precondition ?: true) }
    var pickTime by remember { mutableStateOf(false) }
    val kw by produceState(Departure.DEFAULT_KW) { value = withContext(Dispatchers.IO) { vm.repo.homeChargeKw() } }
    val spot by produceState(emptyList<app.plumen.domain.SpotSlot>(), departTs) {
        value = withContext(Dispatchers.IO) { vm.repo.spotPrices(now, departTs) }
    }
    val plan: DeparturePlan = remember(departTs, target, precondition, s?.soc, kw, spot, settings) {
        Departure.plan(now, departTs, s?.soc, target, precondition, vm.repo.capacityKwh ?: 50.0, kw, settings, spot)
    }

    if (pickTime) {
        val t = Instant.ofEpochSecond(departTs).atZone(Stats.zone)
        TimeWheelDialog(stringResource(R.string.depart_time), t.hour, t.minute, onDismiss = { pickTime = false }) { h, m, _ ->
            pickTime = false
            departTs = Departure.next(System.currentTimeMillis() / 1000, h, m)
        }
    }

    Sheet(stringResource(R.string.row_depart), onDismiss) {
        SheetCard {
            row { ListRow(Ic.clock, stringResource(R.string.depart_time), value = departLabel(departTs)) { pickTime = true } }
        }
        Spacer(Modifier.height(14.dp))
        StepSlider(stringResource(R.string.depart_battery), target, remember { (50..100 step 5).toList() }, { "$it %" }) { target = it }
        Spacer(Modifier.height(8.dp))
        SheetCard {
            row { ToggleRow(stringResource(R.string.depart_precond), stringResource(R.string.depart_precond_sub), precondition) { precondition = it } }
        }
        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.depart_will))
        SheetCard {
            row {
                val start = plan.startTs
                when {
                    s?.soc == null -> ListRow(Ic.bolt, stringResource(R.string.depart_no_level), chevron = false)
                    start == null -> ListRow(Ic.bolt, stringResource(R.string.depart_no_charge), sub = stringResource(R.string.depart_no_charge_sub, Fmt.pct(s?.soc)), chevron = false)
                    else -> ListRow(
                        Ic.bolt,
                        if (start <= now + 120) stringResource(R.string.depart_charge_now) else stringResource(R.string.depart_charge_at, Fmt.time(start)),
                        sub = plan.reachSoc?.let { stringResource(R.string.depart_charge_short, Fmt.pct(plan.fromSoc), Fmt.pct(it)) }
                            ?: stringResource(R.string.depart_charge_sub, Fmt.pct(plan.fromSoc), Fmt.pct(target.toDouble()), Fmt.time(plan.readyTs)),
                        chevron = false,
                    )
                }
            }
            plan.climateTs?.let { c ->
                row {
                    ListRow(
                        Ic.fan, stringResource(R.string.depart_climate_at, Fmt.time(c)),
                        sub = s?.outsideTemp?.let { stringResource(R.string.depart_climate_sub, Fmt.n(it, 0) + " °C") }
                            ?: stringResource(R.string.depart_climate_sub_plain),
                        chevron = false,
                    )
                }
            }
        }
        plan.reachSoc?.let { r ->
            Txt(stringResource(R.string.depart_too_short, Fmt.pct(r)), size = 12, color = p.yellow, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        }
        Spacer(Modifier.height(16.dp))
        // Away from Home a saved plan can be seen and deleted, but not saved again.
        if (away) Txt(stringResource(R.string.depart_only_home_sub), size = 12, color = p.dim, modifier = Modifier.padding(bottom = 8.dp, start = 4.dp))
        PButton(stringResource(R.string.depart_save), Modifier.fillMaxWidth(), icon = Ic.check, enabled = !away) {
            if (!ready) needSetup() else { vm.saveDeparture(plan); onDismiss() }
        }
        if (saved != null) {
            Spacer(Modifier.height(8.dp))
            PButton(stringResource(R.string.depart_remove), Modifier.fillMaxWidth(), icon = Ic.close) { vm.removeDeparture(); onDismiss() }
        }
        Txt(stringResource(R.string.depart_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
    }
}
