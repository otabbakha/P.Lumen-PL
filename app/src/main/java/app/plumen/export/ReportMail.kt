package app.plumen.export

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.plumen.BuildConfig

/** The mail with a problem report. The user's own mail app opens it; nothing is sent from here. */
object ReportMail {
    const val ADDRESS = "p-lumen.debrief452@passinbox.com"
    const val FILE = "report.txt"
    const val NAME = "p-lumen-report"
    /** Longer reports lose their oldest log lines. Zipped, this is far below what mail services take. */
    const val MAX_CHARS = 6_000_000
    /** A shorter description says nothing yet. */
    private const val MIN_CHARS = 5

    fun ready(description: String) = description.trim().length >= MIN_CHARS

    /** The whole report: details, battery readings and app log, newest first. */
    fun full(details: String, readings: List<String>, log: String): String = buildString {
        appendLine(details.trimEnd())
        if (readings.isNotEmpty()) { appendLine(); appendLine("--- Battery readings, last 14 days ---"); readings.forEach { appendLine(it) } }
        appendLine(); appendLine("--- App log, last 14 days ---"); append(log)
    }.take(MAX_CHARS)

    fun zipName(day: java.time.LocalDate) = "$NAME-$day.zip"

    /** The text of the file: the description, if there is one, and the report below. */
    fun text(description: String, report: String?): String = listOfNotNull(description.trim().ifEmpty { null }, report).joinToString("\n\n")

    fun zip(text: String): ByteArray = java.io.ByteArrayOutputStream().also { out ->
        java.util.zip.ZipOutputStream(out).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry(FILE))
            z.write(text.toByteArray())
            z.closeEntry()
        }
    }.toByteArray()

    /** The clipboard takes about 1 MB, and every character counts twice there. */
    private const val COPY_CHARS = 300_000

    /** For the clipboard: the description, if there is one, and the report below. */
    fun copy(description: String, report: String?): String =
        text(description, report).take(COPY_CHARS)

    /** The [report] goes along as a file. Only mail apps can open this, no general sharing. */
    fun intent(description: String, report: Uri?): Intent {
        val i = Intent(Intent.ACTION_SEND).setType(if (report != null) "application/zip" else "text/plain")
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, "P.Lumen ${BuildConfig.VERSION_NAME} · Problem report")
            .putExtra(Intent.EXTRA_TEXT, description.trim() + "\n\n— sent from P.Lumen")
        i.selector = mailApps()
        if (report != null) {
            i.putExtra(Intent.EXTRA_STREAM, report).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = ClipData.newRawUri(FILE, report)
        }
        return i
    }

    /** What every mail app answers to. */
    private fun mailApps() = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))

    /**
     * Opens the mail. On some phones the system finds no app for [intent] although there is one:
     * then the mail apps are looked up and addressed by name. Throws [ActivityNotFoundException] without any.
     */
    fun open(ctx: Context, description: String, report: Uri?) {
        val i = intent(description, report)
        // The right in the intent only holds for the window it opens. Some mail apps read the file
        // later or elsewhere, and in a list of several apps only the first one gets it.
        if (report != null) apps(ctx).forEach { runCatching { ctx.grantUriPermission(it, report, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        try { ctx.startActivity(i) } catch (e: ActivityNotFoundException) {
            val found = named(ctx, i)
            if (found.isEmpty()) throw e
            ctx.startActivity(
                if (found.size == 1) found.first()
                else Intent.createChooser(found.first(), null).putExtra(Intent.EXTRA_INITIAL_INTENTS, found.drop(1).toTypedArray()),
            )
        }
    }

    private fun apps(ctx: Context): List<String> =
        ctx.packageManager.queryIntentActivities(mailApps(), 0).map { it.activityInfo.packageName }.distinct()

    /** [i] once for each mail app that takes it. */
    internal fun named(ctx: Context, i: Intent): List<Intent> {
        val pm = ctx.packageManager
        return apps(ctx)
            .map { app -> Intent(i).apply { selector = null; setPackage(app) } }
            .filter { it.resolveActivity(pm) != null }
    }
}
