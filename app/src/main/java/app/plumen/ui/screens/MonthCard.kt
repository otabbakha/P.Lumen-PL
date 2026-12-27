package app.plumen.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.data.Units
import app.plumen.domain.PeriodStats
import app.plumen.domain.TripGroup
import app.plumen.domain.TripMonths
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.Txt
import java.time.LocalDate
import java.time.YearMonth

/** Consumption of some trips as value and unit: "≈ 17.4" and "kWh/100", "–" when it is not known. */
internal fun consumption(st: PeriodStats): Pair<String, String> = when {
    st.kwhPer100 != null -> Fmt.approx(st.kwhEstimated, Fmt.use(st.kwhPer100)) to Units.distance.use
    st.lPer100 != null -> Fmt.n(st.lPer100, 1) to Fmt.fuelUse
    else -> "–" to Units.distance.use
}

/** One month: small calendar, kilometres and three tiles. Open, its weeks are shown inside. From [before], when it differs, consumption and cost count up. */
@Composable
internal fun MonthCard(month: YearMonth, groups: List<TripGroup>, st: PeriodStats, today: LocalDate, isOpen: Boolean, before: PeriodStats? = null, onToggle: () -> Unit, weeks: @Composable ColumnScope.() -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(18.dp)
    val none = remember { MutableInteractionSource() }
    val driven = remember(groups) { groups.map { TripMonths.day(it) }.toSet() }
    val turn by animateFloatAsState(if (isOpen) 180f else 0f, tween(300, easing = FastOutSlowInEasing), label = "chevron")
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(shape).background(p.card)
            .border(1.dp, if (isOpen) p.gold.copy(alpha = 0.45f) else p.border.copy(alpha = 0.6f), shape),
    ) {
        Column(Modifier.fillMaxWidth().clickable(interactionSource = none, indication = null, role = Role.Button, onClick = onToggle).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MiniCalendar(month, driven, today, isOpen)
                Spacer(Modifier.width(14.dp))
                // With a large system font the kilometres stand below the month.
                val large = app.plumen.ui.largeFont
                val distance: @Composable () -> Unit = {
                    Row {
                        Txt(Fmt.dist(st.distanceKm), size = 24, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
                        Txt(" " + Units.distance.short, size = 13, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
                    }
                }
                Column(Modifier.weight(1f)) {
                    Row {
                        Txt(Fmt.monthName(month.monthValue), size = 18, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline().weight(1f, fill = false))
                        Txt(" " + month.year, size = 13, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
                    }
                    Spacer(Modifier.height(2.dp))
                    Txt(if (driven.size == 1) stringResource(R.string.one_driving_day) else stringResource(R.string.n_driving_days, driven.size), size = 13, color = p.muted, maxLines = if (large) 2 else 1)
                    if (large) distance()
                }
                Spacer(Modifier.width(8.dp))
                if (!large) distance()
                Spacer(Modifier.width(12.dp))
                Icon(Ic.down, null, tint = p.muted, modifier = Modifier.size(20.dp).rotate(turn))
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val moved = before != null && before.kwhPer100 != null && st.kwhPer100 != null && before.kwhPer100 != st.kwhPer100
                val still = app.plumen.ui.rememberAnimationsOff()
                val count = remember(moved) { androidx.compose.animation.core.Animatable(if (moved && !still) 0f else 1f) }
                var lit by remember { androidx.compose.runtime.mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(moved) {
                    if (!moved || still) { lit = false; return@LaunchedEffect }
                    lit = true
                    count.animateTo(1f, tween(800, delayMillis = 350, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                    kotlinx.coroutines.delay(700)
                    lit = false
                }
                val shown = if (moved && count.value < 1f) st.copy(
                    kwhPer100 = before!!.kwhPer100!! + (st.kwhPer100!! - before.kwhPer100) * count.value, cost = before.cost + (st.cost - before.cost) * count.value,
                ) else st
                val (use, unit) = consumption(shown)
                val (cost, costUnit) = Fmt.moneyParts(shown.cost.takeIf { st.hasCost })
                Tile(Ic.trips, tripsLabel(groups.size), groups.size.toString(), null, Modifier.weight(1f))
                Tile(Ic.average, unit, use, null, Modifier.weight(1f), lit)
                Tile(Ic.money, stringResource(R.string.cost), if (st.hasCost) Fmt.approx(st.kwhEstimated, cost) else cost, costUnit, Modifier.weight(1f), lit)
            }
        }
        app.plumen.ui.Unfold(isOpen) { Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { weeks() } }
    }
}

/** A dot for every day under its weekday, Monday first: driven, not driven, still to come. */
@Composable
private fun MiniCalendar(month: YearMonth, driven: Set<LocalDate>, today: LocalDate, isOpen: Boolean) {
    val p = P.c
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.size(58.dp).clip(shape).border(1.5.dp, if (isOpen) p.gold else p.border, shape), contentAlignment = Alignment.Center) {
        val days = remember(month, driven, today) { TripMonths.calendar(month, driven, today) }
        val first = TripMonths.firstColumn(month)
        val rows = (first + days.size + 6) / 7
        Canvas(Modifier.width(50.dp).height((rows * 7.5 - 2.5).dp)) {
            days.forEachIndexed { i, d ->
                val color = when (d) { TripMonths.Day.DRIVEN -> p.gold; TripMonths.Day.IDLE -> p.muted.copy(alpha = 0.45f); TripMonths.Day.AHEAD -> p.border }
                val at = first + i
                drawCircle(color, 2.5.dp.toPx(), Offset((at % 7 * 7.5 + 2.5).dp.toPx(), (at / 7 * 7.5 + 2.5).dp.toPx()))
            }
        }
    }
}

/** Square tile: icon in the corner, label beside it, the number large. */
@Composable
private fun Tile(icon: ImageVector, label: String, value: String, unit: String?, modifier: Modifier, lit: Boolean = false) {
    val p = P.c
    val edge by androidx.compose.animation.animateColorAsState(if (lit) p.active else p.border, tween(400), label = "edge")
    val shape = RoundedCornerShape(14.dp)
    BoxWithConstraints(modifier.aspectRatio(1f).clip(shape).background(p.surface.copy(alpha = if (p.dark) 0.55f else 0.7f)).border(1.dp, edge, shape)) {
        val corner = maxWidth * 0.34f
        Box(Modifier.size(corner).clip(RoundedCornerShape(bottomEnd = 14.dp)).background(p.text.copy(alpha = 0.09f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = p.active, modifier = Modifier.size(20.dp))
        }
        Box(Modifier.align(Alignment.TopEnd).height(corner).padding(end = 9.dp, start = corner + 2.dp), contentAlignment = Alignment.CenterEnd) {
            app.plumen.ui.FitTxt(label, 13, at = Alignment.CenterEnd)
        }
        // A long number gets smaller, so that it always fits.
        val room = (maxWidth - 18.dp - if (unit != null) 13.dp else 0.dp).value / LocalDensity.current.fontScale
        val size = minOf(28f, room / roughWidth(value)).toInt()
        Row(Modifier.align(Alignment.CenterEnd).padding(top = corner / 3, end = 9.dp)) {
            Txt(value, size = size, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
            if (unit != null) Txt(" $unit", size = 12, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
    }
}

/** Rough width of a number in units of its font size. */
internal fun roughWidth(s: String): Float = s.sumOf { c -> (if (c.isLetterOrDigit() || c == '\u2248' || c == '–' || c == '€' || c == '£') 0.6 else 0.29) }.toFloat()
