package app.plumen.core

import android.content.Context
import app.plumen.domain.Redact
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Keeps the last crash on the device for 14 days (never sent anywhere). The app log shows it.
 */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        // An old one goes, even when nobody looks at the log.
        runCatching { read(app) }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val info = app.packageManager.getPackageInfo(app.packageName, 0)
                val report = Redact.secrets(
                    "P.Lumen ${info.versionName} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}\n" +
                        "${java.time.Instant.now()} · thread ${thread.name}\n\n" + sw.toString().take(20_000),
                )
                file(app).writeText(report)
                AppLog.add(LogEvent.CRASH, e.javaClass.simpleName, report)
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun read(ctx: Context): String? {
        val f = file(ctx).takeIf { it.exists() } ?: return null
        if (System.currentTimeMillis() - f.lastModified() > LogStore.DAYS * 86_400_000L) { f.delete(); return null }
        return f.readText()
    }
}
