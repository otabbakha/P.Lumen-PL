package app.plumen.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.BuildConfig
import app.plumen.R
import app.plumen.core.AppLog
import app.plumen.core.LogEntry
import app.plumen.core.LogEvent
import app.plumen.core.LogLevel
import app.plumen.core.LogText
import app.plumen.domain.Redact
import app.plumen.domain.Stats
import app.plumen.export.Exporter
import app.plumen.remote.Command
import app.plumen.ui.BottomBarHeight
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.ChipFlow
import app.plumen.ui.Divider
import app.plumen.ui.Field
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Segmented
import app.plumen.ui.ToggleRow
import app.plumen.ui.Txt
import app.plumen.ui.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CODE = Regex("@(text|command):(\\w+)")
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
private val SHORT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

/** Texts stored by name, in the app's language. */
private fun resolve(ctx: Context, arg: String): String = CODE.replace(arg) { m ->
    val name = m.groupValues[2]
    when (m.groupValues[1]) {
        "text" -> LogText.entries.firstOrNull { it.name == name }?.let { ctx.getString(it.res) }
        else -> Command.entries.firstOrNull { it.name == name }?.let { ctx.getString(it.label) }
    } ?: name
}

/** An entry as shown: its text and the line below. A crash keeps its whole report in [detail]. */
private data class LogLine(val entry: LogEntry, val text: String, val sub: String?, val detail: String?)

private fun line(ctx: Context, e: LogEntry): LogLine {
    val args = e.args.map { resolve(ctx, it) }
    val shown = args.take(e.event.args)
    val extra = args.getOrNull(e.event.args)?.ifBlank { null }
    val crash = e.event == LogEvent.CRASH
    return LogLine(e, ctx.getString(e.event.text, *Array(e.event.args) { shown.getOrElse(it) { "–" } }), extra.takeIf { !crash }, extra.takeIf { crash })
}

/** What is copied or shared: without VIN and account, and without the location unless [location] is on. */
private fun export(lines: List<LogLine>, location: Boolean): String = buildString {
    appendLine("P.Lumen ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}")
    lines.forEach { l ->
        val at = Instant.ofEpochMilli(l.entry.atMs).atZone(Stats.zone).format(STAMP)
        appendLine(listOfNotNull(at, l.entry.event.level.name, l.text, l.sub).joinToString(" | "))
        l.detail?.let { appendLine(it) }
    }
}.let { Redact.text(it, location) }

/** The whole log for a problem report: always without VIN, account and location. */
internal fun logReport(ctx: Context): String = export(AppLog.read().map { line(ctx, it) }, location = false)

/** The hidden app log over the whole screen, above the bottom bar (see MainViewModel.appLog). */
@Composable
fun AppLogPage(vm: MainViewModel, modifier: Modifier) {
    val opened by vm.appLog.collectAsStateWithLifecycle()
    val start = opened ?: return
    var level by remember(start) { mutableStateOf(start) }
    BackHandler { vm.appLog.value = null }
    val p = P.c
    val ctx = LocalContext.current
    val version by AppLog.version.collectAsStateWithLifecycle()
    var all by remember { mutableStateOf<List<LogLine>?>(null) }
    LaunchedEffect(version, ctx) { all = withContext(Dispatchers.IO) { AppLog.read().map { line(ctx, it) } } }
    var query by remember { mutableStateOf("") }
    // The last crash may be days old.
    var today by remember(start) { mutableStateOf(start != LogLevel.ERROR) }
    var location by remember { mutableStateOf(false) }
    val now = LocalDate.now(Stats.zone)
    val shown = remember(all, level, query, today, now) {
        all.orEmpty().filter { l ->
            l.entry.event.level == level && (!today || day(l) == now) &&
                (query.isBlank() || listOfNotNull(l.text, l.sub, l.detail).any { it.contains(query.trim(), ignoreCase = true) })
        }
    }
    Column(
        // Takes every touch, so nothing below reacts.
        modifier.background(p.background).pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding().navigationBarsPadding().padding(bottom = BottomBarHeight).imePadding().padding(horizontal = 8.dp),
    ) {
        Row(Modifier.padding(top = 18.dp, bottom = 14.dp).clickable { vm.appLog.value = null }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.back, stringResource(R.string.back), tint = p.muted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Txt(stringResource(R.string.log_title), size = 22, weight = FontWeight.SemiBold)
        }
        Segmented(LogLevel.entries.map { it to stringResource(it.title) }, level) { level = it }
        Spacer(Modifier.height(8.dp))
        Field(query, { query = it }, stringResource(R.string.search))
        Spacer(Modifier.height(4.dp))
        ChipFlow {
            Chip(stringResource(R.string.log_today), today) { today = true }
            Chip(stringResource(R.string.log_all_days), !today) { today = false }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (all != null && shown.isEmpty()) item { Txt(stringResource(R.string.log_empty), color = p.muted, modifier = Modifier.padding(4.dp)) }
            itemsIndexed(shown) { i, l ->
                if (i > 0) Divider()
                LogRow(l, now)
            }
        }
        Spacer(Modifier.height(8.dp))
        Card(padding = 8.dp) { ToggleRow(stringResource(R.string.log_location), stringResource(R.string.log_location_sub), location) { location = it } }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.copy), Modifier.weight(1f), icon = Ic.copy, enabled = shown.isNotEmpty()) {
                // The clipboard takes only about 1 MB.
                copyText(ctx, "log", export(shown, location).take(300_000))
            }
            PButton(stringResource(R.string.log_share), Modifier.weight(1f), icon = Ic.upload, enabled = shown.isNotEmpty()) {
                val f = Exporter.file(ctx, "p-lumen-log.txt")
                f.writeText(export(shown, location))
                Exporter.share(ctx, f, "text/plain")
            }
        }
    }
}

private fun day(l: LogLine): LocalDate = Instant.ofEpochMilli(l.entry.atMs).atZone(Stats.zone).toLocalDate()

@Composable
private fun LogRow(l: LogLine, today: LocalDate) {
    val p = P.c
    var open by remember(l.entry) { mutableStateOf(false) }
    val at = Instant.ofEpochMilli(l.entry.atMs).atZone(Stats.zone)
    val time = if (at.toLocalDate() == today) at.format(CLOCK) else Fmt.weekday(at.toLocalDate()) + " " + at.format(SHORT)
    val color = when (l.entry.event.level) { LogLevel.ERROR -> p.red; LogLevel.WARNING -> p.yellow; LogLevel.JOB -> p.text }
    Column(Modifier.fillMaxWidth().then(if (l.detail != null) Modifier.clickable { open = !open } else Modifier).padding(horizontal = 4.dp, vertical = 9.dp)) {
        Row {
            Text(time, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = p.dim, modifier = Modifier.width(76.dp).padding(top = 2.dp))
            Column(Modifier.weight(1f)) {
                Txt(l.text, size = 13, color = color)
                if (l.sub != null) Txt(l.sub, size = 12, color = p.dim, modifier = Modifier.padding(top = 1.dp))
            }
            if (l.detail != null) Icon(if (open) Ic.down else Ic.chevron, null, tint = p.dim, modifier = Modifier.size(16.dp))
        }
        if (open && l.detail != null) Text(
            l.detail, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = p.muted,
            modifier = Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
        )
    }
}
