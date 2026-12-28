package app.plumen.core

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.VisibleForTesting

/**
 * Turns the new 3D buildings off when the app broke down while they were on the map: the next start must not end the
 * same way. Leaving the map or the app takes the mark away, so an app that is closed later keeps the switch as it is.
 */
object HouseGuard {
    private const val SHOWN = "shown"
    private const val OFF = "off"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("houses", Context.MODE_PRIVATE)

    /** Written at once: after a crash in the map there is no later. */
    fun mark(ctx: Context) { prefs(ctx).edit().putLong(SHOWN, System.currentTimeMillis()).commit() }

    fun clear(ctx: Context) { prefs(ctx).let { if (it.contains(SHOWN)) it.edit().remove(SHOWN).apply() } }

    /** At the start of the app; true when the buildings have to go. */
    fun brokeDown(ctx: Context): Boolean {
        val prefs = prefs(ctx)
        val shown = prefs.getLong(SHOWN, 0).takeIf { it > 0 } ?: return false
        val exit = runCatching { lastExit(ctx) }.getOrNull()?.takeIf { it.second >= shown }?.first
        val broke = brokeDown(exit)
        prefs.edit().apply {
            remove(SHOWN)
            if (broke) putString(OFF, "${java.time.Instant.now()} · ${name(exit)}")
        }.commit()
        return broke
    }

    /** When and why the buildings went off by themselves, for the problem report. */
    fun lastOff(ctx: Context): String? = prefs(ctx).getString(OFF, null)

    private fun lastExit(ctx: Context): Pair<Int, Long>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val ends = ctx.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(ctx.packageName, 0, 5).orEmpty()
        return ends.firstOrNull { it.processName == ctx.packageName }?.let { it.reason to it.timestamp }
    }

    /** Why the app ended while the buildings were on the map; null: nobody knows, then they go to be safe. */
    @VisibleForTesting
    internal fun brokeDown(reason: Int?) = when (reason) {
        ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED, ApplicationExitInfo.REASON_PERMISSION_CHANGE,
        ApplicationExitInfo.REASON_EXIT_SELF, ApplicationExitInfo.REASON_DEPENDENCY_DIED, PACKAGE_STATE, PACKAGE_UPDATED -> false
        else -> true
    }

    private fun name(reason: Int?) = when (reason) {
        null -> "unknown"
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash in the map"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "out of memory"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        else -> "reason $reason"
    }

    // ApplicationExitInfo names these only from Android 14 on.
    private const val PACKAGE_STATE = 15
    private const val PACKAGE_UPDATED = 16
}
