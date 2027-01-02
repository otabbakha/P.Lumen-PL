package app.plumen.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.plumen.BuildConfig
import app.plumen.R
import app.plumen.domain.Redact
import app.plumen.domain.Stats
import app.plumen.remote.CommandReport
import app.plumen.remote.ReportStep
import app.plumen.remote.StepAt
import app.plumen.ui.screens.copyText
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(Stats.zone)

private fun icon(s: ReportStep): ImageVector = when (s) {
    ReportStep.STARTED -> Ic.clock
    ReportStep.SENT -> Ic.remote
    ReportStep.RETRY, ReportStep.IN_PROGRESS -> Ic.refresh
    ReportStep.ACCEPTED, ReportStep.ACTIVATED -> Ic.check
    ReportStep.NO_CONNECTION, ReportStep.LOST -> Ic.cloudOff
    ReportStep.NO_ANSWER, ReportStep.CAR_ERROR, ReportStep.UNCONFIRMED, ReportStep.WAKING, ReportStep.FORWARDED -> Ic.car
    ReportStep.REFUSED, ReportStep.LIMIT -> Ic.close
}

/** The text of step [i]; a connection that took long says how long. */
private fun text(ctx: Context, steps: List<StepAt>, i: Int): String {
    val s = steps[i]
    val sec = if (i > 0) ((s.atMs - steps[i - 1].atMs) / 1000).toInt() else 0
    return if (s.step == ReportStep.NO_ANSWER || s.step == ReportStep.NO_CONNECTION && sec >= 5) ctx.getString(R.string.rep_no_answer_after, sec)
    else ctx.getString(s.step.text)
}

/** What is copied: no VIN, account or location (the report holds none; Redact makes sure). */
private fun export(ctx: Context, r: CommandReport): String = buildString {
    appendLine("P.Lumen ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}")
    appendLine("${ctx.getString(r.title)} · ${at(r.atMs).format(STAMP)}")
    r.steps.forEachIndexed { i, s -> appendLine(listOfNotNull(at(s.atMs).format(CLOCK), text(ctx, r.steps, i), s.detail).joinToString(" | ")) }
    append(ctx.getString(r.explain, r.explainArg))
}.let { Redact.text(it) }

/** "What happened": the way of a failed command, step by step, and what it means. [onRetry] null: only to read. */
@Composable
fun CommandReportSheet(r: CommandReport, canRetry: Boolean, onRetry: (() -> Unit)?, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    Sheet(stringResource(R.string.what_happened), onDismiss) {
        Txt(stringResource(r.title) + " · " + Fmt.dateTime(r.atMs / 1000), size = 13, color = p.muted)
        Spacer(Modifier.height(12.dp))
        SheetCard {
            r.steps.forEachIndexed { i, s ->
                row {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon(s.step), null, tint = p.muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Txt(at(s.atMs).format(CLOCK), size = 14, color = p.muted)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Txt(text(ctx, r.steps, i), size = 14, color = if (s.step.failed) p.red else p.text, align = TextAlign.End)
                            s.detail?.let { Txt(it, size = 12, color = p.dim, align = TextAlign.End) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(padding = 14.dp) { Txt(stringResource(r.explain, r.explainArg), size = 14) }
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(R.string.report_note), size = 12, color = p.dim)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PButton(stringResource(R.string.copy), Modifier.weight(1f), icon = Ic.copy) { copyText(ctx, "command", export(ctx, r)) }
            if (onRetry != null && r.problem.canRetry) {
                PButton(stringResource(R.string.try_again), Modifier.weight(1f), icon = Ic.refresh, enabled = canRetry) { onDismiss(); onRetry() }
            }
        }
    }
}
