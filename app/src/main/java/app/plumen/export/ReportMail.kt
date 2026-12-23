package app.plumen.export

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import app.plumen.BuildConfig

/** The mail with a problem report. The user's own mail app opens it; nothing is sent from here. */
object ReportMail {
    const val ADDRESS = "p-lumen.debrief452@passinbox.com"
    const val FILE = "report.txt"
    /** Longer reports lose their oldest log lines, so every mail service takes them. */
    const val MAX_CHARS = 1_000_000
    /** A shorter description says nothing yet. */
    private const val MIN_CHARS = 5

    fun ready(description: String) = description.trim().length >= MIN_CHARS

    /** The clipboard takes about 1 MB, and every character counts twice there. */
    private const val COPY_CHARS = 300_000

    /** For the clipboard: the description, if there is one, and the report below. */
    fun copy(description: String, report: String?): String =
        listOfNotNull(description.trim().ifEmpty { null }, report).joinToString("\n\n").take(COPY_CHARS)

    /** The [report] goes along as a file. Only mail apps can open this, no general sharing. */
    fun intent(description: String, report: Uri?): Intent {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, "P.Lumen ${BuildConfig.VERSION_NAME} · Problem report")
            .putExtra(Intent.EXTRA_TEXT, description.trim() + "\n\n— sent from P.Lumen")
        i.selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        if (report != null) {
            i.putExtra(Intent.EXTRA_STREAM, report).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = ClipData.newRawUri(FILE, report)
        }
        return i
    }
}
