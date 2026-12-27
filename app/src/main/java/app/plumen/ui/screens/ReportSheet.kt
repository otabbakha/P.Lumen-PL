package app.plumen.ui.screens

import android.content.ActivityNotFoundException
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.plumen.R
import app.plumen.domain.Stats
import app.plumen.export.Exporter
import app.plumen.export.ReportMail
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
import app.plumen.ui.Fmt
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
import java.io.IOException
import java.time.LocalDate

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
    // The mail app was opened with the report; still known after coming back from there.
    var sent by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val made by produceState<Report?>(null) {
        value = withContext(Dispatchers.IO) { vm.fullReport(ctx).let { Report(it, ReportMail.zip(it).size.toLong()) } }
    }
    val save = rememberZipSave { ReportMail.text(words, if (attach) snapshotFlow { made }.filterNotNull().first().text else null) }
    if (noApp) {
        NoMailApp(save, { noApp = false }, onDismiss)
        return
    }
    Sheet(stringResource(R.string.report_problem), onDismiss) {
        Txt(stringResource(R.string.report_ask), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(6.dp))
        Field(words, { words = it }, stringResource(R.string.report_example), singleLine = false, minLines = 4, hint = true)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(attach, role = Role.Checkbox) { attach = it; if (!it) sent = false }.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tick(attach)
            Spacer(Modifier.width(12.dp))
            Column {
                Txt(stringResource(R.string.report_attach), size = 14)
                Txt(made?.let { stringResource(R.string.report_size, Fmt.size(it.zipped)) } ?: stringResource(R.string.report_days), size = 12, color = p.dim)
            }
        }
        Spacer(Modifier.height(10.dp))
        val ready = ReportMail.ready(words)
        PButton(
            stringResource(R.string.report_send), Modifier.fillMaxWidth(), icon = Ic.send,
            main = true, enabled = ready && (!attach || made != null), busy = busy,
        ) {
            busy = true; failed = false
            scope.launch {
                try {
                    val uri = made?.text.takeIf { attach }?.let { text ->
                        val f = withContext(Dispatchers.IO) { Exporter.file(ctx, ReportMail.zipName(LocalDate.now(Stats.zone))).apply { writeBytes(ReportMail.zip(ReportMail.text(words, text))) } }
                        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    }
                    ReportMail.open(ctx, words, uri)
                    sent = uri != null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ActivityNotFoundException) {
                    noApp = true
                } catch (e: Exception) {
                    failed = true
                } finally { busy = false }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuietButton(Ic.eye, stringResource(if (show) R.string.report_hide else R.string.report_show), Modifier.weight(1f)) { show = !show }
            // Also without a description, and also when the report does not go along with the mail.
            QuietButton(
                if (copied) Ic.check else Ic.copy, stringResource(if (copied) R.string.copied else R.string.report_copy), Modifier.weight(1f),
                tint = if (copied) p.green else p.text,
            ) {
                scope.launch {
                    copyText(ctx, "report", ReportMail.copy(words, withContext(Dispatchers.IO) { vm.problemReport() }))
                    copied = true
                    delay(1500)
                    copied = false
                }
            }
            // Without the report and without a description there is nothing to save.
            QuietButton(Ic.zip, stringResource(if (save.busy) R.string.report_creating else R.string.report_zip), Modifier.weight(1f), busy = save.busy, enabled = attach || words.isNotBlank()) { save.start() }
        }
        Unfold(show) {
            val shape = RoundedCornerShape(12.dp)
            // Exactly what the file holds.
            val lines = remember(made, words, attach) {
                val own = words.trim().ifEmpty { null }?.lines().orEmpty()
                if (!attach) own else made?.let { (if (own.isEmpty()) own else own + "") + it.lines }
            }
            if (lines == null) DotSpinner(20.dp, p.gold, Modifier.padding(10.dp))
            else LazyColumn(Modifier.fillMaxWidth().padding(top = 6.dp).height(220.dp).clip(shape).background(p.background).border(1.dp, p.border, shape).padding(10.dp)) {
                items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp, color = p.muted) }
            }
        }
        if (failed) ResultLine(false, stringResource(R.string.report_failed))
        SaveResult(save)
        // Some mail apps leave the file out without a word.
        if (sent) SheetNote(stringResource(R.string.report_mail_missing), P.c.muted)
        SheetNote(stringResource(R.string.report_without))
        SheetNote(stringResource(R.string.report_mail_note))
    }
}

/** The report as [text] and how large it is as a file. */
private class Report(val text: String, val zipped: Long) {
    val lines by lazy { text.lines() }
}

/** Saving the report where the user chooses, in Android's own dialog. */
private class ZipSave(val start: () -> Unit) {
    var busy by mutableStateOf(false)
    var saved by mutableStateOf(false)
    var failed by mutableStateOf(false)
}

@Composable
private fun rememberZipSave(text: suspend () -> String): ZipSave {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(text)
    val holder = remember { arrayOfNulls<ZipSave>(1) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val s = holder[0]
        if (uri != null && s != null) scope.launch {
            s.busy = true; s.failed = false; s.saved = false
            try {
                val content = now()
                withContext(Dispatchers.IO) { (ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("open")).use { it.write(ReportMail.zip(content)) } }
                s.saved = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nothing half stays behind.
                withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri) } }
                s.failed = true
            } finally { s.busy = false }
        }
    }
    return remember {
        ZipSave {
            val s = holder[0]!!
            s.failed = false; s.saved = false
            try { create.launch(ReportMail.zipName(LocalDate.now(Stats.zone))) } catch (e: ActivityNotFoundException) { s.failed = true }
        }.also { holder[0] = it }
    }
}

/** How saving went. In the sheet itself, because the app's pop-up would be behind it. */
@Composable
private fun SaveResult(s: ZipSave) {
    val p = P.c
    if (s.saved) ResultLine(true, stringResource(R.string.report_saved))
    if (s.failed) {
        val shape = RoundedCornerShape(12.dp)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).border(1.5.dp, p.red, shape).padding(12.dp)) {
            Icon(Ic.alert, null, tint = p.red, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Txt(stringResource(R.string.report_not_saved), size = 13, color = p.red)
        }
    }
}

/** A button without a border, its icon above the text, for things beside the main button. */
@Composable
private fun QuietButton(icon: ImageVector, text: String, modifier: Modifier, tint: Color = P.c.text, busy: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.4f).padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (busy) DotSpinner(20.dp, P.c.gold) else Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(5.dp))
        Txt(text, size = 12, color = P.c.muted, maxLines = 2, align = TextAlign.Center)
    }
}

/** No mail app on this phone: the address, and the report as a file to send in another way. */
@Composable
private fun NoMailApp(save: ZipSave, onBack: () -> Unit, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    Sheet(stringResource(R.string.report_no_app), onDismiss) {
        Txt(stringResource(R.string.report_no_app_text), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(ReportMail.ADDRESS, size = 14, modifier = Modifier.weight(1f).padding(start = 4.dp))
            PButton(stringResource(R.string.copy), icon = Ic.copy) { copyText(ctx, "address", ReportMail.ADDRESS) }
        }
        Spacer(Modifier.height(14.dp))
        PButton(stringResource(if (save.busy) R.string.report_creating else R.string.report_zip), Modifier.fillMaxWidth(), icon = Ic.zip, main = true, busy = save.busy) { save.start() }
        SaveResult(save)
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.back), Modifier.fillMaxWidth(), onClick = onBack)
    }
}
