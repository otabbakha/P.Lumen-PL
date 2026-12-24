package app.plumen.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.plumen.R
import app.plumen.domain.BatteryHealth
import app.plumen.domain.HealthForAge
import app.plumen.domain.Stats
import app.plumen.ui.Chip
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.rememberAnimationsOff
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val Glide = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

/** The battery health at the top of the page: "SOH" and a battery filled to the value. A tap says what it means. */
@Composable
internal fun HealthBadge(h: BatteryHealth, onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(15.dp)
    val name = stringResource(R.string.soh) + ", " + Fmt.pct(h.pct)
    Row(
        Modifier.clip(shape).border(1.dp, if (p.dark) p.text.copy(alpha = .28f) else Color(0xFFC9CED5), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = name }
            .padding(start = 10.dp, end = 3.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(stringResource(R.string.soh_short), size = 13, weight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.width(7.dp))
        HealthCapsule((h.pct / 100).toFloat(), Modifier.size(54.dp, 22.dp), line = 1.3.dp, gap = 1.dp) {
            Icon(Ic.heartFull, null, tint = p.background, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(2.dp))
            Num(Fmt.n(h.pct.roundToInt().toDouble()), 13.dp, FontWeight.SemiBold)
        }
    }
}

private const val BUBBLES = 7
private const val BUBBLE_TIME = 1.8f

/** A battery lying on its side, filled to [fill], with [content] in its middle. [bubbles]: seconds since they began to rise, 0 without them. */
@Composable
private fun HealthCapsule(fill: Float, modifier: Modifier, line: Dp, gap: Dp, bubbles: () -> Float = { 0f }, content: @Composable () -> Unit) {
    val p = P.c
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val w = line.toPx(); val inset = w + gap.toPx(); val inner = size.height - 2 * inset
            drawRoundRect(p.muted, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius((size.height - w) / 2), Stroke(w))
            val full = (size.width - 2 * inset) * fill.coerceIn(0f, 1f)
            if (full <= 0f) return@Canvas
            val corner = CornerRadius(minOf(inner, full) / 2)
            drawRoundRect(p.active, Offset(inset, inset), Size(full, inner), corner)
            val time = bubbles()
            if (time > 0f) clipPath(Path().apply { addRoundRect(RoundRect(inset, inset, inset + full, inset + inner, corner)) }) {
                val r = 3.dp.toPx()
                repeat(BUBBLES) { i ->
                    val since = time - i * 0.25f
                    if (since <= 0f) return@repeat
                    val t = since % BUBBLE_TIME / BUBBLE_TIME
                    val x = inset + (size.width - 2 * inset) * (0.08f + i * 0.12f) + r
                    drawCircle(p.background, r, Offset(x, size.height - inset + r - (inner + 2 * r) * t * t), alpha = 0.35f * (1 - t))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

/** A number inside the drawn battery: it keeps its size, also with a large system font. */
@Composable
private fun Num(text: String, height: Dp, weight: FontWeight, modifier: Modifier = Modifier) {
    val size: TextUnit = with(LocalDensity.current) { height.toSp() }
    Text(text, modifier, color = P.c.background, fontSize = size, lineHeight = size, fontWeight = weight, maxLines = 1, softWrap = false)
}

/** Without a value: what will stand here once the car sends one. */
@Composable
internal fun HealthMissingSheet(onDismiss: () -> Unit) {
    Sheet(stringResource(R.string.soh), onDismiss, icon = Ic.batteryHeart) {
        Txt(stringResource(R.string.soh_missing), size = 14, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(18.dp))
        PButton(stringResource(R.string.ok), Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

/**
 * What the battery health means and how it compares with other cars of the same age.
 * [years] is null as long as the age is unknown; then the question for it stands in its place.
 */
@Composable
internal fun HealthDialog(h: BatteryHealth, years: Int?, onYears: (Int) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismiss) { HealthPopup(h, years, onYears, onDismiss) }
}

@Composable
internal fun HealthPopup(h: BatteryHealth, years: Int?, onYears: (Int) -> Unit, onDismiss: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(24.dp)
    var asking by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border, shape)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 24.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BigBattery(h.pct)
            Spacer(Modifier.height(12.dp))
            Txt(stringResource(R.string.soh), size = 17, weight = FontWeight.SemiBold, align = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Txt(
                stringResource(if (h.byResistance) R.string.soh_explain_resistance else R.string.soh_explain, Fmt.day(Stats.date(h.at))),
                size = 13, color = p.muted, align = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            if (years == null || asking) AgeQuestion(h.pct) { asking = false; onYears(it) }
            else Comparison(HealthForAge(years, h.pct), h.byResistance) { asking = true }
            Spacer(Modifier.height(14.dp))
            PButton(stringResource(R.string.ok), Modifier.fillMaxWidth(), onClick = onDismiss)
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.close, stringResource(R.string.close), tint = p.muted, modifier = Modifier.size(18.dp)) }
    }
}

/** The battery fills while the number counts up; then bubbles rise in it and the heart beats three times. */
@Composable
private fun BigBattery(pct: Double) {
    val p = P.c
    val still = rememberAnimationsOff()
    val fill = remember { Animatable(if (still) 1f else 0f) }
    val count = remember { Animatable(if (still) 1f else 0f) }
    val beat = remember { Animatable(1f) }
    val rising = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        launch { count.animateTo(1f, tween(1000, easing = LinearEasing)) }
        fill.animateTo(1f, tween(1100, easing = Glide))
        launch {
            val from = withFrameNanos { it }
            while (true) withFrameNanos { rising.floatValue = (it - from) / 1e9f }
        }
        repeat(3) {
            beat.animateTo(1f, keyframes { durationMillis = 1200; 1.35f at 180; 1f at 360; 1.22f at 540; 1f at 720 })
        }
    }
    val said = Fmt.pct(pct)
    HealthCapsule((pct / 100).toFloat() * fill.value, Modifier.size(150.dp, 64.dp).clearAndSetSemantics { contentDescription = said }, line = 2.dp, gap = 3.dp, bubbles = { rising.floatValue }) {
        Icon(Ic.heartFull, null, tint = p.background, modifier = Modifier.size(22.dp).graphicsLayer { scaleX = beat.value; scaleY = beat.value })
        Spacer(Modifier.width(6.dp))
        Num(Fmt.n((pct * count.value).roundToInt().toDouble()), 28.dp, FontWeight.Bold)
        Spacer(Modifier.width(4.dp))
        Num("%", 15.dp, FontWeight.SemiBold)
    }
}

@Composable
private fun Comparison(c: HealthForAge, byResistance: Boolean, onChange: () -> Unit) {
    val p = P.c
    HealthScale(c)
    Spacer(Modifier.height(8.dp))
    val verdict = stringResource(when (c.verdict) {
        HealthForAge.Verdict.BETTER -> R.string.soh_better
        HealthForAge.Verdict.TYPICAL -> R.string.soh_typical
        HealthForAge.Verdict.BELOW -> R.string.soh_below
    })
    val sentence = stringResource(R.string.soh_for_age, verdict, yearsText(c.years), Fmt.pct(c.typical))
    Text(
        buildAnnotatedString {
            append(sentence)
            val at = sentence.indexOf(verdict)
            if (at >= 0) addStyle(SpanStyle(color = p.active, fontWeight = FontWeight.SemiBold), at, at + verdict.length)
        },
        color = p.text, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(8.dp))
    Txt(stringResource(if (byResistance) R.string.soh_source_resistance else R.string.soh_source), size = 11, color = p.dim, align = TextAlign.Center)
    Box(Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onChange).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Txt(stringResource(R.string.soh_change_age), size = 12, color = p.muted, weight = FontWeight.SemiBold)
    }
}

/** The scale with the typical value (ring) and the car's own (dot in the active colour). */
@Composable
private fun HealthScale(c: HealthForAge) {
    val p = P.c
    val still = rememberAnimationsOff()
    val own = remember(c) { Animatable(if (still) c.place(c.pct) else 0f) }
    LaunchedEffect(c) { if (!still) own.animateTo(c.place(c.pct), tween(1000, delayMillis = 300, easing = Glide)) }
    val track = if (p.dark) p.surface else p.border
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).semantics(mergeDescendants = true) {}) {
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val h = 6.dp.toPx(); val r = 6.dp.toPx(); val y = size.height / 2
            drawRoundRect(track, Offset(0f, y - h / 2), Size(size.width, h), CornerRadius(h / 2))
            fun x(place: Float) = r + (size.width - 2 * r) * place
            val typical = Offset(x(c.place(c.typical)), y)
            drawCircle(p.card, r, typical)
            drawCircle(p.muted, r - 1.dp.toPx(), typical, style = Stroke(2.dp.toPx()))
            val dot = Offset(x(own.value), y)
            drawCircle(p.card, r + 3.dp.toPx(), dot)
            drawCircle(p.active, r, dot)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(Fmt.pct(c.scaleFrom.toDouble()), size = 11, color = p.dim)
            Txt(Fmt.pct(100.0), size = 11, color = p.dim)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgeQuestion(pct: Double, onYears: (Int) -> Unit) {
    Txt(stringResource(R.string.soh_ask_age, Fmt.pct(pct)), size = 14, align = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (y in 1..HealthForAge.OLDEST) Chip(yearsText(y), selected = false) { onYears(y) }
    }
}

/** "1 year", "3 years", "8+ years". */
@Composable
private fun yearsText(years: Int): String =
    if (years == 1) stringResource(R.string.soh_year) else stringResource(R.string.soh_years, if (years >= HealthForAge.OLDEST) "$years+" else "$years")
