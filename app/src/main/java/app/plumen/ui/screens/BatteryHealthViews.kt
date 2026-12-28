package app.plumen.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.zIndex
import app.plumen.R
import app.plumen.domain.BatteryHealth
import app.plumen.domain.Capacity
import app.plumen.domain.HealthForAge
import app.plumen.domain.Stats
import app.plumen.ui.Chip
import app.plumen.ui.FitTxt
import app.plumen.ui.Fmt
import app.plumen.ui.HealthSound
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Sheet
import app.plumen.ui.SheetLine
import app.plumen.ui.Txt
import app.plumen.ui.rememberAnimationsOff
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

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

/** A battery lying on its side, filled to [fill], with [content] in its middle. [inside] draws in the filling. */
@Composable
private fun HealthCapsule(fill: Float, modifier: Modifier, line: Dp, gap: Dp, inside: DrawScope.(filling: Rect) -> Unit = {}, content: @Composable () -> Unit) {
    val p = P.c
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val w = line.toPx(); val inset = w + gap.toPx(); val inner = size.height - 2 * inset
            drawRoundRect(p.muted, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius((size.height - w) / 2), Stroke(w))
            val full = (size.width - 2 * inset) * fill.coerceIn(0f, 1f)
            if (full <= 0f) return@Canvas
            val corner = CornerRadius(minOf(inner, full) / 2)
            drawRoundRect(p.active, Offset(inset, inset), Size(full, inner), corner)
            val filling = Rect(inset, inset, inset + full, inset + inner)
            clipPath(Path().apply { addRoundRect(RoundRect(filling, corner)) }) { inside(filling) }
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
            Words(
                stringResource(if (h.byResistance) R.string.soh_explain_resistance else R.string.soh_explain, Fmt.day(Stats.date(h.at))),
                size = 13, color = p.muted,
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

/** A centred text of several lines, set a little closer than elsewhere. */
@Composable
private fun Words(text: String, size: Int, color: Color) =
    Text(text, color = color, fontSize = size.sp, lineHeight = (size * 1.45f).sp, letterSpacing = 0.sp, textAlign = TextAlign.Center)

/** What happens in the first seconds of the popup; all times in seconds since it opened. */
private object Show {
    const val FILL = 1.1f
    private const val BEAT = 1.2f

    fun fill(t: Float) = Glide.transform((t / FILL).coerceIn(0f, 1f))
    fun count(t: Float) = t.coerceIn(0f, 1f)

    /** Size of the heart: three times a double beat. */
    fun beat(t: Float): Float {
        val since = t - FILL
        if (since < 0f || since >= 3 * BEAT) return 1f
        val at = since % BEAT / BEAT
        fun peak(center: Float, by: Float) = by * (1 - (kotlin.math.abs(at - center) / 0.15f)).coerceAtLeast(0f)
        return 1f + peak(0.15f, 0.35f) + peak(0.45f, 0.22f)
    }

    class Bubble(r: Random) {
        val x = 0.02f + r.nextFloat() * 0.92f
        val size = 4f + r.nextFloat() * 7f
        val drift = r.nextFloat() * 16f - 8f
        val rise = 30f + r.nextFloat() * 40f
        val time = 1.2f + r.nextFloat() * 1.4f
        val start = 1f + r.nextFloat() * 1.6f
    }

    class Heart(r: Random) {
        private val angle = r.nextFloat() * 2 * PI.toFloat()
        private val far = 1f + r.nextFloat() * 0.5f
        val dx = cos(angle) * 95f * far
        val dy = sin(angle) * 48f * far
        val scale = 0.7f + r.nextFloat() * 0.8f
        val start = 1.1f + r.nextFloat() * 1.4f
    }

    const val HEART_TIME = 1.6f

    fun easeOut(t: Float) = 1 - (1 - t) * (1 - t)
}

/** The battery fills while the number counts up; then bubbles rise in it, the heart beats three times and small hearts fly out all around. */
@Composable
private fun BigBattery(pct: Double) {
    val p = P.c
    val still = rememberAnimationsOff()
    val time = remember { mutableFloatStateOf(0f) }
    val bubbles = remember { List(24) { Show.Bubble(Random) } }
    val hearts = remember { List(14) { Show.Heart(Random) } }
    if (!still) {
        val context = LocalContext.current
        val sound = remember { HealthSound(context.applicationContext) }
        DisposableEffect(Unit) { onDispose { sound.stop() } }
        LaunchedEffect(Unit) {
            val from = withFrameNanos { it }
            sound.play()
            while (true) withFrameNanos { time.floatValue = (it - from) / 1e9f }
        }
    }
    val fill by remember { derivedStateOf { if (still) 1f else Show.fill(time.floatValue) } }
    val number by remember { derivedStateOf { if (still) pct.roundToInt() else (pct * Show.count(time.floatValue)).roundToInt() } }
    // As a path: a painter keeps one picture of its icon, so hearts of several sizes in one frame would spoil each other.
    val heart = remember { PathParser().parsePathString(Ic.HEART).toPath() }
    val said = Fmt.pct(pct)
    Box(Modifier.zIndex(1f).drawWithContent {
        drawContent()
        val t = time.floatValue
        hearts.forEach { h ->
            val at = (t - h.start) / Show.HEART_TIME
            if (at <= 0f || at >= 1f) return@forEach
            val way = Show.easeOut(at)
            val side = 10.dp.toPx() * (0.3f + (h.scale - 0.3f) * way)
            val left = center.x + h.dx.dp.toPx() * way - side / 2
            val top = center.y + h.dy.dp.toPx() * way - side / 2
            withTransform({
                translate(left, top)
                scale(side / Ic.HEART_BOX, side / Ic.HEART_BOX, pivot = Offset.Zero)
            }) { drawPath(heart, p.active, alpha = if (at < 0.25f) at / 0.25f else (1 - at) / 0.75f) }
        }
    }) {
        HealthCapsule(
            (pct / 100).toFloat() * fill, Modifier.size(150.dp, 64.dp).clearAndSetSemantics { contentDescription = said }, line = 2.dp, gap = 3.dp,
            inside = { filling ->
                val t = time.floatValue
                bubbles.forEach { b ->
                    val since = t - b.start
                    if (since <= 0f) return@forEach
                    val at = since % b.time / b.time
                    val way = Show.easeOut(at)
                    val r = b.size.dp.toPx() / 2 * (0.6f + 0.5f * way)
                    val c = Offset(filling.left + filling.width * b.x + b.drift.dp.toPx() * way, filling.bottom + 4.dp.toPx() - b.rise.dp.toPx() * way)
                    val seen = if (at < 0.2f) at / 0.2f * 0.9f else 0.9f * (1 - at) / 0.8f
                    drawCircle(p.background, r, c, alpha = 0.55f * seen, style = Stroke(1.2.dp.toPx()))
                    drawCircle(Color.White, r * 0.3f, c - Offset(r * 0.3f, r * 0.3f), alpha = 0.55f * seen)
                }
            },
        ) {
            Icon(Ic.heartFull, null, tint = p.background, modifier = Modifier.size(22.dp).graphicsLayer { val s = Show.beat(time.floatValue); scaleX = s; scaleY = s })
            Spacer(Modifier.width(6.dp))
            Num(Fmt.n(number.toDouble()), 28.dp, FontWeight.Bold)
            Spacer(Modifier.width(4.dp))
            Num("%", 15.dp, FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Comparison(c: HealthForAge, byResistance: Boolean, onChange: () -> Unit) {
    val p = P.c
    HealthScale(c)
    Spacer(Modifier.height(8.dp))
    val verdict = when (c.verdict) {
        HealthForAge.Verdict.BETTER -> stringResource(R.string.soh_better)
        HealthForAge.Verdict.TYPICAL -> stringResource(R.string.soh_typical)
        HealthForAge.Verdict.BELOW -> stringResource(R.string.soh_below)
        HealthForAge.Verdict.UNKNOWN -> ""
    }
    val sentence = if (verdict.isEmpty()) stringResource(R.string.soh_oldest, Fmt.pct(c.typical))
        else stringResource(R.string.soh_for_age, verdict, yearsText(c.years), Fmt.pct(c.typical))
    Text(
        buildAnnotatedString {
            append(sentence)
            val at = sentence.indexOf(verdict)
            if (verdict.isNotEmpty() && at >= 0) addStyle(SpanStyle(color = p.active, fontWeight = FontWeight.SemiBold), at, at + verdict.length)
        },
        color = p.text, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(8.dp))
    // Easier to read where the comparison is weaker.
    if (byResistance) Words(stringResource(R.string.soh_source_resistance), size = 12, color = p.muted)
    else Words(stringResource(R.string.soh_source), size = 11, color = p.dim)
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
    Words(stringResource(R.string.soh_ask_age, Fmt.pct(pct)), size = 14, color = P.c.text)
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

/** What the battery holds, in the service sheet. [own]: the size typed in under Settings, 0 without one. */
@Composable
internal fun CapacityRow(own: Double, capacity: Capacity?, onOpen: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SheetLine(stringResource(R.string.usable_capacity), capacityText(own, capacity) ?: "–", icon = Ic.battery) }
        Spacer(Modifier.width(6.dp))
        Icon(Ic.chevron, null, tint = P.c.dim, modifier = Modifier.size(18.dp))
    }

private fun capacityText(own: Double, capacity: Capacity?): String? =
    if (own > 0) Fmt.kwh(own, if (own % 1 == 0.0) 0 else 1) else capacity?.let { Fmt.aboutKwh(it.kwh) }

/** Where the usable capacity comes from, or what is missing for it. */
@Composable
internal fun CapacitySheet(own: Double, capacity: Capacity?, onDismiss: () -> Unit) =
    Sheet(stringResource(R.string.usable_capacity), onDismiss) { CapacityInfo(own, capacity, onDismiss) }

@Composable
internal fun CapacityInfo(own: Double, capacity: Capacity?, onDismiss: () -> Unit) {
    val p = P.c
    Column {
        Column(Modifier.fillMaxWidth()) {
            capacityText(own, capacity)?.let {
                FitTxt(it, size = 34, weight = FontWeight.SemiBold, at = Alignment.CenterStart, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
            if (own > 0) Txt(stringResource(R.string.size_note_own, Fmt.kwh(own)), size = 14, color = p.muted)
            else if (capacity == null) Txt(stringResource(R.string.capacity_none), size = 14, color = p.muted)
            else {
                Txt(stringResource(if (capacity.wallbox) R.string.capacity_text_wallbox else R.string.capacity_text, chargesText(capacity.charges)), size = 14, color = p.muted)
                Spacer(Modifier.height(10.dp))
                Txt(stringResource(R.string.capacity_note), size = 14, color = p.muted)
            }
        }
        Spacer(Modifier.height(18.dp))
        PButton(stringResource(R.string.ok), Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}
