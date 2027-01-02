package app.plumen.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.db.Charge
import app.plumen.domain.ChargeMatch
import app.plumen.domain.Stats
import app.plumen.ui.DotSpinner
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.MatchUi
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.Txt
import app.plumen.ui.largeFont
import java.time.LocalDate

/** Old home charges next to what evcc measured, or charges with their missing start: the user ticks what is taken over. */
@Composable
internal fun MatchSheet(m: MatchUi, vm: MainViewModel) {
    val p = P.c
    Sheet(stringResource(if (m.starts) R.string.starts_title else R.string.match_title), { vm.closeMatch() }) {
        Txt(stringResource(if (m.starts) R.string.starts_explain else R.string.match_explain), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(12.dp))
        val plan = m.plan
        if (plan == null && m.busy) Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center) { DotSpinner(20.dp, p.gold) }
        val changes = m.changes
        if (plan != null && plan.rows.isEmpty()) Txt(stringResource(if (m.starts) R.string.starts_nothing else R.string.match_nothing), size = 14, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
        if (plan != null && plan.rows.isNotEmpty()) SheetCard {
            plan.rows.forEachIndexed { i, r ->
                row {
                    Column(Modifier.padding(horizontal = 4.dp)) {
                        val after = m.result(i)
                        val on = i !in m.off
                        Row(Modifier.fillMaxWidth().toggleable(on, enabled = !m.busy, role = Role.Checkbox) { vm.toggleMatch(i) }.padding(vertical = 11.dp), verticalAlignment = Alignment.Top) {
                            Tick(on)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // Several fast charges on one day are told apart by the time.
                                    Txt(if (m.starts && r.before != null) day(r.before) + ", " + Fmt.time(r.before.startTs) else day(r.after), size = 14)
                                    if (r.before == null) Mark(stringResource(R.string.match_new))
                                    else if (r.before.priceManual) Mark(stringResource(R.string.match_own_price))
                                }
                                Spacer(Modifier.height(3.dp))
                                if (r.before == null) Txt(Fmt.kwh(after.kwh) + " · " + Fmt.money(after.cost), size = 13, color = p.muted)
                                else {
                                    if (r.before.socStart != after.socStart) Txt(stringResource(R.string.starts_level, change(Fmt.n(r.before.socStart), Fmt.n(after.socStart), "%")), size = 13, color = p.muted)
                                    Txt(change(Fmt.n(r.before.kwh, 1), Fmt.n(after.kwh, 1), "kWh"), size = 13, color = p.muted)
                                    val cost = changeMoney(r.before.cost, after.cost)
                                    Txt(if (after.priceManual) stringResource(R.string.match_price_stays, cost) else cost, size = 13, color = p.muted)
                                    r.doubt?.let { Txt(stringResource(if (it == ChargeMatch.Doubt.PART) R.string.match_part else R.string.match_more), size = 13, color = p.yellow) }
                                }
                            }
                        }
                        if (on && r.evccPrice != null) {
                            val chosen = i in m.evccPrice
                            Row(
                                Modifier.fillMaxWidth().toggleable(chosen, enabled = !m.busy, role = Role.Checkbox) { vm.toggleEvccPrice(i) }.padding(start = 32.dp, top = 4.dp, bottom = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Tick(chosen)
                                Spacer(Modifier.width(10.dp))
                                Txt(stringResource(R.string.match_use_evcc, Fmt.money(r.evccPrice.cost)), size = 13, color = p.muted, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            row {
                fun sum(of: (Pair<Charge?, Charge>) -> Double?) = changes.sumOf { of(it) ?: 0.0 }
                val energy = change(Fmt.n(sum { it.first?.kwh }, 1), Fmt.n(sum { it.second.kwh }, 1), "kWh")
                val cost = changeMoney(sum { it.first?.cost }, sum { it.second.cost })
                if (largeFont) Column {
                    SheetLine(stringResource(R.string.match_total), energy)
                    SheetLine("", cost)
                } else SheetLine(stringResource(R.string.match_total), "$energy · $cost")
            }
        }
        if (plan != null && plan.unmatched.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            SectionLabel(stringResource(R.string.match_no_session))
            SheetCard {
                plan.unmatched.forEach { c ->
                    row {
                        Column(Modifier.padding(start = 36.dp, top = 11.dp, bottom = 11.dp)) {
                            Txt(day(c), size = 14)
                            Txt(stringResource(R.string.match_unchanged), size = 13, color = p.muted, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
        m.error?.let { Txt(stringResource(it), size = 13, color = p.red, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp)) }
        if (changes.isNotEmpty()) Txt(
            (if (changes.size == 1) stringResource(R.string.match_changes_one) else stringResource(R.string.match_changes, changes.size)) + " " + stringResource(if (m.starts) R.string.starts_note else R.string.match_note),
            size = 12, color = p.dim, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f), enabled = plan == null || !m.busy) { vm.closeMatch() }
            PButton(stringResource(R.string.match_apply), Modifier.weight(1f), selected = changes.isNotEmpty(), enabled = changes.isNotEmpty() && !m.busy, busy = plan != null && m.busy) { vm.confirmMatch() }
        }
    }
}

/** [about]: what comes out is an estimate. */
internal fun changeMoney(before: Double?, after: Double?, about: Boolean = false): String {
    val (a, unit) = Fmt.moneyParts(before)
    val (b, unitAfter) = Fmt.moneyParts(after)
    return change(a, if (after != null) Fmt.approx(about, b) else b, unit ?: unitAfter ?: "").trimEnd()
}

internal fun change(before: String, after: String, unit: String) = if (before == after) "$after $unit" else "$before → $after $unit"

private fun day(c: Charge): String = Stats.date(c.startTs).let { d -> Fmt.weekday(d) + ", " + if (d.year == LocalDate.now().year) Fmt.shortDate(d) else Fmt.date(d) }

@Composable
internal fun Tick(on: Boolean) {
    val p = P.c
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.size(20.dp).then(if (on) Modifier.background(p.active, shape) else Modifier.border(2.dp, p.muted, shape)), contentAlignment = Alignment.Center) {
        if (on) Icon(Ic.check, null, tint = p.background, modifier = Modifier.size(13.dp))
    }
}

@Composable
private fun Mark(text: String) {
    val p = P.c
    Spacer(Modifier.width(6.dp))
    Box(Modifier.border(1.dp, p.border, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) { Txt(text, size = 12, color = p.dim) }
}
