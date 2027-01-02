package app.plumen.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.domain.StopsDone
import app.plumen.ui.CloseButton
import app.plumen.ui.Dismissible
import app.plumen.ui.Divider
import app.plumen.ui.PButton
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.Txt
import app.plumen.ui.label
import app.plumen.ui.largeFont
import app.plumen.ui.rememberAnimationsOff
import kotlin.math.hypot
import kotlin.math.roundToInt

/** How a stop that is done leaves its list (milliseconds): its text goes, "Done" comes, the colour fills it from the middle, all fades and the row closes. */
internal object Leaving {
    private const val TEXT = 200f
    private const val WORD_AT = 150f
    private const val WORD = 350f
    private const val FILL_AT = 600f
    private const val FILL = 550f
    private const val FADE_AT = 1600f
    private const val FADE = 300f
    private const val CLOSE_AT = FADE_AT + FADE
    private const val CLOSE = 420f
    const val ALL = CLOSE_AT + CLOSE
    /** The list is seen before anything moves. */
    const val WAIT = 700L

    private val soft = CubicBezierEasing(0.3f, 0.7f, 0.2f, 1f)
    private fun part(t: Float, from: Float, length: Float) = ((t - from) / length).coerceIn(0f, 1f)
    fun text(t: Float) = 1 - part(t, 0f, TEXT)
    fun word(t: Float) = soft.transform(part(t, WORD_AT, WORD))
    fun fill(t: Float) = soft.transform(part(t, FILL_AT, FILL))
    fun seen(t: Float) = 1 - part(t, FADE_AT, FADE)
    fun height(t: Float) = 1 - soft.transform(part(t, CLOSE_AT, CLOSE))
}

/**
 * The clock for the stops in [leaving], all together; [onStart] just before they move, [onGone] once they are gone.
 * Waits until [play]. Without animations in the system they are gone at once.
 */
@Composable
internal fun rememberLeaving(leaving: Set<Int>, play: Boolean, onStart: () -> Unit, onGone: (Set<Int>) -> Unit): () -> Float {
    val still = rememberAnimationsOff()
    val clock = remember(leaving) { Animatable(0f) }
    val start by rememberUpdatedState(onStart)
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(leaving, play) {
        if (leaving.isEmpty() || !play) { clock.snapTo(0f); return@LaunchedEffect }
        if (!still) {
            kotlinx.coroutines.delay(Leaving.WAIT)
            start()
            clock.animateTo(Leaving.ALL, tween(Leaving.ALL.roundToInt(), easing = LinearEasing))
        }
        gone(leaving)
    }
    return { clock.value }
}

/** A row that leaves with "Done" at the time [t], see [Leaving]. Inside the circle the word has another colour than outside, so it can always be read. */
@Composable
internal fun LeavingRow(t: () -> Float, shape: Shape, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = P.c
    val accent = p.active
    val inside = if (p.dark) Color(0xFF0F1114) else Color.White
    val word = rememberTextMeasurer().measure(stringResource(R.string.route_done), TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold))
    Box(
        modifier
            .layout { m, c ->
                val row = m.measure(c)
                layout(row.width, (row.height * Leaving.height(t())).roundToInt()) { row.place(0, 0) }
            }
            .graphicsLayer { alpha = Leaving.seen(t()) }
            .clip(shape)
            .drawWithContent {
                drawContent()
                val w = Leaving.word(t())
                if (w <= 0f) return@drawWithContent
                val at = Offset((size.width - word.size.width) / 2, (size.height - word.size.height) / 2)
                fun write(color: Color) = scale(0.6f + 0.4f * w) { drawText(word, color, at, alpha = w) }
                write(accent)
                val r = Leaving.fill(t()) * hypot(size.width, size.height) / 2
                if (r > 0f) clipPath(Path().apply { addOval(Rect(center, r)) }) { drawRect(accent); write(inside) }
            },
    ) {
        Box(Modifier.graphicsLayer { alpha = Leaving.text(t()) }) { content() }
    }
}

/** The space of 8 dp below a leaving row closes with it. */
@Composable
internal fun spaceBelow(t: () -> Float) = Modifier.layout { m, c ->
    val row = m.measure(c)
    layout(row.width, row.height + (8.dp.toPx() * Leaving.height(t())).roundToInt()) { row.place(0, 0) }
}

/** The height a list keeps once its rows begin to leave. */
internal class Held {
    private var now = 0
    private var least by mutableIntStateOf(0)
    fun hold() { least = now }
    fun free() { least = 0 }
    @Composable fun modifier() = Modifier.heightIn(min = with(LocalDensity.current) { least.toDp() }).onSizeChanged { now = it.height }
}

@Composable
internal fun rememberHeld() = remember { Held() }

/** The charging stops below the route: all of them, or once some are done only the next one, with the way to the others. */
@Composable
internal fun StopList(pl: Planned, done: StopsDone, arrive: List<Arrival>, play: Boolean, onGone: (Set<Int>) -> Unit, eat: Eating? = null, here: Int? = null, onStop: (Int) -> Unit) {
    val p = P.c
    val stops = pl.plan.stops
    if (stops.isEmpty()) return
    val leaving = done.done.filterTo(mutableSetOf()) { it !in done.seen && it in stops.indices }
    val gone = done.done.filterTo(mutableSetOf()) { it in done.seen && it in stops.indices }
    val next = done.firstOpen(stops.size)
    var all by rememberSaveable(pl.at) { mutableStateOf(false) }
    val held = rememberHeld()
    // Opened again, the list is only as high as it has to be.
    LaunchedEffect(play) { if (!play) held.free() }
    val t = rememberLeaving(leaving, play, held::hold, onGone)
    // Before the first one has left, the list is still the whole one.
    val whole = all || gone.isEmpty() || here != null
    Column(held.modifier()) {
        stops.forEachIndexed { i, st ->
            key(i) {
                val row: @Composable () -> Unit = { StopRow(i, st, arrive[i], i == here) { onStop(i) } }
                if (i in leaving) LeavingRow(t, RoundedCornerShape(14.dp)) { row() }
                else AnimatedVisibility((whole || i == next) && !(here != null && i in gone), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Column {
                        if (i > (if (here != null) next else 0) && whole) Divider()
                        if (i in gone) DoneRow(st) { onStop(i) } else row()
                        if (eat != null && i !in gone) EatHint(i, pl, eat)
                    }
                }
            }
        }
        if (next == stops.size && leaving.isEmpty()) AllDone(pl.dest.name, divider = whole)
        if (gone.isNotEmpty() && here == null) Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { held.free(); all = !all }.heightIn(min = 44.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(stringResource(if (all) R.string.route_show_next else R.string.route_show_all), size = 14, color = p.active, weight = FontWeight.SemiBold)
            Spacer(Modifier.width(4.dp))
            Icon(Ic.chevron, null, tint = p.active, modifier = Modifier.size(16.dp).rotate(if (all) -90f else 90f))
        }
    }
}

@Composable
private fun DoneMark() = Box(Modifier.size(stopMark()).clip(CircleShape).border(1.5.dp, P.c.dim, CircleShape), contentAlignment = Alignment.Center) {
    Icon(Ic.check, null, tint = P.c.dim, modifier = Modifier.size(14.dp))
}

/** What belongs to eating while charging: the [meal] to offer, and what happens to it. */
internal class Eating(val meal: Meal?, val onChange: (Meal) -> Unit, val onSeen: (Meal) -> Unit, val onUndo: (Undo) -> Unit)

/** Below the stop [i]: the question whether to eat there, or the way back after it was changed. */
@Composable
private fun EatHint(i: Int, pl: Planned, eat: Eating) {
    val p = P.c
    // Only until the stop is done; another meal later on is offered all the same.
    val undo = pl.undo?.takeIf { it.stop == i }
    if (undo != null) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val more = pl.shownMin - undo.before.shownMin
            Txt(if (more > 0) stringResource(R.string.route_eat_changed, more) else stringResource(R.string.route_eat_changed_same), size = 13, color = p.muted, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            PButton(stringResource(R.string.undo), compact = true) { eat.onUndo(undo) }
        }
        return
    }
    val meal = eat.meal?.takeIf { it.stop == i } ?: return
    val shape = RoundedCornerShape(14.dp)
    Dismissible(meal.key, true, { eat.onSeen(meal) }) { close ->
        Column(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.border, shape).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.route_eat), size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                CloseButton(close)
            }
            Spacer(Modifier.height(4.dp))
            val more = meal.choice.minutes ?: 0
            Txt(if (more > 0) stringResource(R.string.route_eat_text, more) else stringResource(R.string.route_eat_text_same), size = 13, color = p.muted)
            Spacer(Modifier.height(10.dp))
            PButton(stringResource(R.string.route_change_stop), Modifier.fillMaxWidth(), compact = true) { eat.onChange(meal) }
        }
    }
}

/** A stop that is done, in the opened list. */
@Composable
private fun DoneRow(st: app.plumen.route.Stop, onClick: () -> Unit) {
    val p = P.c
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        DoneMark()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(st.at.charger.label(), size = 15, color = p.dim, maxLines = if (largeFont) 2 else 1)
            Txt(stringResource(R.string.route_done), size = 12, color = p.dim)
        }
        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
    }
}

/** After the last stop: only the destination is left. */
@Composable
private fun AllDone(dest: String, divider: Boolean) {
    val p = P.c
    if (divider) Divider()
    Row(Modifier.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        DoneMark(); Spacer(Modifier.width(12.dp)); Txt(stringResource(R.string.route_all_done), size = 15)
    }
    Divider()
    Row(Modifier.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(stopMark()).clip(CircleShape).border(1.5.dp, p.active, CircleShape), contentAlignment = Alignment.Center) { Icon(Ic.flag, null, tint = p.active, modifier = Modifier.size(14.dp)) }
        Spacer(Modifier.width(12.dp))
        Txt(dest, size = 15)
    }
}
