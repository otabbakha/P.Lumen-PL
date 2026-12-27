package app.plumen.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.domain.ChargeSections
import app.plumen.ui.Fmt
import app.plumen.ui.P
import app.plumen.ui.Txt
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * How a charge went: the battery with a green field for each part in which energy went in and a gap
 * for each pause, and below it the same with times and power. A fast charge is a line over the level
 * instead, because its power really sinks. [limit] only while the car [running] still charges.
 */
@Composable
internal fun ChargeBar(course: ChargeSections.Course, running: Boolean, limit: Int?) {
    val p = P.c
    val sections = course.sections; val steps = course.steps
    val resumed = course.resumed.takeIf { running }
    app.plumen.ui.Card(padding = 14.dp) {
        if (steps.isNotEmpty()) PowerLine(steps)
        else {
            Bar(sections, running && resumed == null, limit?.takeIf { running && it > sections.last().levelTo && it < 100 })
            Spacer(Modifier.height(10.dp))
            if (sections.size >= 5) {
                val pauses = course.pauses
                Txt(stringResource(R.string.charge_sections, sections.size, Fmt.about(pauses, if (pauses >= 3600) 30 else 5)), size = 13, weight = FontWeight.SemiBold)
            } else SectionList(sections, running, resumed)
        }
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(if (steps.isNotEmpty()) R.string.charge_worked_out_line else R.string.charge_worked_out), size = 12, color = p.dim)
    }
}

/** "12:05 AM" stays in one line. */
private fun clock(ts: Long) = Fmt.time(ts).replace(' ', '\u00a0')
private fun percent(v: Double) = Fmt.n(v) + "\u00a0%"

@Composable
private fun SectionList(sections: List<ChargeSections.Section>, running: Boolean, resumed: Long?) {
    val p = P.c
    val now = stringResource(R.string.charge_now)
    val times = sections.mapIndexed { i, s -> clock(s.from) + " – " + if (running && resumed == null && i == sections.lastIndex) now else clock(s.to) } +
        listOfNotNull(resumed?.let { clock(it) + " – " + now })
    // With one section the level stands right above.
    val levels = sections.map { if (sections.size > 1) Fmt.n(it.levelFrom) + " → " + percent(it.levelTo) else null }
    val powers = sections.map { s -> s.kw?.let(Fmt::aboutKw) }
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = 13.sp, letterSpacing = 0.sp))
    val density = LocalDensity.current
    fun widest(texts: List<String?>, weight: FontWeight) = with(density) {
        (texts.filterNotNull().maxOfOrNull { measurer.measure(it, style.merge(TextStyle(fontWeight = weight)), softWrap = false, maxLines = 1).size.width } ?: 0).toDp()
    }
    val time = widest(times, FontWeight.SemiBold) + 2.dp; val level = widest(levels, FontWeight.Normal) + 2.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Where it is too narrow for all three, the levels stand below the times.
        val below = 18.dp + time + 14.dp + level + 10.dp + widest(powers, FontWeight.Normal) > maxWidth
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            times.forEachIndexed { i, text ->
                if (i > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.width(8.dp).height(14.dp)) { dashes(p.muted, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height)) }
                    Spacer(Modifier.width(10.dp))
                    Txt(stringResource(R.string.charge_pause, Fmt.about((sections.getOrNull(i)?.from ?: resumed!!) - sections[i - 1].to, 5)), size = 13, color = p.muted)
                }
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(8.dp)) { drawCircle(p.green) }
                        Spacer(Modifier.width(10.dp))
                        Txt(text, size = 13, weight = FontWeight.SemiBold, modifier = if (below) Modifier.weight(1f) else Modifier.width(time))
                        if (!below) {
                            Spacer(Modifier.width(14.dp))
                            Txt(levels.getOrNull(i).orEmpty(), size = 13, color = p.muted, modifier = Modifier.weight(1f), maxLines = 1)
                        }
                        powers.getOrNull(i)?.let { Spacer(Modifier.width(8.dp)); Txt(it, size = 13, maxLines = 1) }
                    }
                    if (below) levels.getOrNull(i)?.let { Txt(it, size = 13, color = p.muted, modifier = Modifier.padding(start = 18.dp)) }
                }
            }
        }
    }
}

private fun DrawScope.dashes(color: Color, from: Offset, to: Offset) =
    drawLine(color, from, to, 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())))

@Composable
private fun Bar(sections: List<ChargeSections.Section>, running: Boolean, limit: Int?) {
    val p = P.c
    val from = sections.first().levelFrom; val to = sections.last().levelTo
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp))
    val strong = style.merge(TextStyle(fontWeight = FontWeight.SemiBold))
    val first = measurer.measure(percent(from), strong); val last = measurer.measure(percent(to), strong)
    val zero = measurer.measure("0", style); val full = measurer.measure("100\u00a0%", style)
    val stop = limit?.let { measurer.measure("$it\u00a0%", style) }
    val pulse = if (running) rememberInfiniteTransition(label = "now").animateFloat(1f, 0.35f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "now").let { { it.value } } else { { 1f } }
    val said = Fmt.n(from) + " → " + percent(to)
    val textHeight = with(LocalDensity.current) { first.size.height.toDp() }
    Canvas(Modifier.fillMaxWidth().height(8.dp + 28.dp + 10.dp + textHeight).clearAndSetSemantics { contentDescription = said }) {
        val top = 8.dp.toPx(); val h = 28.dp.toPx(); val w = size.width; val line = 2.dp.toPx()
        val inset = 4.dp.toPx(); val half = 2.5.dp.toPx()
        fun x(level: Double) = inset + (w - 2 * inset) * (level / 100).toFloat().coerceIn(0f, 1f)
        fun field(a: Float, b: Float, color: Color, alpha: Float) {
            val r = CornerRadius(5.dp.toPx())
            drawRoundRect(color, Offset(a, top + inset), Size(b - a, h - 2 * inset), r, alpha = alpha)
        }
        drawRoundRect(p.border, Offset(line / 2, top + line / 2), Size(w - line, h - line), CornerRadius(9.dp.toPx()), Stroke(line))
        if (x(from) - half > inset) field(inset, x(from) - half, p.muted, 0.22f)
        sections.forEachIndexed { i, s ->
            val a = x(s.levelFrom) + (if (i > 0) half else 0f)
            val b = max(x(s.levelTo) - (if (i < sections.lastIndex) half else 0f), a + 3.dp.toPx())
            field(a, b, p.green, 0.3f)
            // The border lies inside the field, so that the gaps stay as wide as they are.
            val edge = minOf(line, (b - a) / 2)
            drawRoundRect(p.green, Offset(a + edge / 2, top + inset + edge / 2), Size(b - a - edge, h - 2 * inset - edge), CornerRadius(4.dp.toPx()), Stroke(edge))
            if (i < sections.lastIndex) dashes(p.muted, Offset(x(s.levelTo), top - 5.dp.toPx()), Offset(x(s.levelTo), top + h + 5.dp.toPx()))
        }
        if (limit != null) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            drawRoundRect(p.green, Offset(x(to), top + inset), Size(x(limit.toDouble()) - x(to), h - 2 * inset), CornerRadius(5.dp.toPx()), Stroke(1.5.dp.toPx(), pathEffect = dash), alpha = 0.5f)
            drawLine(p.active, Offset(x(limit.toDouble()), top - 7.dp.toPx()), Offset(x(limit.toDouble()), top + h + 7.dp.toPx()), 1.5.dp.toPx(), pathEffect = dash)
        }
        drawCircle(p.green, 3.5.dp.toPx(), Offset(x(to), top + h / 2), alpha = pulse())
        // Start and end always; the others only where they do not touch them.
        val y = top + h + 10.dp.toPx(); val gap = 8.dp.toPx()
        fun centered(t: TextLayoutResult, level: Double) = (x(level) - t.size.width / 2f).coerceIn(0f, w - t.size.width)
        var a = centered(first, from); var b = centered(last, to)
        val missing = a + first.size.width + gap - b
        if (missing > 0) { a = (a - missing / 2).coerceAtLeast(0f); b = (a + first.size.width + gap).coerceAtMost(w - last.size.width); a = minOf(a, b - gap - first.size.width) }
        drawText(first, p.text, Offset(a, y)); drawText(last, p.text, Offset(b, y))
        var right = b + last.size.width
        if (stop != null) {
            val l = max(centered(stop, limit.toDouble()), right + gap)
            if (l + stop.size.width <= w) { drawText(stop, p.active, Offset(l, y)); right = l + stop.size.width }
        }
        if (zero.size.width + gap <= a) drawText(zero, p.muted, Offset(0f, y))
        if (right + gap <= w - full.size.width) drawText(full, p.muted, Offset(w - full.size.width, y))
    }
}

/**
 * Power over the level, each piece in the middle of its levels. A tap or a finger moved sideways picks
 * the piece below it and shows its power, levels and times; a second tap on it shows the highest power again.
 */
@Composable
private fun PowerLine(steps: List<ChargeSections.Step>) {
    val p = P.c
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp))
    val strong = style.merge(TextStyle(fontWeight = FontWeight.SemiBold))
    val from = steps.first().levelFrom; val to = steps.last().levelTo
    val best = steps.maxBy { it.kw }
    val top = ChargeSections.top(best.kw)
    val low = floor(from / 10) * 10; val high = max(ceil(to / 10) * 10, low + 10)
    val zero = measurer.measure("0", style); val max = measurer.measure("$top\u00a0kW", style)
    val first = measurer.measure(percent(from), strong); val last = measurer.measure(percent(to), strong)
    val most = measurer.measure(Fmt.aboutKw(best.kw), strong)
    val said = Fmt.n(from) + " → " + percent(to) + ", " + Fmt.aboutKw(best.kw)
    // The start of the piece, so that it stays picked when the charge goes on.
    var pick by remember { mutableStateOf<Double?>(null) }
    val picked = steps.firstOrNull { it.levelFrom == pick }
    fun levels(s: ChargeSections.Step) = Fmt.n(s.levelFrom) + "–" + percent(s.levelTo)
    fun times(s: ChargeSections.Step) = clock(s.from) + "–" + clock(s.to)
    val density = LocalDensity.current
    val textHeight = with(density) { first.size.height.toDp() }
    val height = textHeight * 2 + 118.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inset = with(density) { 4.dp.toPx() }
        val w = constraints.maxWidth - max.size.width - 2 * inset
        fun x(level: Double) = inset + (w - 2 * inset) * ((level - low) / (high - low)).toFloat()
        fun at(px: Float) = steps.firstOrNull { px < x(it.levelTo) } ?: steps.last()
        val find by rememberUpdatedState(::at)
        val detail = picked?.let { s ->
            fun line(more: String) = measurer.measure(buildAnnotatedString {
                withStyle(SpanStyle(p.text, fontWeight = FontWeight.SemiBold)) { append(Fmt.aboutKw(s.kw)) }
                withStyle(SpanStyle(p.muted)) { append(more) }
            }, style, softWrap = false, maxLines = 1)
            val short = " · " + levels(s)
            line(short + " · " + times(s)).takeIf { it.size.width <= w } ?: line(short)
        }
        Canvas(
            Modifier.fillMaxWidth().height(height)
                .pointerInput(Unit) { detectTapGestures { o -> find(o.x).levelFrom.let { pick = if (pick == it) null else it } } }
                .pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { pick = find(it.x).levelFrom }) { change, _ -> change.consume(); pick = find(change.position.x).levelFrom } }
                .clearAndSetSemantics { contentDescription = said },
        ) {
            val t = most.size.height + 8.dp.toPx(); val h = 100.dp.toPx()
            fun y(kw: Double) = t + h * (1 - kw / top).toFloat()
            drawLine(p.border, Offset(0f, y(0.0)), Offset(w, y(0.0)), 1.dp.toPx())
            drawLine(p.border, Offset(0f, y(top.toDouble())), Offset(w, y(top.toDouble())), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())))
            drawText(zero, p.muted, Offset(size.width - max.size.width, y(0.0) - zero.size.height / 2f))
            drawText(max, p.muted, Offset(size.width - max.size.width, y(top.toDouble()) - max.size.height / 2f))
            if (picked != null) drawRect(p.green, Offset(x(picked.levelFrom), t), Size(x(picked.levelTo) - x(picked.levelFrom), h), alpha = 0.16f)
            val points = listOf(Offset(x(from), y(steps.first().kw))) + steps.map { Offset(x((it.levelFrom + it.levelTo) / 2), y(it.kw)) } + Offset(x(to), y(steps.last().kw))
            val path = Path().apply { points.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(Path().apply { addPath(path); lineTo(x(to), y(0.0)); lineTo(x(from), y(0.0)); close() }, p.green, alpha = 0.14f)
            drawPath(path, p.green, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(p.green, 3.5.dp.toPx(), points.last())
            fun over(text: TextLayoutResult, s: ChargeSections.Step) = (x((s.levelFrom + s.levelTo) / 2) - text.size.width / 2f).coerceIn(0f, (w - text.size.width).coerceAtLeast(0f))
            if (picked != null && detail != null) {
                val o = Offset(x((picked.levelFrom + picked.levelTo) / 2), y(picked.kw))
                drawLine(p.green, o, Offset(o.x, y(0.0)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))
                drawCircle(p.card, 5.dp.toPx(), o)
                drawCircle(p.green, 5.dp.toPx() - 1.25.dp.toPx(), o, style = Stroke(2.5.dp.toPx()))
                drawText(detail, topLeft = Offset(over(detail, picked), t - detail.size.height - 3.dp.toPx()))
            } else {
                // Not across the dashed line, but above it.
                var above = y(best.kw) - most.size.height - 5.dp.toPx()
                if (above < t + 3.dp.toPx()) above = minOf(above, t - most.size.height - 3.dp.toPx())
                drawText(most, p.text, Offset(over(most, best), above))
            }
            val a = (x(from) - first.size.width / 2f).coerceAtLeast(0f)
            val b = (x(to) - last.size.width / 2f).coerceAtMost(size.width - last.size.width)
            drawText(first, p.text, Offset(a, y(0.0) + 8.dp.toPx()))
            if (b >= a + first.size.width + 8.dp.toPx()) drawText(last, p.text, Offset(b, y(0.0) + 8.dp.toPx()))
        }
        // For screen readers each piece by itself; a finger goes through to the line.
        steps.forEach { s ->
            val text = Fmt.aboutKw(s.kw) + ", " + levels(s) + ", " + times(s)
            Spacer(
                Modifier.offset { IntOffset(x(s.levelFrom).toInt(), 0) }.width(with(density) { (x(s.levelTo) - x(s.levelFrom)).toDp() }).height(height)
                    .semantics { contentDescription = text; selected = s === picked; onClick { pick = s.levelFrom; true } },
            )
        }
    }
}
