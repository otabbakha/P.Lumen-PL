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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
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

/** The open charging stops below the route; with [history] the ones that are done above them. */
@Composable
internal fun StopList(pl: Planned, done: StopsDone, marks: StopsDone.Marks, arrive: List<Arrival>, play: Boolean, onGone: (Set<Int>) -> Unit, history: Boolean, onRestore: (Int) -> Unit, eat: Eating? = null, onStop: (Int) -> Unit) {
    val stops = pl.plan.stops
    if (stops.isEmpty()) return
    val leaving = done.done.filterTo(mutableSetOf()) { it !in done.seen && it in stops.indices }
    val gone = done.done.filterTo(mutableSetOf()) { it in done.seen && it in stops.indices }
    val first = stops.indices.firstOrNull { it !in gone }
    val held = rememberHeld()
    // Opened again, the list is only as high as it has to be.
    LaunchedEffect(play) { if (!play) held.free() }
    val t = rememberLeaving(leaving, play, held::hold, onGone)
    History(history, gone.sorted().map { it to stops[it].at.charger.label() }, onRestore, onClick = onStop)
    Column(held.modifier()) {
        stops.forEachIndexed { i, st ->
            key(i) {
                val row: @Composable () -> Unit = { StopRow(i, st, arrive[i], marks) { onStop(i) } }
                if (i in leaving) LeavingRow(t, RoundedCornerShape(14.dp)) { row() }
                else AnimatedVisibility(i !in gone, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Column {
                        if (first != null && i > first) Divider()
                        row()
                        if (eat != null) EatHint(i, pl, eat)
                        if (i == 0) TmpHint()
                    }
                }
            }
        }
        if (first == null) AllDone(pl.dest.name)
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

/** The stops that are done, by position and name, while [open]. Each can be brought back; [onClick] opens it where that is possible. */
@Composable
internal fun History(open: Boolean, stops: List<Pair<Int, String>>, onRestore: (Int) -> Unit, modifier: Modifier = Modifier, onClick: ((Int) -> Unit)? = null) =
    AnimatedVisibility(open && stops.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Column(modifier.padding(bottom = 8.dp)) {
            stops.forEachIndexed { n, (i, name) ->
                if (n > 0) Divider()
                DoneRow(name, onClick?.let { { it(i) } }) { onRestore(i) }
            }
        }
    }

/** Shows and hides the stops that are done. */
@Composable
internal fun HistoryButton(open: Boolean, onClick: () -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick)
        .semantics { if (open) collapse { onClick(); true } else expand { onClick(); true } }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Txt(stringResource(R.string.route_history), size = 14, color = P.c.active, weight = FontWeight.SemiBold, maxLines = 1)
    Spacer(Modifier.width(4.dp))
    Icon(Ic.chevron, null, tint = P.c.active, modifier = Modifier.size(16.dp).rotate(if (open) -90f else 90f))
}

@Composable
private fun DoneRow(name: String, onClick: (() -> Unit)?, onRestore: () -> Unit) {
    val p = P.c
    val large = largeFont
    val say = stringResource(R.string.route_restore) + ", " + name
    val restore: @Composable () -> Unit = {
        Box(Modifier.semantics { contentDescription = say }.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onRestore).heightIn(min = 48.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
            Txt(stringResource(R.string.route_restore), size = 13, color = p.active, weight = FontWeight.SemiBold)
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DoneMark()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(name, size = 15, color = p.dim, maxLines = if (large) 2 else 1)
                Txt(stringResource(R.string.route_done), size = 12, color = p.dim)
                // With a large font the name needs the whole line.
                if (large) restore()
            }
        }
        if (!large) { Spacer(Modifier.width(8.dp)); restore() }
    }
}

/** The colour of a place in a list of stops: green where the car stands. */
@Composable
internal fun StopsDone.Marks.color(i: Int): Color = if (i == here) P.c.green else P.c.active

/**
 * The [name] of the place [i] of the route, behind it whether the car is there or goes there next, and the star of a preferred network.
 * What does not fit behind the name goes below it, so none of it is cut.
 */
@Composable
internal fun StopName(i: Int, name: String, marks: StopsDone.Marks, preferred: Boolean = false, color: Color = P.c.text) {
    val word = when (i) { marks.here -> stringResource(R.string.route_here); marks.next -> stringResource(R.string.route_next); else -> null }
    val say: @Composable (String) -> Unit = { Txt(it, size = 12, weight = FontWeight.SemiBold, color = marks.color(i), maxLines = 1) }
    val liked = stringResource(R.string.route_preferred)
    val star: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.star, null, tint = P.c.active, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(3.dp))
            Txt(liked, size = 12, color = P.c.active, maxLines = 1)
        }
    }
    val large = largeFont
    val measurer = rememberTextMeasurer(); val font = LocalTextStyle.current
    BoxWithConstraints {
        val room = constraints.maxWidth
        val fits = with(LocalDensity.current) {
            fun wide(text: String, size: Int, weight: FontWeight = FontWeight.Normal) = measurer.measure(text, font.copy(fontSize = size.sp, fontWeight = weight, letterSpacing = 0.sp), maxLines = 1).size.width
            val rest = (if (word == null) 0 else wide(" · $word", 12, FontWeight.SemiBold)) + if (preferred) wide(liked, 12) + 22.dp.roundToPx() else 0
            // Two pixels for rounding.
            wide(name, 15) + rest + 2 <= room
        }
        // Only a name that stands alone with its star is cut, as long as the font is not large.
        if (fits || word == null && !large) Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(name, size = 15, color = color, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            if (word != null) say(" · $word")
            if (preferred) { Spacer(Modifier.width(6.dp)); star() }
        } else Column {
            Txt(name, size = 15, color = color, maxLines = 2)
            @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (word != null) say(word)
                if (preferred) star()
            }
        }
    }
}

/** After the last stop: only the destination is left. */
@Composable
private fun AllDone(dest: String) {
    val p = P.c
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
