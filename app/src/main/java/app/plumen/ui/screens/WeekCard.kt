package app.plumen.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.ui.ChipFlow
import app.plumen.ui.Fmt
import app.plumen.ui.P
import app.plumen.ui.Txt
import java.time.LocalDate

/**
 * The week card shared by Trips and All charges: week badge (gold while open), dates, chips, the
 * week's total with small bars per day (strongest day gold), and a body that opens and closes softly.
 */
@Composable
internal fun WeekCardShell(
    week: Int, from: LocalDate, to: LocalDate, isOpen: Boolean, onToggle: () -> Unit,
    total: String, perDay: List<Double>,
    chips: @Composable () -> Unit,
    below: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val p = P.c
    val maxDay = perDay.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).background(p.card)
            .border(1.dp, p.border.copy(alpha = 0.6f), shape),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(interactionSource = none, indication = null, onClick = onToggle).padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            WeekBadge(week, isOpen)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Txt(if (from == to) Fmt.shortDate(from) else Fmt.shortDate(from) + " – " + Fmt.shortDate(to), size = 15, weight = FontWeight.SemiBold, maxLines = 1)
                        Spacer(Modifier.height(5.dp))
                        ChipFlow { chips() }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Txt(total, size = 19, weight = FontWeight.SemiBold, maxLines = 1)
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.height(22.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                            val top = perDay.indexOf(perDay.maxOrNull())
                            perDay.forEachIndexed { i, v ->
                                Box(
                                    Modifier.width(5.dp).fillMaxHeight((v / maxDay).toFloat().coerceIn(0.12f, 1f))
                                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                                        .background(if (i == top && v > 0) p.gold else p.muted.copy(alpha = 0.45f)),
                                )
                            }
                        }
                    }
                }
                below?.invoke()
            }
        }
        // Opens and closes softly: the card grows/shrinks and the content fades in/out.
        androidx.compose.animation.AnimatedVisibility(
            isOpen,
            enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(350, easing = androidx.compose.animation.core.FastOutSlowInEasing)) +
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300, delayMillis = 60)),
            exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing)) +
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
        ) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp)) { body() }
        }
    }
}

/** Week badge: label and number close together in the middle; gold border while the week is open. */
@Composable
internal fun WeekBadge(week: Int, isOpen: Boolean) {
    val p = P.c
    Column(
        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).border(1.5.dp, if (isOpen) p.gold else p.border, RoundedCornerShape(14.dp)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        // Lines only as tall as the text, so label and number sit close together in the middle.
        val tight = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
        )
        androidx.compose.material3.Text(
            stringResource(R.string.week_label).uppercase(), color = p.dim, maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(fontSize = 8.sp, lineHeight = 9.sp, letterSpacing = 0.8.sp, lineHeightStyle = tight),
        )
        Spacer(Modifier.height(2.dp))
        androidx.compose.material3.Text(
            week.toString(), color = p.text, maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, lineHeightStyle = tight),
        )
    }
}

/** Day heading inside an open week, e.g. "SUNDAY, 20 DEC". */
@Composable
internal fun DayLabel(day: LocalDate) {
    Txt(
        day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMM", java.util.Locale.getDefault())).uppercase(),
        size = 11, color = P.c.dim, weight = FontWeight.SemiBold, letter = 0.8f,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 2.dp),
    )
}

@Composable
internal fun WeekChip(text: String, dot: Color? = null) {
    val p = P.c
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, p.border, RoundedCornerShape(10.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(4.dp))
        }
        Txt(text, size = 11, color = p.muted, maxLines = 1)
    }
}

/** "1 charge" / "N charges" (and the same for trips), so a single item reads naturally. */
@Composable
internal fun chargesText(n: Int) = if (n == 1) stringResource(R.string.one_charge) else stringResource(R.string.n_charges, n)

@Composable
internal fun tripsText(n: Int) = if (n == 1) stringResource(R.string.one_trip) else stringResource(R.string.n_trips, n)
