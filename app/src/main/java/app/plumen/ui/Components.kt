package app.plumen.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import app.plumen.R
import kotlin.math.roundToInt

/**
 * Border rule of the design language: only the border changes.
 * Pressed/hovered = glowing silver, selected (or focused) = gold.
 */
@Composable
fun Modifier.plumenBorder(interaction: MutableInteractionSource, selected: Boolean, shape: Shape, accent: Color? = null): Modifier {
    val p = P.c
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val color = when {
        accent != null -> accent
        selected || focused -> p.gold
        pressed || hovered -> p.silver
        else -> p.border
    }
    val glow = selected || focused || pressed || hovered
    return this
        .then(if (glow) Modifier.glow(color, shape) else Modifier)
        .border(BorderStroke(1.5.dp, color), shape)
}

/**
 * Soft light evenly around the shape (not a drop shadow, which falls downwards).
 * Drawn behind the element; its own background hides the inner half of the strokes.
 */
fun Modifier.glow(color: Color, shape: Shape, radius: Dp = 9.dp, strength: Float = 0.22f): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val steps = 6
    for (i in steps downTo 1) {
        val w = radius.toPx() * 2f * i / steps
        drawOutline(outline, color.copy(alpha = strength * (1f - (i - 1f) / steps) / 2.2f), style = Stroke(width = w))
    }
}

/** What is drawn outside the bounds and still fades with them, such as a [glow]. */
private val FAINT_ROOM = 24.dp

/** Makes everything fainter as one, a [glow] around it too. `Modifier.alpha` cuts off what lies outside the bounds. */
internal fun Modifier.faint(alpha: () -> Float): Modifier = drawWithContent {
    val a = alpha()
    if (a >= 1f) drawContent()
    else drawIntoCanvas {
        val room = FAINT_ROOM.toPx()
        it.saveLayer(Rect(-room, -room, size.width + room, size.height + room), Paint().apply { this.alpha = a })
        drawContent()
        it.restore()
    }
}

/**
 * Loading indicator: five dots appear one after another, chase each other around the circle
 * (fast, slow, fast), disappear and start again. Used everywhere something is in progress.
 */
@Composable
fun DotSpinner(size: Dp = 22.dp, color: Color = P.c.text, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "spinner")
    val ms by t.animateFloat(
        initialValue = 0f, targetValue = SPIN_CYCLE_MS,
        animationSpec = infiniteRepeatable(tween(durationMillis = SPIN_CYCLE_MS.toInt(), easing = LinearEasing)), label = "t",
    )
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val dotR = (r * 0.17f).coerceAtLeast(1.6f)
        val ring = r - dotR
        for (i in 0 until 5) {
            val p = (((ms - i * 240f) % SPIN_CYCLE_MS) + SPIN_CYCLE_MS) % SPIN_CYCLE_MS / SPIN_CYCLE_MS
            if (p >= 0.76f) continue
            val ang = Math.toRadians(spinAngle(p).toDouble() - 90.0)
            drawCircle(color, radius = dotR, center = Offset(center.x + ring * cos(ang).toFloat(), center.y + ring * sin(ang).toFloat()))
        }
    }
}

private const val SPIN_CYCLE_MS = 5500f
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
private val SPIN_KEYS = listOf(0f to 225f, 0.07f to 345f, 0.30f to 455f, 0.39f to 690f, 0.70f to 815f, 0.75f to 945f)
private val SPIN_EASE = listOf(EaseOut, LinearEasing, EaseInOut, LinearEasing, EaseOut)

/** Angle (degrees, clockwise from the top) of one dot at cycle position [p] (0..1). */
private fun spinAngle(p: Float): Float {
    for (k in 0 until SPIN_KEYS.size - 1) {
        val (p0, a0) = SPIN_KEYS[k]; val (p1, a1) = SPIN_KEYS[k + 1]
        if (p <= p1) return a0 + (a1 - a0) * SPIN_EASE[k].transform(((p - p0) / (p1 - p0)).coerceIn(0f, 1f))
    }
    return SPIN_KEYS.last().second
}

@Composable
fun Txt(
    text: String, size: Int = 14, color: Color = P.c.text, weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE, letter: Float = 0f,
    align: androidx.compose.ui.text.style.TextAlign? = null,
) = if ('→' in text) Text(
    remember(text) { androidx.compose.ui.text.buildAnnotatedString { text.split('→').forEachIndexed { i, part -> if (i > 0) appendInlineContent(ARROW, "→"); append(part) } } },
    modifier = modifier, color = color, fontSize = size.sp, fontWeight = weight, maxLines = maxLines,
    overflow = TextOverflow.Ellipsis, letterSpacing = letter.sp, textAlign = align, inlineContent = remember(color, weight) { mapOf(ARROW to arrow(color, weight)) },
) else Text(
    text, modifier = modifier, color = color, fontSize = size.sp, fontWeight = weight, maxLines = maxLines,
    overflow = TextOverflow.Ellipsis, letterSpacing = letter.sp, textAlign = align,
)

private const val ARROW = "arrow"
/** As high as a digit of the font (em): on the baseline, its middle is the middle of the digits. */
private const val DIGIT = 0.711f
/** Air on both sides of the arrow (em), besides the spaces in the text. */
private const val AIR = 0.2f
private val arrowRoom = androidx.compose.ui.text.Placeholder(
    androidx.compose.ui.unit.TextUnit(0.86f + 2 * AIR, androidx.compose.ui.unit.TextUnitType.Em), androidx.compose.ui.unit.TextUnit(DIGIT, androidx.compose.ui.unit.TextUnitType.Em),
    androidx.compose.ui.text.PlaceholderVerticalAlign.AboveBaseline,
)

/** The arrow between two values, drawn: the one of the font sits too low and is too thin. */
private fun arrow(color: Color, weight: FontWeight) = androidx.compose.foundation.text.InlineTextContent(arrowRoom) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val em = size.height / DIGIT; val line = em * (if (weight.weight >= 600) 0.135f else 0.11f)
        val y = size.height / 2; val from = AIR * em + line / 2; val tip = size.width - from; val head = em * 0.22f
        val path = androidx.compose.ui.graphics.Path().apply { moveTo(from, y); lineTo(tip, y); moveTo(tip - head, y - head); lineTo(tip, y); lineTo(tip - head, y + head) }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(line, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/** [text] in one line, as [Txt] draws it. */
fun androidx.compose.ui.text.TextMeasurer.oneLine(text: String, style: androidx.compose.ui.text.TextStyle) = measure(
    androidx.compose.ui.text.AnnotatedString(text), style, softWrap = false, maxLines = 1,
    placeholders = text.indices.filter { text[it] == '→' }.map { androidx.compose.ui.text.AnnotatedString.Range(arrowRoom, it, it + 1) },
)

/** The phone's font is set clearly larger: words get a second line, and what stood side by side may stand below each other. */
val largeFont: Boolean @Composable get() = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f

/** One line that gets smaller rather than wrapping or being cut, also with a large system font. */
@Composable
fun FitTxt(text: String, size: Int, color: Color = P.c.text, weight: FontWeight = FontWeight.Normal, at: Alignment = Alignment.Center, modifier: Modifier = Modifier) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = androidx.compose.material3.LocalTextStyle.current
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = at) {
        val room = constraints.maxWidth
        val fits = remember(text, size, weight, room, style, androidx.compose.ui.platform.LocalDensity.current) {
            (size downTo 6).firstOrNull {
                measurer.oneLine(text, style.copy(fontSize = it.sp, fontWeight = weight, letterSpacing = 0.sp)).size.width <= room
            } ?: 6
        }
        Txt(text, size = fits, color = color, weight = weight, maxLines = 1)
    }
}

/**
 * Draws one line smaller when it has no room, down to 60 %; only then it is cut. Unlike [FitTxt] it also works
 * in rows that ask their children for the height (IntrinsicSize).
 */
fun Modifier.shrinkToFit(): Modifier = layout { line, room ->
    val wide = line.measure(androidx.compose.ui.unit.Constraints(maxWidth = if (room.hasBoundedWidth) (room.maxWidth / 0.6f).toInt() else androidx.compose.ui.unit.Constraints.Infinity))
    val k = if (room.hasBoundedWidth && wide.width > room.maxWidth) room.maxWidth / wide.width.toFloat() else 1f
    // The line keeps its height, so tiles beside each other stay lined up.
    layout((wide.width * k).toInt(), wide.height) {
        if (k == 1f) wide.place(0, 0)
        else wide.placeWithLayer(0, 0) { scaleX = k; scaleY = k; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.75f) }
    }
}

@Composable
fun Card(
    modifier: Modifier = Modifier, padding: Dp = 8.dp,
    background: Color = P.c.card, borderColor: Color = P.c.border.copy(alpha = 0.6f),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(18.dp))
            .padding(padding),
        content = content,
    )
}

/**
 * List inside a sheet: its own card, a shade lighter than the sheet, with dividers between the rows.
 * Every sheet uses this so all pop-ups look the same.
 */
@Composable
fun SheetCard(modifier: Modifier = Modifier, build: SheetRows.() -> Unit) {
    val rows = SheetRows().apply(build).rows
    if (rows.isEmpty()) return
    val p = P.c
    Card(modifier, padding = 8.dp, background = p.surface.copy(alpha = if (p.dark) 0.55f else 0.7f), borderColor = p.border) {
        rows.forEachIndexed { i, row ->
            if (i > 0) Divider()
            Box(Modifier.padding(horizontal = 0.dp)) { row() }
        }
    }
}

class SheetRows {
    internal val rows = mutableListOf<@Composable () -> Unit>()
    fun row(content: @Composable () -> Unit) { rows += content }
}

/** A label/value row inside a [SheetCard]. */
@Composable
fun SheetLine(label: String, value: String, valueColor: Color = P.c.text, icon: ImageVector? = null) {
    if (icon == null) { KeyValueLine(label, value, valueColor, 12.dp); return }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = P.c.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) { KeyValueLine(label, value, valueColor, 12.dp) }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Txt(text.uppercase(), size = 11, color = P.c.dim, weight = FontWeight.SemiBold, letter = 1f, modifier = modifier.padding(start = 4.dp, bottom = 8.dp, top = 6.dp))

/** Animation of a round action while it is active. */
enum class ActionAnim { NONE, SPIN, BREATHE, RISE, SOUND, BEAM }

/**
 * Round action below the vehicle card (climate, charge, wake…). While [busy] the icon spins away
 * into the loading dots; afterwards the icon springs back. While [selected] (or while a one-shot
 * command such as wake, horn or lights runs) the button glows in the active colour (blue in light
 * mode, gold in dark mode) and its icon moves: the fan turns, the bolt breathes, the waves rise.
 */
@Composable
fun RoundAction(
    icon: ImageVector, label: String, look: RoundLook, selected: Boolean = false, enabled: Boolean = true, busy: Boolean = false,
    /** Another command is running: dimmed and not tappable until it is through. */
    blocked: Boolean = false,
    anim: ActionAnim = ActionAnim.NONE,
    /** Read aloud instead of [label], when that had to be a shorter word. */
    spoken: String = label, onClick: () -> Unit,
) {
    val p = P.c
    val interaction = remember { MutableInteractionSource() }
    // One-shot commands show their own animation instead of the loading dots.
    val oneShot = anim == ActionAnim.RISE || anim == ActionAnim.SOUND || anim == ActionAnim.BEAM
    val dots = busy && !oneShot
    val b by animateFloatAsState(if (dots) 1f else 0f, tween(if (dots) 650 else 550), label = "busy")
    val lit = selected || busy
    val moving = (selected || (busy && oneShot)) && anim != ActionAnim.NONE
    val pressed by interaction.collectIsPressedAsState()
    val ring by androidx.compose.animation.animateColorAsState(
        when { lit -> p.active; pressed -> p.silver; else -> p.border }, tween(250), label = "ring",
    )
    val tint by androidx.compose.animation.animateColorAsState(
        when { lit -> p.active; enabled -> p.text; else -> p.dim }, tween(250), label = "tint",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(look.width.dp).faint { if (blocked && !busy) 0.38f else 1f }) {
        Box(
            Modifier
                .size(look.circle.dp)
                .then(if (lit) Modifier.glow(p.active, CircleShape, radius = 10.dp, strength = 0.34f) else Modifier)
                .border(BorderStroke(1.5.dp, ring), CircleShape)
                .clip(CircleShape)
                .background(p.surface)
                .clickable(interaction, null, enabled = enabled && !busy && !blocked, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            // Icon: turns and shrinks away during the first ~60 %, comes back the same way.
            val out = (b / 0.6f).coerceIn(0f, 1f)
            if (out < 1f) {
                Box(Modifier.size(22.dp).rotate(-540f * out).scale(1f - out).alpha(1f - out * out)) {
                    AnimatedIcon(icon, spoken, anim, moving, tint)
                }
            }
            // Dots: grow in during the last ~45 %.
            val inn = ((b - 0.55f) / 0.45f).coerceIn(0f, 1f)
            if (inn > 0f) DotSpinner(26.dp, p.active, Modifier.scale(0.3f + 0.7f * inn).alpha(inn))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label, modifier = if (spoken == label) Modifier else Modifier.clearAndSetSemantics {},
            color = when { !enabled -> p.dim; lit -> p.text; else -> p.muted },
            fontWeight = if (lit) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = look.text.sp, lineHeight = (look.text * 1.25f).sp, letterSpacing = 0.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, minLines = look.lines, maxLines = look.lines, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AnimatedIcon(icon: ImageVector, label: String, anim: ActionAnim, moving: Boolean, tint: Color) {
    val full = Modifier.size(22.dp)
    if (!moving) {
        Icon(icon, label, tint = tint, modifier = full); return
    }
    val t = rememberInfiniteTransition(label = "act")
    when (anim) {
        ActionAnim.SPIN -> {
            val r by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin")
            Icon(icon, label, tint = tint, modifier = full.rotate(r))
        }
        ActionAnim.BREATHE -> {
            val v by t.animateFloat(0f, 1f, infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "br")
            Icon(icon, label, tint = tint.copy(alpha = 0.55f + 0.45f * v), modifier = full.scale(0.92f + 0.14f * v))
        }
        ActionAnim.RISE -> {
            // Waves appear from the bottom and float upwards, one after the other.
            val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "rise")
            Icon(Ic.remoteBase, label, tint = tint, modifier = full)
            WavePart(Ic.remoteWave1, tint, ph, 0f) { a, f -> Modifier.offset(y = (4f - 6f * f).dp).alpha(a) }
            WavePart(Ic.remoteWave2, tint, ph, 0.25f) { a, f -> Modifier.offset(y = (4f - 6f * f).dp).alpha(a) }
        }
        ActionAnim.SOUND -> {
            val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "snd")
            Icon(Ic.hornBody, label, tint = tint, modifier = full)
            WavePart(Ic.hornWave1, tint, ph, 0f) { a, f -> Modifier.offset(x = (-2f + 4f * f).dp).alpha(a) }
            WavePart(Ic.hornWave2, tint, ph, 0.25f) { a, f -> Modifier.offset(x = (-2f + 4f * f).dp).alpha(a) }
        }
        ActionAnim.BEAM -> {
            val v by t.animateFloat(0f, 1f, infiniteRepeatable(tween(600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "beam")
            Icon(Ic.lightsLamp, label, tint = tint, modifier = full)
            Icon(Ic.lightsBeams, null, tint = tint.copy(alpha = 0.3f + 0.7f * v), modifier = full)
        }
        ActionAnim.NONE -> Icon(icon, label, tint = tint, modifier = full)
    }
}

/** One wave of an animated icon: fades in, travels, fades out; [delay] shifts it in the cycle. */
@Composable
private fun WavePart(icon: ImageVector, tint: Color, phase: Float, delay: Float, move: (alpha: Float, progress: Float) -> Modifier) {
    val f = ((phase - delay + 1f) % 1f)
    val a = when { f < 0.35f -> f / 0.35f; else -> 1f - (f - 0.35f) / 0.65f }.coerceIn(0f, 1f)
    Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp).then(move(a, f)))
}

/** Rectangular button with the same border behaviour. */
@Composable
fun PButton(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, selected: Boolean = false, enabled: Boolean = true, busy: Boolean = false,
    /** Border, icon and text in this colour, for a moment after it worked. */
    accent: Color? = null,
    /** Tighter, for two side by side with longer words. */
    compact: Boolean = false,
    /** The one main button of a sheet: also filled lightly in the active colour while [enabled]. */
    main: Boolean = false,
    /** Two for words that can be too long for a whole line with a large system font. */
    lines: Int = 1,
    onClick: () -> Unit,
) {
    val p = P.c
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    val color = accent ?: if (enabled) p.text else p.dim
    val strong = main && enabled
    Row(
        modifier
            .heightIn(min = 48.dp)
            .plumenBorder(interaction, selected || busy || strong, shape, accent)
            .clip(shape)
            .background(p.surface)
            .then(if (strong) Modifier.background(p.active.copy(alpha = 0.16f)) else Modifier)
            .clickable(interaction, null, enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (busy) {
            DotSpinner(20.dp, p.gold)
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, null, tint = if (strong) p.active else color, modifier = Modifier.size(if (compact) 16.dp else 18.dp))
            Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
        }
        Txt(text, size = if (compact) 13 else 14, weight = FontWeight.SemiBold, color = color, maxLines = if (largeFont) maxOf(lines, 2) else lines, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Two buttons side by side, or one below the other when the longest of their [words] would be cut. [buttons] gets the width of each. */
@Composable
fun ButtonPair(words: List<String>, icons: Boolean = false, compact: Boolean = false, buttons: @Composable (Modifier) -> Unit) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = androidx.compose.material3.LocalTextStyle.current.merge(
        androidx.compose.ui.text.TextStyle(fontSize = (if (compact) 13 else 14).sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold),
    )
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widest = words.maxOfOrNull { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } ?: 0
        // Beside the words: the padding of PButton, its icon and two dp of air.
        val around = (if (compact) 16.dp else 28.dp) + (if (!icons) 0.dp else if (compact) 22.dp else 26.dp) + 2.dp
        val fits = with(androidx.compose.ui.platform.LocalDensity.current) { widest.toDp() } + around <= (maxWidth - 8.dp) / 2
        if (fits) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.weight(1f)) }
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.fillMaxWidth()) }
    }
}

/**
 * Wide button that folds a part of a card out and in (with [Unfold]). In a list of several
 * ([list]) the text stands on the left, with a small [value] in front of the arrow.
 */
@Composable
fun FoldButton(text: String, open: Boolean, enabled: Boolean = true, list: Boolean = false, value: String? = null, onClick: () -> Unit) {
    val p = P.c
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, androidx.compose.animation.core.tween(300), label = "chevron")
    val shape = RoundedCornerShape(12.dp)
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).plumenBorder(interaction, open, shape).clip(shape).background(p.surface)
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(text, size = 15, weight = FontWeight.Medium, modifier = if (list) Modifier.weight(1f) else Modifier)
        if (value != null) { Spacer(Modifier.width(8.dp)); Txt(value, size = 13, color = p.dim, maxLines = 1) }
        Spacer(Modifier.width(8.dp))
        Icon(Ic.down, null, tint = p.muted, modifier = Modifier.size(16.dp).rotate(turn))
    }
}

/** Button for something that takes away what is set up: red, with a bin. */
@Composable
fun RemoveButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(12.dp)
    val color = if (enabled) p.red else p.dim
    Row(
        modifier.heightIn(min = 48.dp).border(1.5.dp, if (enabled) p.red.copy(alpha = 0.45f) else p.border, shape).clip(shape).background(p.surface)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.trash, null, tint = color, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Txt(text, size = 14, weight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

/** Small header button (e.g. PDF / CSV), same border behaviour as [PButton]. */
@Composable
fun SmallButton(text: String, icon: ImageVector?, enabled: Boolean = true, modifier: Modifier = Modifier, side: Dp = 12.dp, onClick: () -> Unit) {
    val p = P.c
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .heightIn(min = 36.dp)
            .plumenBorder(interaction, false, shape)
            .clip(shape)
            .background(p.surface)
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (enabled) p.text else p.dim, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Txt(text, size = 13, weight = FontWeight.SemiBold, color = if (enabled) p.text else p.dim, maxLines = 1)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, dot: Color? = null, icon: ImageVector? = null, onClick: () -> Unit) {
    val p = P.c
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .plumenBorder(interaction, selected, shape)
            .clip(shape)
            .background(p.surface)
            .clickable(interaction, null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(7.dp))
        }
        if (icon != null) {
            Icon(icon, null, tint = if (selected) p.text else p.muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Txt(text, size = 13, color = if (selected) p.text else p.muted, weight = FontWeight.Medium)
    }
}

/** Chips that wrap onto the next line instead of running off the screen (glow stays visible). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

/** A list row; rows that open a sheet show a chevron and are tappable as a whole. */
@Composable
fun ListRow(
    icon: ImageVector?, title: String, value: String? = null, sub: String? = null,
    valueColor: Color = P.c.muted, chevron: Boolean = true, dimmed: Boolean = false,
    /** Stands behind [sub] in its own colour. */
    subValue: Pair<String, Color>? = null, subColor: Color = P.c.dim,
    /** Title and icon in this colour, for something that removes. */
    titleColor: Color? = null, valueLines: Int = 1,
    /** Symbols behind [sub]. */
    near: List<app.plumen.car.Nearby> = emptyList(),
    /** The value always stands at the right, the title goes on in the next line. */
    beside: Boolean = false, onClick: (() -> Unit)? = null,
) {
    val p = P.c
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 13.dp, horizontal = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = titleColor ?: if (dimmed) p.dim else p.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        // With a large system font the value stands below a title that would have no room beside it.
        val large = largeFont
        val below = large && !beside && value != null && title.length + value.length > 30 / androidx.compose.ui.platform.LocalDensity.current.fontScale
        Column(Modifier.weight(1f)) {
            // Without a value beside it, or with a large system font, a long title goes on in a second line instead of being cut.
            val lines = if (beside) 3 else if (value == null || large) 2 else 1
            Txt(title, size = 15, maxLines = lines, color = titleColor ?: if (dimmed) p.dim else p.text)
            if (sub != null && subValue != null) @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow {
                // The value goes on in the next line when both do not fit.
                Txt("$sub ", size = 12, color = p.dim, maxLines = 1)
                Txt(subValue.first, size = 12, color = subValue.second, maxLines = 1)
            } else if (sub != null && near.isNotEmpty()) @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) {
                Txt(sub, size = 12, color = subColor, maxLines = 1, modifier = Modifier.padding(end = 12.dp).align(Alignment.CenterVertically))
                NearbyLine(near, Modifier.align(Alignment.CenterVertically))
            } else if (sub != null) Txt(sub, size = 12, color = subColor, maxLines = if (large) 6 else 3)
            if (below) Txt(value!!, size = 14, color = valueColor, modifier = Modifier.padding(top = 2.dp))
        }
        if (beside && value != null) Spacer(Modifier.width(10.dp))
        if (value != null && !below) Txt(value, size = 14, color = valueColor, maxLines = valueLines, align = if (valueLines > 1) androidx.compose.ui.text.style.TextAlign.End else null)
        if (chevron && onClick != null) {
            Spacer(Modifier.width(6.dp))
            Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
        }
    }
}

/** Opens and closes softly, the same everywhere: the card around it grows or shrinks while the content fades. */
@Composable
fun Unfold(open: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val ease = androidx.compose.animation.core.FastOutSlowInEasing
    androidx.compose.animation.AnimatedVisibility(
        open, modifier,
        enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(350, easing = ease)) +
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300, delayMillis = 60)),
        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(300, easing = ease)) +
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
    ) { Column(content = content) }
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(P.c.border.copy(alpha = 0.6f)))

/** [inset] 0 in a card together with [ListRow], so that both start on one line. */
@Composable
fun ToggleRow(title: String, sub: String? = null, checked: Boolean, icon: ImageVector? = null, inset: Dp = 4.dp, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val p = P.c
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 10.dp, horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = p.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Txt(title, size = 15, color = if (enabled) p.text else p.dim)
            // Switched off for now, the line says why.
            if (sub != null) Txt(sub, size = 12, color = if (enabled) p.dim else p.muted)
        }
        Spacer(Modifier.width(10.dp))
        PSwitch(checked, enabled, onChange)
    }
}

@Composable
fun PSwitch(checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val p = P.c
    Switch(
        checked, onChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            disabledUncheckedThumbColor = p.dim, disabledUncheckedTrackColor = p.surface, disabledUncheckedBorderColor = p.border,
            checkedThumbColor = p.gold, checkedTrackColor = p.surface, checkedBorderColor = p.gold,
            uncheckedThumbColor = p.muted, uncheckedTrackColor = p.surface, uncheckedBorderColor = p.border,
        ),
    )
}

/** Fills a bar from empty once when it appears and glides to new values; at once with animations switched off. */
@Composable
fun rememberFill(target: Float): Float {
    val still = rememberAnimationsOff()
    val fill = remember { androidx.compose.animation.core.Animatable(if (still) target else 0f) }
    androidx.compose.runtime.LaunchedEffect(target, still) {
        if (still) fill.snapTo(target)
        else fill.animateTo(target, androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    return fill.value
}

/** Thin level bar (battery / fuel). */
@Composable
fun LevelBar(fraction: Float, color: Color, modifier: Modifier = Modifier, marker: Float? = null) {
    val p = P.c
    val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    // The empty part is a bit darker in the light theme so the bar reads well.
    val empty = if (p.dark) p.surface else Color(0xFFD5D9DF)
    if (marker == null || marker !in 0.02f..0.98f) {
        Box(modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(empty)) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(color))
            // End dot like on every slider (hidden once the fill reaches it).
            if (f < 0.97f) Box(Modifier.align(Alignment.CenterEnd).padding(end = 3.dp).size(4.dp).clip(CircleShape).background(p.gold))
        }
        return
    }
    // With a limit the bar is split like the limit slider: track, gap, upright gold line, gap, rest.
    androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(20.dp)) {
        val h = 10.dp.toPx(); val top = (size.height - h) / 2f; val r = androidx.compose.ui.geometry.CornerRadius(h / 2f)
        val gap = 6.dp.toPx(); val x = size.width * marker; val fx = size.width * f
        fun seg(from: Float, to: Float) {
            if (to - from <= 0f) return
            val path = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(from, top, to, top + h, r))
            }
            drawPath(path, empty)
            val fillTo = fx.coerceIn(from, to)
            if (fillTo > from) clipPath(path) {
                drawRoundRect(color, androidx.compose.ui.geometry.Offset(from, top), androidx.compose.ui.geometry.Size(fillTo - from, h), r)
            }
        }
        seg(0f, x - gap)
        seg(x + gap, size.width)
        // End dot like on every slider, so all bars look the same.
        if (fx < size.width - h) drawCircle(p.gold, 2.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width - h / 2f, size.height / 2f))
        val w = 3.dp.toPx()
        drawRoundRect(p.gold, androidx.compose.ui.geometry.Offset(x - w / 2f, 0f), androidx.compose.ui.geometry.Size(w, size.height), androidx.compose.ui.geometry.CornerRadius(w / 2f))
    }
}

@Composable
fun StatTile(label: String, value: String, sub: String? = null, modifier: Modifier = Modifier, subColor: Color = P.c.dim, valueColor: Color = P.c.text, room: Boolean = true) {
    val p = P.c
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(p.surface)
            .padding(12.dp),
    ) {
        Txt(label, size = 12, color = p.muted, maxLines = 1, modifier = Modifier.shrinkToFit())
        Spacer(Modifier.height(4.dp))
        Txt(value, size = 20, weight = FontWeight.Medium, maxLines = 1, color = valueColor, modifier = Modifier.shrinkToFit())
        // The sub-line always takes its space ([room]), so all tiles share one height.
        if (sub != null || room) Txt(sub ?: " ", size = 12, color = subColor, maxLines = 1, modifier = Modifier.shrinkToFit())
    }
}

/** One number with its name, for [StatRow]. */
class Stat(val label: String, val value: String, val color: Color? = null)

/** Up to three numbers beside each other. With a large font there is no room for that: then one below the other, the name on the left. */
@Composable
fun StatRow(vararg stats: Stat, modifier: Modifier = Modifier) {
    val p = P.c
    if (largeFont) Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        stats.forEach {
            Row {
                Txt(it.label, size = 12, color = p.muted, modifier = Modifier.weight(1f).alignByBaseline())
                Spacer(Modifier.width(10.dp))
                Txt(it.value, size = 20, weight = FontWeight.Medium, maxLines = 1, color = it.color ?: p.text, modifier = Modifier.alignByBaseline())
            }
        }
    } else Row(modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.forEach { StatTile(it.label, it.value, modifier = Modifier.weight(1f).fillMaxHeight(), valueColor = it.color ?: p.text, room = false) }
    }
}

@Composable
fun TileGrid(vararg tiles: @Composable (Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.toList().chunked(2).forEach { row ->
            // Same height for every tile in a row, whether it has a sub-line or not.
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A tall sheet ends below the clock. A short one stays where it is: it stands at the bottom, so the space above only limits its height. */
private fun Modifier.belowStatusBar(): Modifier = statusBarsPadding()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onDismiss: () -> Unit, scroll: androidx.compose.foundation.ScrollState = rememberScrollState(), action: (@Composable () -> Unit)? = null, icon: ImageVector? = null,
    /** Asked before the sheet closes by itself (swipe, back, tap beside it); false keeps it open. */
    mayClose: () -> Boolean = { true },
    /** Stands at the top instead of [icon] and [title]. */
    head: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = P.c
    val may by androidx.compose.runtime.rememberUpdatedState(mayClose)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != androidx.compose.material3.SheetValue.Hidden || may() })
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    ModalBottomSheet(
        // Going back hides the sheet without asking first; then it comes up again.
        onDismissRequest = { if (may()) onDismiss() else scope.launch { state.show() } }, sheetState = state, containerColor = p.card, contentColor = p.text,
        // Own handle: grows with the drag down (wider, thicker, silver to gold) and shrinks back up again.
        // It lies on the glass of the title.
        dragHandle = null, modifier = Modifier.belowStatusBar(),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSheetHandle provides { SheetHandle(state) }) {
            GlassColumn(scroll, title = {
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (head != null) head() else {
                        if (icon != null) {
                            Icon(icon, null, tint = p.active, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                        }
                        Txt(title, size = 20, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    action?.invoke()
                }
            }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 24.dp).navigationBarsPadding(), content = content)
            }
        }
    }
}

/**
 * Sheet of almost full height that arranges its own content, for example with a button that stays below
 * a long text, below a title in a [GlassColumn], which also draws the handle. The content gets a function that closes it as a swipe does. [fit]: only as high as the content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TallSheet(onDismiss: () -> Unit, fit: Boolean = false, content: @Composable (close: () -> Unit) -> Unit) {
    val p = P.c
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = p.card, contentColor = p.text, dragHandle = null, modifier = Modifier.belowStatusBar()) {
        val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { if (!state.isVisible) onDismiss() } }
        // Not measured in a second pass: a low sheet then came up without the room for the navigation bar.
        val upTo = Modifier.layout { m, c ->
            val box = m.measure(c.copy(minHeight = 0, maxHeight = (c.maxHeight * 0.94f).toInt()))
            layout(box.width, box.height) { box.place(0, 0) }
        }
        Box(Modifier.fillMaxWidth().then(if (fit) upTo else Modifier.fillMaxHeight(0.94f))) {
            androidx.compose.runtime.CompositionLocalProvider(LocalSheetHandle provides { SheetHandle(state) }) { content(close) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetHandle(state: androidx.compose.material3.SheetState) {
    val p = P.c
    val density = androidx.compose.ui.platform.LocalDensity.current
    val offset = runCatching { state.requireOffset() }.getOrDefault(0f)
    // Resting position = offset once the sheet has settled open; progress follows the finger from there.
    var base by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }
    val settled = state.currentValue == androidx.compose.material3.SheetValue.Expanded &&
        state.targetValue == androidx.compose.material3.SheetValue.Expanded
    if (settled && (base.isNaN() || offset < base)) base = offset
    val range = with(density) { 160.dp.toPx() }
    val t = if (base.isNaN()) 0f else ((offset - base) / range).coerceIn(0f, 1f)
    val w = androidx.compose.ui.unit.lerp(36.dp, 64.dp, t)
    val h = androidx.compose.ui.unit.lerp(4.dp, 7.dp, t)
    val c = androidx.compose.ui.graphics.lerp(p.silver.copy(alpha = 0.7f), p.gold, t)
    Box(Modifier.padding(vertical = 12.dp).height(7.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(w).height(h).clip(RoundedCornerShape(h / 2)).background(c))
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    secret: Boolean = false, number: Boolean = false, singleLine: Boolean = true, enabled: Boolean = true,
    /** Shows a search key on the keyboard and a magnifier at the end; both call this. */
    onSearch: (() -> Unit)? = null,
    minLines: Int = 1,
    /** [label] stands inside the empty field only, as an example of what to write. */
    hint: Boolean = false,
) {
    val p = P.c
    OutlinedTextField(
        value, onChange, label = if (hint) null else ({ Text(label) }), placeholder = if (hint) ({ Text(label, color = p.dim) }) else null,
        minLines = minLines, singleLine = singleLine, enabled = enabled,
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.55f),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                secret && number -> KeyboardType.NumberPassword
                secret -> KeyboardType.Password
                number -> KeyboardType.Decimal
                else -> KeyboardType.Text
            },
            imeAction = if (onSearch != null) androidx.compose.ui.text.input.ImeAction.Search else androidx.compose.ui.text.input.ImeAction.Default,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch?.invoke() }),
        trailingIcon = if (onSearch != null) {
            { Icon(Ic.search, null, tint = p.muted, modifier = Modifier.size(22.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable { onSearch() }) }
        } else null,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = p.gold, unfocusedBorderColor = p.border, focusedLabelColor = p.gold,
            unfocusedLabelColor = p.muted, cursorColor = p.gold, focusedTextColor = p.text, unfocusedTextColor = p.text,
            disabledTextColor = p.text, disabledBorderColor = p.border, disabledLabelColor = p.muted,
        ),
    )
}

@Composable
fun KeyValueLine(label: String, value: String, valueColor: Color = P.c.text, vertical: Dp = 6.dp) {
    Row(Modifier.fillMaxWidth().padding(vertical = vertical)) {
        Txt(label, size = 14, color = P.c.muted, modifier = Modifier.weight(1f))
        Txt(value, size = 14, color = valueColor)
    }
}

/**
 * Charge limit slider: Off, then 50–100 % in 5 % steps. The thumb is an upright line on a thick
 * track (Android 16 / One UI style); while touched, thumb and track grow a little.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LimitSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    val off = stringResource(R.string.off)
    StepSlider(label, value, remember { listOf(0) + (50..100 step 5).toList() }, { if (it == 0) off else "$it %" }, onChange = onChange)
}

/** The same slider for any list of [stops]; [format] shows the chosen value (0 = "Off" or less shown muted). [onMove] follows the finger, [onChange] comes on release. [buttons]: descriptions for a minus and a plus button that move by one stop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StepSlider(label: String, value: Int, stops: List<Int>, format: (Int) -> String, onMove: ((Int) -> Unit)? = null, buttons: Pair<String, String>? = null, onChange: (Int) -> Unit) {
    val p = P.c
    var pos by remember(value, stops) { mutableStateOf(stops.indexOf(value).let { if (it < 0) stops.indexOfFirst { s -> s >= value }.coerceAtLeast(0) else it }.toFloat()) }
    val interaction = remember { MutableInteractionSource() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pressed by interaction.collectIsPressedAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val active = pressed || dragged
    val thumbW by animateDpAsState(if (active) 6.dp else 4.dp, label = "tw")
    val thumbH by animateDpAsState(if (active) 46.dp else 38.dp, label = "th")
    val trackH by animateDpAsState(if (active) 22.dp else 16.dp, label = "trk")
    val shown = stops[pos.roundToInt().coerceIn(0, stops.size - 1)]
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Txt(label, size = 13, color = p.muted, modifier = Modifier.weight(1f))
        Txt(format(shown), size = 22, weight = FontWeight.SemiBold, color = if (shown <= 0) p.muted else p.text)
    }
    Spacer(Modifier.height(4.dp))
    val at = stops.indexOf(value)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (buttons != null) { StepButton(Ic.minus, buttons.first, enabled = at > 0) { onChange(stops[at - 1]) }; Spacer(Modifier.width(8.dp)) }
        androidx.compose.material3.Slider(
            value = pos,
            // The thumb glides freely under the finger (only the number moves in steps); on release it
            // eases onto the nearest stop, then the value is saved.
            onValueChange = { pos = it; onMove?.invoke(stops[it.roundToInt().coerceIn(0, stops.size - 1)]) },
            onValueChangeFinished = {
                val t = pos.roundToInt().coerceIn(0, stops.size - 1)
                scope.launch {
                    androidx.compose.animation.core.animate(pos, t.toFloat(), animationSpec = androidx.compose.animation.core.tween(180, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { v, _ -> pos = v }
                    onChange(stops[t])
                }
            },
            valueRange = 0f..(stops.size - 1).toFloat(),
            interactionSource = interaction,
            modifier = Modifier.weight(1f).height(52.dp),
            thumb = {
                Box(Modifier.width(thumbW).height(thumbH).clip(RoundedCornerShape(3.dp)).background(p.gold))
            },
            track = { state ->
                val f = ((state.value - state.valueRange.start) / (state.valueRange.endInclusive - state.valueRange.start)).coerceIn(0f, 1f)
                Canvas(Modifier.fillMaxWidth().height(trackH)) {
                    val gap = 6.dp.toPx()
                    val r = CornerRadius(size.height / 2, size.height / 2)
                    val x = size.width * f
                    // inactive part right of the thumb, active (gold) part left of it, a small gap around the thumb
                    if (x + gap < size.width) drawRoundRect(if (p.dark) p.surface else Color(0xFFD5D9DF), Offset(x + gap, 0f), Size(size.width - x - gap, size.height), r)
                    if (x - gap > 0f) drawRoundRect(p.gold.copy(alpha = 0.85f), Offset(0f, 0f), Size(x - gap, size.height), r)
                    // stop mark at the end of the track
                    drawCircle(p.gold, 2.dp.toPx(), Offset(size.width - size.height / 2, size.height / 2))
                }
            },
        )
        if (buttons != null) { Spacer(Modifier.width(8.dp)); StepButton(Ic.plus, buttons.second, enabled = at < stops.lastIndex) { onChange(stops[at + 1]) } }
    }
}

/** Small round button for one step; held down it repeats after a moment, with a light tick for each step. */
@Composable
internal fun StepButton(icon: ImageVector, description: String, enabled: Boolean, size: Dp = 36.dp, onStep: () -> Unit) {
    val p = P.c
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val can = androidx.compose.runtime.rememberUpdatedState(enabled)
    val step = androidx.compose.runtime.rememberUpdatedState {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        onStep()
    }
    // The release after holding is not another step.
    var held by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(pressed) {
        // Let go outside of the button there is no click that ends the holding.
        if (!pressed) { kotlinx.coroutines.delay(100); held = false; return@LaunchedEffect }
        held = false
        kotlinx.coroutines.delay(400)
        while (can.value) { held = true; step.value(); kotlinx.coroutines.delay(80) }
    }
    Box(
        Modifier.size(size).plumenBorder(interaction, false, CircleShape).clip(CircleShape).background(p.surface)
            .clickable(interaction, null, enabled = enabled || held, role = Role.Button) { if (held) held = false else if (enabled) step.value() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (enabled) p.text else p.dim, modifier = Modifier.size(16.dp)) }
}
