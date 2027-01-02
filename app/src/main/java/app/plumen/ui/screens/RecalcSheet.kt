package app.plumen.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.data.Units
import app.plumen.db.Trip
import app.plumen.domain.Pricing
import app.plumen.domain.Stats
import app.plumen.domain.TripRecalc
import app.plumen.ui.Fmt
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.RecalcUi
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.Txt
import java.time.LocalDate

/** Old estimated trips with the measured battery size next to what is saved: the user ticks the months that change. */
@Composable
internal fun RecalcSheet(r: RecalcUi, vm: MainViewModel) {
    val p = P.c
    val settings by vm.settings.collectAsStateWithLifecycle()
    val charges by vm.charges.collectAsStateWithLifecycle()
    fun cost(trips: List<Trip>) = Stats.summary(trips, trips.size, charges, Pricing.typical(settings), settings.fuelPrice).cost
    val costs = remember(r.plan, charges, settings) {
        r.plan.months.associate { m -> m.month to (cost(m.changes.map { it.before }) to cost(m.changes.map { it.after })) }
    }
    val level = r.plan.byLevel; val proof = r.plan.proof
    Sheet(stringResource(if (proof) R.string.proof_title else if (level) R.string.recalc_level_title else R.string.recalc_title), { vm.closeRecalc() }) {
        Txt(if (proof) stringResource(R.string.proof_explain) else if (level) stringResource(R.string.recalc_level_explain, Fmt.aboutKwh(r.plan.usableKwh)) else stringResource(R.string.recalc_explain, Fmt.kwh(r.plan.nominalKwh), Fmt.aboutKwh(r.plan.usableKwh)), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(12.dp))
        SheetCard {
            r.plan.months.forEach { m ->
                row {
                    val on = m.month !in r.off
                    Row(
                        Modifier.fillMaxWidth().toggleable(on, enabled = !r.busy, role = Role.Checkbox) { vm.toggleRecalc(m.month) }.padding(horizontal = 4.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Tick(on)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            val name = if (m.month.year == LocalDate.now().year) Fmt.monthName(m.month.monthValue) else Fmt.month(m.month.year, m.month.monthValue)
                            Txt(name + " · " + tripsText(m.changes.size), size = 14)
                            Spacer(Modifier.height(3.dp))
                            // One trip, or a few: here the kWh say more than an average.
                            if (proof) Txt(change(Fmt.n(m.changes.sumOf { it.before.kwh ?: 0.0 }, 1), Fmt.approx(true, Fmt.n(m.changes.sumOf { it.after.kwh ?: 0.0 }, 1)), "kWh"), size = 13, color = p.muted)
                            Txt(change(rough(m, m.per100Before), if (level || proof) Fmt.approx(true, Fmt.use(m.per100After)) else rough(m, m.per100After), Units.distance.use), size = 13, color = p.muted)
                            val (before, after) = costs.getValue(m.month)
                            Txt(changeMoney(before, after, level || proof), size = 13, color = p.muted)
                        }
                    }
                }
            }
            row {
                val sum = r.chosen.map { costs.getValue(it.month) }
                SheetLine(
                    stringResource(R.string.match_total) + " · " + tripsText(r.chosen.sumOf { it.changes.size }),
                    changeMoney(sum.sumOf { it.first }, sum.sumOf { it.second }, level || proof),
                )
            }
        }
        if (r.plan.months.any { it.scaled }) Txt(stringResource(R.string.recalc_scaled), size = 12, color = p.dim, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp))
        if (r.plan.measured + r.plan.noLevel > 0) {
            Spacer(Modifier.height(12.dp))
            SectionLabel(stringResource(R.string.recalc_stays))
            SheetCard {
                listOf(r.plan.measured to R.string.recalc_measured, r.plan.noLevel to R.string.recalc_no_level).filter { it.first > 0 }.forEach { (n, why) ->
                    row {
                        Column(Modifier.padding(start = 36.dp, top = 11.dp, bottom = 11.dp)) {
                            Txt(tripsText(n), size = 14)
                            Txt(stringResource(why), size = 13, color = p.muted, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
        r.error?.let { Txt(stringResource(it), size = 13, color = p.red, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp)) }
        Txt(stringResource(if (proof) R.string.proof_note else R.string.recalc_note), size = 12, color = p.dim, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f), enabled = !r.busy) { vm.closeRecalc() }
            val any = r.chosen.isNotEmpty()
            PButton(stringResource(if (level) R.string.recalc_level_go else R.string.match_apply), Modifier.weight(1f), selected = any, enabled = any && !r.busy, busy = r.busy) { vm.confirmRecalc() }
        }
    }
}

private fun rough(m: TripRecalc.Month, per100: Double?) = Fmt.approx(m.scaled, Fmt.use(per100))
