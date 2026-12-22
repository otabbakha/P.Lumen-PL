package app.plumen.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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

/** The command under the round buttons: what it is, how far it got, and why it failed. */
@Composable
fun CommandCard(c: CommandProgress, canRetry: Boolean, onRetry: () -> Unit) {
    val p = P.c
    var details by remember(c.id) { mutableStateOf(false) }
    c.report?.let { r -> if (details) CommandReportSheet(r, canRetry, onRetry) { details = false } }
    Card(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, padding = 14.dp,
        borderColor = if (c.finished) p.green.copy(alpha = 0.35f) else p.border.copy(alpha = 0.6f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon(c.cmd), null, tint = p.active, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Txt(stringResource(title(c)), size = 15, maxLines = 1)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            StepMark(c.state(CommandStep.SENT), stringResource(R.string.cmd_step_sent), Alignment.Start, TextAlign.Start)
            StepLine(c.state(CommandStep.SENT), Modifier.weight(1f))
            StepMark(c.state(CommandStep.ACCEPTED), stringResource(R.string.cmd_step_accepted), Alignment.CenterHorizontally, TextAlign.Center)
            StepLine(c.state(CommandStep.ACCEPTED), Modifier.weight(1f))
            StepMark(c.state(CommandStep.DONE), stringResource(R.string.cmd_step_done), Alignment.End, TextAlign.End)
        }
        if (c.running && c.slow) Txt(stringResource(R.string.cmd_slow), size = 12, color = p.yellow, modifier = Modifier.padding(top = 8.dp))
        c.error?.let { e ->
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(e), size = 13, color = p.red, modifier = Modifier.weight(1f))
                if (c.report?.problem?.canRetry != false) {
                    Spacer(Modifier.width(10.dp))
                    SmallButton(stringResource(R.string.try_again), Ic.refresh, enabled = canRetry, onClick = onRetry)
                }
                if (c.report != null) {
                    Spacer(Modifier.width(8.dp))
                    DetailsButton { details = true }
                }
            }
        }
    }
}

/** One line while the last command has failed and no newer one is shown; a tap opens what happened. The buttons stay as they are. */
@Composable
fun LastCommandFailed(r: CommandReport) {
    val p = P.c
    var details by remember(r) { mutableStateOf(false) }
    if (details) CommandReportSheet(r, canRetry = false, onRetry = null) { details = false }
    Card(Modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { details = true }, padding = 14.dp) {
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
        }
    }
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
private fun StepMark(s: StepState, label: String, side: Alignment.Horizontal, align: TextAlign) {
    val p = P.c
    val color by animateColorAsState(
        when (s) { StepState.ACTIVE -> p.active; StepState.OK -> p.green; StepState.FAILED -> p.red; StepState.NEXT -> p.dim }, tween(250), label = "step",
    )
    Column(Modifier.width(84.dp), horizontalAlignment = side) {
        val filled = s == StepState.OK || s == StepState.FAILED
        Box(
            Modifier.size(18.dp).clip(CircleShape)
                .then(if (filled) Modifier.background(color) else Modifier.border(2.dp, if (s == StepState.NEXT) p.border else color, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            if (s == StepState.OK) Icon(Ic.check, null, tint = p.background, modifier = Modifier.size(12.dp))
            if (s == StepState.FAILED) Txt("!", size = 11, color = p.background, weight = FontWeight.Bold)
        }
        Spacer(Modifier.height(5.dp))
        Txt(label, size = 11, color = color, align = align)
    }
}

/** The line behind a step, mint once it is done. */
@Composable
private fun StepLine(before: StepState, modifier: Modifier) {
    val p = P.c
    Box(modifier.padding(top = 8.dp).height(2.dp).background(if (before == StepState.OK) p.green else p.border))
}
