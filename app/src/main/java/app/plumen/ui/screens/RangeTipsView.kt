package app.plumen.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.RangeTips
import app.plumen.domain.Stats
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.P
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.Txt
import app.plumen.data.Units
import app.plumen.ui.largeFont

/** What costs this car the most range, the biggest first; a tap explains it. Nothing at all when nothing makes a difference. */
@Composable
internal fun RangeTipsCard(result: RangeTips.Result) {
    val p = P.c
    if (result.tips.isEmpty() && !result.collecting) return
    var open by remember { mutableStateOf<RangeTips.Tip?>(null) }
    Spacer(Modifier.height(14.dp))
    SectionLabel(stringResource(R.string.tips_title))
    if (result.tips.isEmpty()) { Txt(stringResource(R.string.tips_collecting), size = 13, color = p.muted, modifier = Modifier.padding(4.dp)); return }
    Card(padding = 8.dp) {
        result.tips.forEachIndexed { i, t ->
            if (i > 0) Divider()
            val less = stringResource(R.string.tips_less, range(t.lessKm))
            // With a large font the number stands below in every row, not only where it has no room.
            if (largeFont) ListRow(t.icon, name(t), sub = about(t) + "\n" + less) { open = t }
            else ListRow(t.icon, name(t), sub = about(t), value = less, valueColor = p.text) { open = t }
        }
        Spacer(Modifier.height(4.dp))
        Txt(stringResource(R.string.tips_note), size = 11, color = p.dim)
    }
    open?.let { t ->
        Sheet(name(t), { open = null }, icon = t.icon) {
            Txt(stringResource(R.string.tips_less_full, range(t.lessKm)), size = 18, weight = FontWeight.SemiBold)
            Txt(compared(t), size = 13, color = p.muted)
            Spacer(Modifier.height(14.dp))
            SheetCard {
                row { Words(stringResource(R.string.tips_do), stringResource(when (t.kind) { RangeTips.Kind.COLD -> R.string.tips_cold_do; RangeTips.Kind.FAST -> R.string.tips_fast_do; RangeTips.Kind.SHORT -> R.string.tips_short_do })) }
                row { Words(stringResource(R.string.tips_how), stringResource(R.string.tips_from, t.trips) + " " + stringResource(if (t.kind == RangeTips.Kind.COLD) R.string.tips_cold_also else R.string.tips_also)) }
            }
        }
    }
}

@Composable
private fun Words(title: String, text: String) = Column(Modifier.padding(vertical = 12.dp)) {
    Txt(title, size = 14, weight = FontWeight.SemiBold)
    Txt(text, size = 14, color = P.c.muted)
}

/** Rounded to 5 of the shown unit: more would promise too much. */
private fun range(km: Double): String = Fmt.n((Math.round((Units.dist(km)) / 5) * 5).coerceAtLeast(5).toDouble()) + "\u00a0" + Units.distance.short

private val RangeTips.Tip.icon get() = when (kind) { RangeTips.Kind.COLD -> Ic.snowflake; RangeTips.Kind.FAST -> Ic.gauge; RangeTips.Kind.SHORT -> Ic.route }

private fun band(i: Int) = Stats.tempBands[i].first + " °C"

@Composable
private fun name(t: RangeTips.Tip) = stringResource(when (t.kind) { RangeTips.Kind.COLD -> R.string.tips_cold; RangeTips.Kind.FAST -> R.string.tips_fast; RangeTips.Kind.SHORT -> R.string.tips_short })

@Composable
private fun about(t: RangeTips.Tip): String = when (t.kind) {
    RangeTips.Kind.COLD -> band(t.band ?: 0)
    RangeTips.Kind.FAST -> stringResource(R.string.tips_fast_sub, Fmt.speed(RangeTips.FAST))
    RangeTips.Kind.SHORT -> stringResource(R.string.tips_short_sub, Fmt.km(RangeTips.SHORT))
}

@Composable
private fun compared(t: RangeTips.Tip): String = when (t.kind) {
    RangeTips.Kind.COLD -> stringResource(R.string.tips_cold_vs, band(t.band ?: 0), band(RangeTips.MILD))
    RangeTips.Kind.FAST -> stringResource(R.string.tips_fast_vs, Fmt.speed(RangeTips.FAST), Fmt.dist(RangeTips.SLOW) + "–" + Fmt.speed(RangeTips.FAST))
    RangeTips.Kind.SHORT -> stringResource(R.string.tips_short_vs, Fmt.km(RangeTips.SHORT), Fmt.dist(RangeTips.SHORT) + "–" + Fmt.km(RangeTips.LONG))
}
