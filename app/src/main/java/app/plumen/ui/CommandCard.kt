package app.plumen.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.remote.Command
import app.plumen.remote.CommandProgress
import app.plumen.remote.CommandReport
import app.plumen.remote.CommandStep
import app.plumen.remote.StepState

private fun icon(c: Command): ImageVector = when (c) {
    Command.CLIMATE_ON, Command.CLIMATE_OFF, Command.PROGRAMS -> Ic.fan
    Command.CHARGE_START, Command.CHARGE_STOP -> Ic.bolt
    Command.WAKE -> Ic.remote
    Command.HORN -> Ic.horn
    Command.LIGHTS -> Ic.lights
    Command.LOCK -> Ic.lock
    Command.UNLOCK -> Ic.unlock
}

@StringRes
private fun title(c: CommandProgress): Int = if (c.setting) R.string.cmd_delayed else c.cmd.label

@get:StringRes
val Command.label: Int get() = when (this) {
    Command.CLIMATE_ON -> R.string.cmd_climate_on
    Command.CLIMATE_OFF -> R.string.cmd_climate_off
    Command.CHARGE_START -> R.string.cmd_charge_start
    Command.CHARGE_STOP -> R.string.cmd_charge_stop
    Command.WAKE -> R.string.cmd_wake
    Command.PROGRAMS -> R.string.cmd_programs
    Command.HORN -> R.string.cmd_horn
    Command.LIGHTS -> R.string.cmd_lights
    Command.LOCK -> R.string.cmd_lock
    Command.UNLOCK -> R.string.cmd_unlock
}

/** The command under the round buttons: what it is, how far it got, and why it failed. [canSend]: remote control is ready and the phone is online. A failed one can be put away. */
@Composable
fun CommandCard(c: CommandProgress, canSend: Boolean, onRetry: () -> Unit, onClimateOff: () -> Unit, onReport: () -> Unit, onClose: () -> Unit) {
    val p = P.c
    var details by remember(c.id) { mutableStateOf(false) }
    // Every confirmed step turns green at once; then the line runs to the next one, which starts after that.
    val still = rememberAnimationsOff()
    var at by remember(c.id) { mutableIntStateOf(c.reached) }
    val line = remember(c.id) { Animatable(1f) }
    val full by remember(c.id) { derivedStateOf { line.value >= 1f } }
    LaunchedEffect(c.id, c.reached) {
        suspend fun run() = line.animateTo(1f, tween(((1f - line.value) * LINE_MS).toInt(), easing = LinearEasing))
        if (still || c.reached < at) { line.snapTo(1f); at = c.reached }
        if (line.value < 1f) run()
        while (at < c.reached) {
            line.snapTo(if (at + 1 < CommandStep.entries.size) 0f else 1f)
            at++
            run()
        }
    }
    val settled = at == c.reached && full
    c.report?.let { r -> if (details) CommandReportSheet(r, canSend, onRetry) { details = false } }
    val failed = c.error != null && settled
    Dismissible(c.id, failed, onClose) { close -> Card(
        Modifier.padding(top = CARD_GAP).semantics { liveRegion = LiveRegionMode.Polite }, padding = 14.dp,
        borderColor = if (c.finished && settled) p.green.copy(alpha = 0.35f) else p.border.copy(alpha = 0.6f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon(c.cmd), null, tint = p.active, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Txt(stringResource(title(c)), size = 15, maxLines = 1, modifier = Modifier.weight(1f))
            if (failed) {
                Spacer(Modifier.width(10.dp))
                CloseButton(close)
            }
        }
        Spacer(Modifier.height(10.dp))
        fun lineAt(i: Int): Float = if (i < at - 1) 1f else if (i == at - 1) line.value else 0f
        val steps = CommandStep.entries.map { of ->
            val mark = c.drawn(of, at, full)
            mark to stepColor(mark, still)
        }
        // The line runs from circle to circle; the names stand below, so their width does not push it away.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            steps.forEachIndexed { i, (mark, color) ->
                if (i > 0) StepLine({ lineAt(i - 1) }, Modifier.weight(1f).padding(horizontal = 4.dp))
                StepCircle(mark, color, still)
            }
        }
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val last = if (c.notStarted && settled) R.string.cmd_step_not_started else if (c.cmd == Command.CLIMATE_ON) R.string.cmd_step_running else R.string.cmd_step_done
            listOf(R.string.cmd_step_sent to TextAlign.Start, R.string.cmd_step_accepted to TextAlign.Center, last to TextAlign.End).forEachIndexed { i, (name, align) ->
                Txt(stringResource(name), size = 11, color = steps[i].second, align = align, modifier = Modifier.weight(1f))
            }
        }
        if (c.running && c.slow) Txt(stringResource(R.string.cmd_slow), size = 12, color = p.yellow, modifier = Modifier.padding(top = 8.dp))
        if (c.notStarted) { if (settled) c.report?.let { NotStarted(it, canSend, onRetry, onReport) } }
        else c.error?.takeIf { settled }?.let { e ->
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(e), size = 13, color = if (c.unconfirmed) p.active else p.red, modifier = Modifier.weight(1f))
                if (c.report?.problem?.canRetry != false && !c.offersClimateOff) {
                    Spacer(Modifier.width(10.dp))
                    SmallButton(stringResource(R.string.try_again), Ic.refresh, enabled = canSend, onClick = onRetry)
                }
                // The two buttons below are all there is to do.
                if (c.report != null && !(c.offersClimateOff && c.unconfirmed)) {
                    Spacer(Modifier.width(8.dp))
                    DetailsButton { details = true }
                }
            }
            if (c.offersClimateOff) TwoButtons(stringResource(R.string.try_again), Ic.refresh, canSend, onRetry, stringResource(R.string.cmd_climate_off), Ic.fan, canSend, onClimateOff)
        }
    } }
}

/** The climate control is still off: the reason the car gave, or what to check. */
@Composable
private fun NotStarted(r: CommandReport, canSend: Boolean, onRetry: () -> Unit, onReport: () -> Unit) {
    val p = P.c
    val why: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Txt(stringResource(R.string.climate_not_started), size = 13, color = p.red)
            Txt(stringResource(r.explain, r.explainArg), size = 13, modifier = Modifier.padding(top = 2.dp))
        }
    }
    if (r.climate != null && !largeFont) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        why(Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        SmallButton(stringResource(R.string.try_again), Ic.refresh, enabled = canSend, onClick = onRetry)
    } else {
        why(Modifier.fillMaxWidth().padding(top = 10.dp))
        if (r.climate != null) SmallButton(stringResource(R.string.try_again), Ic.refresh, canSend, Modifier.fillMaxWidth().padding(top = 10.dp), onClick = onRetry)
        else TwoButtons(stringResource(R.string.try_again), Ic.refresh, canSend, onRetry, stringResource(R.string.cmd_report), Ic.doc, true, onReport)
    }
}

/** Two buttons, equally wide. Narrow screens leave out the icons, a very large font puts one below the other. */
@Composable
private fun TwoButtons(retry: String, retryIcon: ImageVector, retryOn: Boolean, onRetry: () -> Unit, off: String, offIcon: ImageVector, offOn: Boolean, onOff: () -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        // What is left of half the width beside the longer text.
        val rest = remember(retry, off, maxWidth, density, style) {
            val text = listOf(retry, off).maxOf { measurer.measure(it, style.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false).size.width }
            with(density) { ((constraints.maxWidth - 8.dp.toPx()) / 2 - text).toDp() }
        }
        val icons = rest >= 40.dp || rest < 14.dp
        val side = if (rest < 14.dp) 12.dp else ((rest - if (icons) 24.dp else 2.dp) / 2).coerceAtMost(12.dp)
        val buttons: @Composable (Modifier) -> Unit = { m ->
            SmallButton(retry, retryIcon.takeIf { icons }, retryOn, m, side, onRetry)
            SmallButton(off, offIcon.takeIf { icons }, offOn, m, side, onOff)
        }
        if (rest < 14.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.weight(1f)) }
    }
}

/** One line while the last command has failed and no newer one is shown; a tap opens what happened, and it can be put away. The buttons stay as they are. */
@Composable
fun LastCommandFailed(r: CommandReport, onClose: () -> Unit) {
    val p = P.c
    var details by remember(r) { mutableStateOf(false) }
    if (details) CommandReportSheet(r, canRetry = false, onRetry = null) { details = false }
    Dismissible(r.atMs, true, onClose) { close -> Card(Modifier.padding(top = CARD_GAP).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { details = true }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.alert, null, tint = p.red, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Txt(stringResource(R.string.cmd_last_failed), size = 14, color = p.red)
                val at = r.atMs / 1000
                val today = app.plumen.domain.Stats.date(at) == app.plumen.domain.Stats.date(System.currentTimeMillis() / 1000)
                Txt(stringResource(r.title) + " · " + (if (today) Fmt.time(at) else Fmt.dateTime(at)), size = 12, color = p.muted, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(10.dp))
            Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(14.dp))
            CloseButton(close)
        }
    } }
}

/** The small red button that opens "What happened". */
@Composable
fun DetailsButton(onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.size(38.dp).clip(shape).border(1.5.dp, p.red, shape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Ic.doc, stringResource(R.string.details), tint = p.red, modifier = Modifier.size(18.dp)) }
}

@Composable
private fun stepColor(s: StepState, still: Boolean): Color {
    val p = P.c
    val color by animateColorAsState(
        when (s) { StepState.ACTIVE, StepState.WAITING -> p.active; StepState.OK -> p.green; StepState.FAILED -> p.red; StepState.NEXT -> p.dim },
        if (still) snap() else tween(250), label = "step",
    )
    return color
}

@Composable
private fun StepCircle(s: StepState, color: Color, still: Boolean) {
    val p = P.c
    val filled = s == StepState.OK || s == StepState.FAILED
    Box(
        Modifier.size(22.dp).clip(CircleShape)
            .then(if (filled) Modifier.background(color) else Modifier.border(2.dp, if (s == StepState.NEXT) p.border else color, CircleShape)),
        contentAlignment = Alignment.Center,
    ) {
        when (s) {
            StepState.OK -> Icon(Ic.check, null, tint = p.background, modifier = Modifier.size(13.dp))
            StepState.FAILED -> Icon(Ic.close, null, tint = p.background, modifier = Modifier.size(13.dp))
            StepState.ACTIVE -> if (still) CircleFill(color) { 0.5f } else Breathing(color)
            StepState.WAITING -> CircleFill(color) { 0.5f }
            StepState.NEXT -> Unit
        }
    }
}

/** The step under way: fills and empties softly, two seconds each time, however long it takes. */
@Composable
private fun Breathing(color: Color) {
    val breath = rememberInfiniteTransition(label = "breath").animateFloat(0f, 1f, infiniteRepeatable(tween(1000, easing = EaseInOut), RepeatMode.Reverse), label = "breath")
    CircleFill(color) { breath.value }
}

@Composable
private fun CircleFill(color: Color, scale: () -> Float) =
    Box(Modifier.size(16.dp).graphicsLayer { scaleX = scale(); scaleY = scale() }.background(color, CircleShape))

/** The line to the next step; it runs there ([full] from 0 to 1) once the step before it is confirmed. */
@Composable
private fun StepLine(full: () -> Float, modifier: Modifier) {
    val p = P.c
    Box(modifier.height(2.dp).background(p.border)) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = full(); transformOrigin = TransformOrigin(0f, 0.5f) }.background(p.green))
    }
}

private const val LINE_MS = 400

/** Between the round buttons and the card; it closes together with the card. */
private val CARD_GAP = 16.dp

@Composable fun TmpClimate(page: String) {
    fun rep(pr: app.plumen.remote.CommandProblem, r: app.plumen.remote.ClimateStart.Reason? = null, l: Int? = null) = CommandReport(Command.CLIMATE_ON, 1, pr, emptyList(), "Peugeot", r, l)
    val run = CommandProgress(1, Command.CLIMATE_ON, step = app.plumen.remote.CommandStep.DONE)
    val no = app.plumen.remote.CommandProblem.NOT_STARTED; val un = app.plumen.remote.CommandProblem.UNCONFIRMED
    val list = listOf(run, run.copy(id = 2, error = no.text, report = rep(no, app.plumen.remote.ClimateStart.Reason.DOOR)), run.copy(id = 3, error = no.text, report = rep(no, null, 50)), run.copy(id = 4, error = no.text, report = rep(no)), run.copy(id = 5, error = un.text, report = rep(un)))
    Column(Modifier.fillMaxWidth().background(P.c.background).padding(top = 44.dp, start = 12.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (if (page.endsWith("b")) list.drop(3) else if (page.endsWith("a")) list.take(3) else list).forEach { CommandCard(it, true, {}, {}, {}, {}) }
    }
}
