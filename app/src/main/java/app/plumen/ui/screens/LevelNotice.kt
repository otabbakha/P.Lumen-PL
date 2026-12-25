package app.plumen.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.domain.LevelUse
import app.plumen.ui.Card
import app.plumen.ui.Fmt
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.rememberAnimationsOff

/** Said once: new trips are worked out from the battery level. [older]: opens the preview for those from before; null without any. */
@Composable
internal fun LevelNotice(example: LevelUse.Example?, active: Boolean, older: (() -> Unit)?, onClose: () -> Unit) {
    Card(padding = 14.dp) {
        if (example != null) { LevelPicture(example, active); Spacer(Modifier.height(12.dp)) }
        Txt(stringResource(R.string.level_title), size = 15, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Txt(stringResource(R.string.level_text), size = 13, color = P.c.muted)
        Spacer(Modifier.height(12.dp))
        val buttons: @Composable (Modifier) -> Unit = { m ->
            if (older != null) PButton(stringResource(R.string.level_older), m, compact = true, onClick = older)
            PButton(stringResource(R.string.ok), m, compact = true, main = true, onClick = onClose)
        }
        val measurer = rememberTextMeasurer()
        val style = LocalTextStyle.current.merge(TextStyle(fontSize = 13.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold))
        val words = stringResource(R.string.level_older)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Below each other when the words would be cut side by side.
            val wide = with(LocalDensity.current) { measurer.measure(words, style, softWrap = false, maxLines = 1).size.width.toDp() } + 18.dp
            if (older != null && wide > (maxWidth - 8.dp) / 2) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.fillMaxWidth()) }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.weight(1f)) }
        }
    }
}

/** The battery size has to be learned first: how many of the three charges are done. */
@Composable
internal fun LevelLearning(left: Int) {
    val p = P.c
    Card(padding = 14.dp) {
        Txt(stringResource(R.string.level_learn_title), size = 15, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Txt(stringResource(R.string.level_learn_text), size = 13, color = p.muted)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { i ->
                Box(Modifier.padding(end = 6.dp).size(9.dp).clip(CircleShape).then(if (i < 3 - left) Modifier.background(p.active) else Modifier.border(1.5.dp, p.active, CircleShape)))
            }
            Spacer(Modifier.width(4.dp))
            Txt(if (left == 1) stringResource(R.string.level_left_one) else stringResource(R.string.level_left, left), size = 13, color = p.muted)
        }
    }
}

/** How a trip was worked out from the level with [sizeKwh]; [left]: charges until the size is learned. */
@Composable
internal fun LevelSheet(sizeKwh: Double, left: Int, onDismiss: () -> Unit) = Sheet(stringResource(R.string.level_how_title), onDismiss) { LevelHow(sizeKwh, left, onDismiss) }

@Composable
internal fun LevelHow(sizeKwh: Double, left: Int, onDismiss: () -> Unit) {
    val p = P.c
    Column(Modifier.fillMaxWidth()) {
        Txt(stringResource(R.string.level_how_text, Fmt.n(sizeKwh) + "\u00a0kWh"), size = 14, color = p.muted)
        if (left > 0) {
            Spacer(Modifier.height(10.dp))
            Txt(stringResource(R.string.level_how_more, if (left == 1) stringResource(R.string.level_more_one) else stringResource(R.string.level_more, left)), size = 14, color = p.muted)
        }
        Spacer(Modifier.height(18.dp))
        PButton(stringResource(R.string.ok), Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

/** Seconds of the whole picture; the steps below are seconds in it too. */
private const val LENGTH = 3.2f

private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
private fun soft(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - (2 - 2 * x).let { it * it * it } / 2
private fun out(x: Float) = 1 - (1 - x).let { it * it * it }

/**
 * A trip of the user: a beam of light looks at the battery, its level sinks, and the energy goes
 * from the reported to the real value. Runs once when it can be seen first, then the end stays.
 */
@Composable
private fun LevelPicture(e: LevelUse.Example, active: Boolean) {
    val still = rememberAnimationsOff()
    var played by rememberSaveable { mutableStateOf(false) }
    val time = remember { Animatable(if (played || still) LENGTH else 0f) }
    LaunchedEffect(active) {
        if (!active || time.value >= LENGTH) return@LaunchedEffect
        played = true
        time.animateTo(LENGTH, tween(((LENGTH - time.value) * 1000).toInt(), easing = LinearEasing))
    }
    LevelPicture(e) { time.value }
}

@Composable
internal fun LevelPicture(e: LevelUse.Example, time: () -> Float) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    val drop = "\u2212\u00a0" + Fmt.n(e.from - e.to) + "\u00a0%"
    val said = stringResource(R.string.level_picture, Fmt.n(e.from) + "\u00a0%", Fmt.n(e.to) + "\u00a0%", Fmt.kwh(e.reportedKwh), Fmt.kwh(e.kwh))
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    val small = base.merge(TextStyle(fontSize = 11.sp, letterSpacing = 0.sp, fontFeatureSettings = "tnum"))
    val strong = base.merge(TextStyle(fontSize = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold))
    val number = base.merge(TextStyle(fontSize = 24.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
    fun percent(v: Double) = Fmt.n(v) + "\u00a0%"
    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.border, shape).clearAndSetSemantics { contentDescription = said }.padding(horizontal = 12.dp, vertical = 8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            fun wide(text: String, style: TextStyle) = with(density) { measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toDp() }
            val label = maxOf(wide(percent(e.from), small), wide(percent(e.to), small))
            val lineHeight = with(density) { measurer.measure("0", small).size.height.toDp() }
            val minus = wide(drop, strong)
            val left = 64.dp + label + 10.dp + minus + 12.dp + 38.dp
            val value = maxOf(wide("\u2248\u00a0" + Fmt.n(e.kwh, 1), number), wide(Fmt.kwh(e.reportedKwh), small))
            // With a large font the energy stands below the battery.
            val below = left + value + 8.dp > maxWidth
            val picture: @Composable () -> Unit = {
                Canvas(Modifier.width(minOf(left, maxWidth)).height(maxOf(78.dp, lineHeight * 2 + 44.dp))) {
                    val t = time()
                    fun d(v: Float) = v.dp.toPx()
                    val x = d(8f); val y = d(11f); val w = d(34f); val h = size.height - d(20f)
                    val line = d(2f)
                    val seen = part(t, 0f, 0.3f)
                    val level = (e.from - (e.from - e.to) * soft(part(t, 1.1f, 1.9f))).toFloat()
                    // The battery: a pole, the body and what is in it.
                    drawRoundRect(p.muted, Offset(x + d(11f), y - d(5f)), Size(d(12f), d(5f)), CornerRadius(d(2f)), alpha = seen)
                    drawRoundRect(p.muted, Offset(x, y), Size(w, h), CornerRadius(d(6f)), alpha = seen, style = Stroke(line))
                    val room = h - d(8f)
                    fun at(v: Float) = y + d(4f) + room * (1 - v / 100)
                    val inside = Size(w - d(8f), room * level / 100)
                    drawRoundRect(p.active, Offset(x + d(4f), at(level)), inside, CornerRadius(d(3f)), alpha = 0.16f * seen)
                    drawRoundRect(p.active, Offset(x + d(4f), at(level)), inside, CornerRadius(d(3f)), alpha = seen, style = Stroke(d(1.5f)))
                    // The beam, once from top to bottom.
                    val beam = soft(part(t, 0.3f, 1.1f))
                    if (beam > 0 && beam < 1) {
                        val by = y - d(6f) + beam * (h + d(12f))
                        drawRect(p.active, Offset(x - d(8f), by - d(8f)), Size(w + d(16f), d(16f)), alpha = 0.14f)
                        drawLine(p.active, Offset(x - d(8f), by), Offset(x + w + d(8f), by), line, StrokeCap.Round)
                    }
                    // Both levels, never on top of each other.
                    val tall = lineHeight.toPx()
                    val top = (at(e.from.toFloat()) - tall / 2).coerceIn(0f, size.height - 2 * tall)
                    val low = (at(e.to.toFloat()) - tall / 2).coerceIn(top + tall, size.height - tall)
                    val textX = d(64f)
                    drawText(measurer.measure(percent(e.from), small), p.muted, Offset(textX, top), alpha = seen)
                    drawText(measurer.measure(percent(level.toDouble()), small), p.text, Offset(textX, low), alpha = part(t, 1f, 1.2f))
                    val from = top + tall / 2; val to = low + tall / 2; val mid = (from + to) / 2
                    val shown = out(part(t, 1.9f, 2.2f))
                    drawPath(Path().apply { moveTo(d(54f), from); lineTo(d(58f), from); lineTo(d(58f), to); lineTo(d(54f), to) }, p.active, shown, Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    val dropText = measurer.measure(drop, strong)
                    val dropX = textX + label.toPx() + d(10f)
                    drawText(dropText, p.active, Offset(dropX, mid - dropText.size.height / 2), alpha = shown)
                    val go = soft(part(t, 2.2f, 2.5f))
                    // Only when the energy stands to the right of it.
                    val arrowX = dropX + minus.toPx() + d(12f); val arrowEnd = arrowX + d(36f)
                    if (!below && go > 0) drawLine(p.active, Offset(arrowX, mid), Offset(arrowX + d(36f) * go, mid), line, StrokeCap.Round)
                    if (!below && go >= 1) drawPath(Path().apply { moveTo(arrowEnd - d(5f), mid - d(5f)); lineTo(arrowEnd, mid); lineTo(arrowEnd - d(5f), mid + d(5f)) }, p.active, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            val energy: @Composable (Modifier) -> Unit = { modifier ->
                val k = out(part(time(), 2.4f, 3.2f))
                Column(modifier, horizontalAlignment = if (below) Alignment.Start else Alignment.End) {
                    Text(Fmt.kwh(e.reportedKwh), color = p.dim.copy(alpha = p.dim.alpha * k), style = small, textDecoration = TextDecoration.LineThrough, maxLines = 1)
                    Text(
                        if (k <= 0) Fmt.n(e.reportedKwh, 1) else "\u2248\u00a0" + Fmt.n(e.reportedKwh + (e.kwh - e.reportedKwh) * k, 1),
                        color = if (k >= 1) p.active else p.text, style = number, maxLines = 1,
                    )
                    Text("kWh", color = p.muted, style = small, maxLines = 1)
                }
            }
            if (below) Column { picture(); energy(Modifier.padding(top = 4.dp, bottom = 6.dp)) }
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { picture(); energy(Modifier.weight(1f)) }
        }
        Txt(stringResource(R.string.level_one_trip), size = 11, color = p.muted)
    }
}
