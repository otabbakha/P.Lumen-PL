package app.plumen.core

import android.content.Context
import androidx.annotation.StringRes
import app.plumen.R
import app.plumen.domain.Redact
import app.plumen.remote.Command
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.time.Instant
import java.time.ZoneId

enum class LogLevel(@StringRes val title: Int) { ERROR(R.string.log_errors), WARNING(R.string.log_warnings), JOB(R.string.log_jobs) }

/** Everything the app log can say. The first [args] values belong into [text]; one more is the line below. */
enum class LogEvent(val level: LogLevel, @StringRes val text: Int, val args: Int = 0) {
    BACKGROUND_RUN(LogLevel.JOB, R.string.log_background, 1),
    FETCH_START(LogLevel.JOB, R.string.log_fetch_start),
    STATUS_READ(LogLevel.JOB, R.string.log_status_read, 1),
    FETCH_DONE(LogLevel.JOB, R.string.log_fetch_done),
    FETCH_DONE_TRIPS(LogLevel.JOB, R.string.log_fetch_done_trips, 3),
    COMMAND_SENT(LogLevel.JOB, R.string.log_command_sent, 1),
    COMMAND_ACCEPTED(LogLevel.JOB, R.string.log_command_accepted, 1),
    COMMAND_UNDERWAY(LogLevel.JOB, R.string.log_command_underway, 1),
    NOTIFICATION(LogLevel.JOB, R.string.log_notification, 1),
    SMS_REQUESTED(LogLevel.JOB, R.string.log_sms_requested),
    SIGNED_IN(LogLevel.JOB, R.string.log_signed_in),
    CARS_READ(LogLevel.JOB, R.string.log_cars_read, 1),
    REMOTE_CHECKED(LogLevel.JOB, R.string.log_remote_checked),
    CHARGES_MATCHED(LogLevel.JOB, R.string.log_charges_matched, 1),
    TRIPS_RECALCULATED(LogLevel.JOB, R.string.log_trips_recalculated, 1),
    PROGRAMS_CHANGED(LogLevel.JOB, R.string.log_programs_changed, 2),
    BACKUP_SAVED(LogLevel.JOB, R.string.log_backup_saved, 1),
    MAP_HOUSES(LogLevel.JOB, R.string.log_map_houses, 3),

    CRASH(LogLevel.ERROR, R.string.log_crash, 1),
    FETCH_FAILED(LogLevel.ERROR, R.string.log_fetch_failed),
    TRIPS_FAILED(LogLevel.ERROR, R.string.log_trips_failed),
    SIGN_IN_FAILED(LogLevel.ERROR, R.string.log_sign_in_failed),
    CARS_FAILED(LogLevel.ERROR, R.string.log_cars_failed),
    SIGN_IN_EXPIRED(LogLevel.ERROR, R.string.log_sign_in_expired),
    COMMAND_FAILED(LogLevel.ERROR, R.string.log_command_failed, 1),
    SMS_FAILED(LogLevel.ERROR, R.string.log_sms_failed),
    REMOTE_CHECK_FAILED(LogLevel.ERROR, R.string.log_remote_check_failed),
    BACKUP_FAILED(LogLevel.ERROR, R.string.log_backup_failed),
    ACTION_FAILED(LogLevel.ERROR, R.string.log_action_failed),

    TRIP_SKIPPED(LogLevel.WARNING, R.string.log_trip_skipped),
    PART_FAILED(LogLevel.WARNING, R.string.log_part_failed, 1),
    NO_CAR(LogLevel.WARNING, R.string.log_no_car),
    LIMITED(LogLevel.WARNING, R.string.log_limited),
    HEALTH_DROPPED(LogLevel.WARNING, R.string.log_health_dropped, 1),
    CHARGE_ENERGY(LogLevel.WARNING, R.string.log_charge_energy, 2),
}

/** Fixed texts that are stored by name, so an entry appears in the language the app has now. */
enum class LogText(@StringRes val res: Int) {
    OPENED(R.string.log_why_opened), PULLED(R.string.log_why_pulled), ONLINE(R.string.log_why_online), CONNECTED(R.string.log_why_connected),
    COMMAND(R.string.log_why_command), CAR(R.string.set_android_auto), IMPORT(R.string.import_history), BACKGROUND(R.string.log_why_background),
    EVERY_15_MIN(R.string.log_every_15_min), PLUGGED_IN(R.string.log_plugged_in),
    OFFLINE(R.string.log_offline), TIMEOUT(R.string.log_timeout), SERVER(R.string.log_server), REFUSED(R.string.log_refused), LIMIT(R.string.log_limit),
    NO_START(R.string.log_no_start), NO_DISTANCE(R.string.log_no_distance), TOO_SHORT(R.string.log_too_short),
    MAINTENANCE(R.string.cloud_maintenance), ALERTS(R.string.cloud_alerts), TRIPS(R.string.tab_trips),
    LAST_COMMAND(R.string.log_last_command),
    NO_ANSWER(R.string.cmd_no_answer), NOT_READY(R.string.msg_command_not_ready), COMMAND_LIMIT(R.string.msg_command_limit), REJECTED(R.string.msg_command_rejected),
    ;
    val arg get() = "@text:$name"
}

data class LogEntry(val atMs: Long, val event: LogEvent, val args: List<String>)

/** One file per day in [dir]; what is older than 14 days is deleted. Files are not part of backups. */
class LogStore(private val dir: File, private val zone: () -> ZoneId) {
    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone()).toLocalDate().toEpochDay()
    private fun day(f: File) = f.name.removeSuffix(".log").toLongOrNull() ?: 0

    /** The day old files were last looked for. */
    private var tidied = Long.MIN_VALUE

    @Synchronized
    fun add(e: LogEntry) {
        dir.mkdirs()
        val today = day(e.atMs)
        if (tidied != today) {
            dir.listFiles()?.forEach { if (day(it) <= today - DAYS) it.delete() }
            tidied = today
        }
        val f = File(dir, "$today.log")
        if (f.length() > MAX_BYTES) return
        f.appendText(JsonArray(listOf(JsonPrimitive(e.atMs), JsonPrimitive(e.event.name)) + e.args.map { JsonPrimitive(Redact.secrets(it)) }).toString() + "\n")
    }

    /** Newest first. */
    @Synchronized
    fun read(nowMs: Long): List<LogEntry> =
        dir.listFiles().orEmpty().filter { day(it) > day(nowMs) - DAYS }.sortedBy { day(it) }.flatMap { it.readLines() }.mapNotNull { line ->
            runCatching {
                val a = (AppJson.parseToJsonElement(line) as JsonArray).map { (it as JsonPrimitive).contentOrNull.orEmpty() }
                LogEntry(a[0].toLong(), LogEvent.valueOf(a[1]), a.drop(2))
            }.getOrNull()
        }.asReversed()

    companion object {
        const val DAYS = 14
        const val MAX_BYTES = 2_000_000L
    }
}

/**
 * What the app does in the background, for finding problems. Stays on this phone for 14 days, is
 * not part of backups and never holds passwords, PIN, codes or tokens (see [Redact]).
 */
object AppLog {
    private var store: LogStore? = null
    private val _version = MutableStateFlow(0)
    /** Counts up with every entry. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun init(ctx: Context) {
        store = LogStore(File(ctx.filesDir, "applog")) { ZoneId.systemDefault() }
        // A shared copy does not live longer than the log itself.
        File(ctx.cacheDir, "exports").listFiles { f -> f.name == "p-lumen-log.txt" || f.name == "report.txt" || f.name.startsWith(app.plumen.export.ReportMail.NAME) }.orEmpty()
            .forEach { if (System.currentTimeMillis() - it.lastModified() > LogStore.DAYS * 86_400_000L) it.delete() }
    }

    fun add(event: LogEvent, vararg args: String?) {
        // The log must never get in the way of what it logs.
        runCatching { store?.add(LogEntry(System.currentTimeMillis(), event, args.map { it.orEmpty() })) }
        _version.value++
    }

    fun read(): List<LogEntry> = runCatching { store?.read(System.currentTimeMillis()) }.getOrNull().orEmpty()

    fun command(c: Command) = "@command:${c.name}"

    /** Like [reason], but never with the text of the error: around the sign-in and the cars it could hold account or car data. */
    fun kind(e: Throwable): String = reason(e).takeIf { "@text:" in it } ?: (e as? app.plumen.api.ApiException)?.short ?: e.javaClass.simpleName

    /** What went wrong and where in the app, without the text of the error. */
    fun place(e: Throwable): String =
        listOfNotNull(e.javaClass.simpleName, e.stackTrace.firstOrNull { it.className.startsWith("app.plumen.") }?.let { "${it.fileName}:${it.lineNumber}" }).joinToString(" · ")

    /** The words for a failed request to Stellantis; null when the app has none for it. */
    fun known(e: Throwable): LogText? {
        val code = (e as? app.plumen.api.ApiException)?.code ?: 0
        return when {
            code == 429 -> LogText.LIMIT
            code >= 500 -> LogText.SERVER
            code >= 400 -> LogText.REFUSED
            e is java.net.UnknownHostException || e is java.net.ConnectException -> LogText.OFFLINE
            e is java.net.SocketTimeoutException -> LogText.TIMEOUT
            else -> null
        }
    }

    /** The reason of a failed request in words where the app knows it. */
    fun reason(e: Throwable): String {
        val code = (e as? app.plumen.api.ApiException)?.code ?: 0
        val known = known(e)
        return if (code > 0 && known != null) "${(e as app.plumen.api.ApiException).short} · ${known.arg}" else known?.arg ?: "${e.javaClass.simpleName} ${e.message.orEmpty()}".trim()
    }
}
