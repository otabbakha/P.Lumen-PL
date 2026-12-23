package app.plumen.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.plumen.R
import app.plumen.export.Exporter
import app.plumen.export.ReportMail
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.Unfold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A problem in the user's own words, with the app's details and log if wanted; their mail app sends it. */
@Composable
internal fun ReportSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var words by rememberSaveable { mutableStateOf("") }
    var attach by rememberSaveable { mutableStateOf(true) }
    var show by remember { mutableStateOf(false) }
    var noApp by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    // What is shown is exactly what goes along.
    val report by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) { (vm.problemReport().trimEnd() + "\n\n--- App log, last 7 days ---\n" + logReport(ctx)).take(ReportMail.MAX_CHARS) }
    }
    if (noApp) {
        NoMailApp(words, report.takeIf { attach }, onDismiss)
        return
    }
    Sheet(stringResource(R.string.report_problem), onDismiss) {
        Txt(stringResource(R.string.report_ask), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(6.dp))
        Field(words, { words = it }, stringResource(R.string.report_example), singleLine = false, minLines = 4, hint = true)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(attach, role = Role.Checkbox) { attach = it }.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tick(attach)
            Spacer(Modifier.width(12.dp))
            Txt(stringResource(R.string.report_attach), size = 14)
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PButton(stringResource(if (show) R.string.report_hide else R.string.report_show), Modifier.weight(1f), icon = Ic.info, compact = true) { show = !show }
            // Also without a description, and also when the report does not go along with the mail.
            PButton(
                stringResource(if (copied) R.string.copied else R.string.report_copy), Modifier.weight(1f), icon = if (copied) Ic.check else Ic.copy,
                accent = if (copied) p.green else null, compact = true,
            ) {
                scope.launch {
                    copyReport(ctx, words, snapshotFlow { report }.filterNotNull().first())
                    copied = true
                    delay(1500)
                    copied = false
                }
            }
        }
        Unfold(show) {
            val shape = RoundedCornerShape(12.dp)
            val lines = remember(report) { report?.lines() }
            if (lines == null) DotSpinner(20.dp, p.gold, Modifier.padding(10.dp))
            else LazyColumn(Modifier.fillMaxWidth().height(220.dp).clip(shape).background(p.background).border(1.dp, p.border, shape).padding(10.dp)) {
                items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp, color = p.muted) }
            }
            Txt(stringResource(R.string.report_without), size = 12, color = p.dim, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        }
        Spacer(Modifier.height(12.dp))
        val ready = ReportMail.ready(words)
        PButton(
            stringResource(R.string.report_send), Modifier.fillMaxWidth(), icon = Ic.upload,
            selected = ready, enabled = ready && (!attach || report != null), busy = busy,
        ) {
            busy = true; failed = false
            scope.launch {
                try {
                    val uri = report.takeIf { attach }?.let { text ->
                        val f = withContext(Dispatchers.IO) { Exporter.file(ctx, ReportMail.FILE).apply { writeText(text) } }
                        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    }
                    ctx.startActivity(ReportMail.intent(words, uri))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ActivityNotFoundException) {
                    noApp = true
                } catch (e: Exception) {
                    failed = true
                } finally { busy = false }
            }
        }
        if (failed) ResultLine(false, stringResource(R.string.report_failed))
        SheetNote(stringResource(R.string.report_mail_note))
    }
}

/** The user's words, if any, and the report below, to the clipboard. */
private fun copyReport(ctx: Context, words: String, report: String?) = copyText(ctx, "report", ReportMail.copy(words, report))

/** No mail app on this phone: the address and the text to send in another way. */
@Composable
private fun NoMailApp(words: String, report: String?, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    Sheet(stringResource(R.string.report_no_app), onDismiss) {
        Txt(stringResource(R.string.report_no_app_text), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(ReportMail.ADDRESS, size = 14, modifier = Modifier.weight(1f).padding(start = 4.dp))
            PButton(stringResource(R.string.copy), icon = Ic.copy) { copied = false; copyText(ctx, "address", ReportMail.ADDRESS) }
        }
        Spacer(Modifier.height(14.dp))
        PButton(stringResource(R.string.report_copy), Modifier.fillMaxWidth(), icon = Ic.copy, selected = true) {
            copyReport(ctx, words, report)
            copied = true
        }
        if (copied) ResultLine(true, stringResource(R.string.report_copied))
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.close), Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}
