package app.plumen.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.TripGroup
import app.plumen.domain.WeekGroup
import app.plumen.ui.Fmt
import app.plumen.ui.P
import app.plumen.ui.Txt
import app.plumen.ui.glow

/** The weeks of a month side by side, equally wide; the picked one has a frame in the active colour. */
@Composable
internal fun WeekStrip(weeks: List<WeekGroup<TripGroup>>, picked: WeekGroup<TripGroup>, onPick: (WeekGroup<TripGroup>) -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(if (weeks.size > 4) 6.dp else 8.dp)) {
        weeks.forEach { w ->
            val on = w.from == picked.from
            val frame by animateColorAsState(if (on) p.active else p.border, tween(250), label = "frame")
            val fill by animateColorAsState(p.active.copy(alpha = if (on) 0.08f else 0f), tween(250), label = "fill")
            Column(
                Modifier.weight(1f).then(if (on) Modifier.glow(p.active, shape) else Modifier).clip(shape).background(p.card).background(fill).border(1.5.dp, frame, shape)
                    .selectable(on, role = Role.Tab) { onPick(w) }.heightIn(min = 56.dp).padding(vertical = 7.dp, horizontal = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Txt(stringResource(R.string.week_abbr), size = 10, color = p.dim, maxLines = 1, letter = 0.8f)
                Txt(w.week.toString(), size = 17, weight = FontWeight.SemiBold, maxLines = 1)
                Fitting(Fmt.km(w.items.sumOf { it.distanceKm }), 11, p.muted, Alignment.Center)
            }
        }
    }
}

/** A number of the week with its unit below; the columns stay where they are whatever the number is. */
@Composable
internal fun WeekFigure(value: String, unit: String, modifier: Modifier) {
    Column(modifier) {
        Fitting(value, 15, P.c.text, Alignment.CenterStart, FontWeight.SemiBold)
        Fitting(unit, 11, P.c.muted, Alignment.CenterStart)
    }
}

/** One line that gets smaller rather than wrapping or being cut. */
@Composable
private fun Fitting(text: String, size: Int, color: Color, at: Alignment, weight: FontWeight = FontWeight.Normal) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = at) {
        val room = maxWidth.value / LocalDensity.current.fontScale
        Txt(text, size = minOf(size.toFloat(), room / roughWidth(text)).toInt().coerceAtLeast(6), color = color, weight = weight, maxLines = 1)
    }
}
