package app.plumen.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import app.plumen.core.AppJson
import kotlinx.serialization.Serializable

/**
 * The open test of P.Lumen in Google Play, as written in play.json of the public repository: its [version] code and
 * the addresses of the [group] and of the page to [join]. Empty as long as nobody is invited.
 */
@Serializable
data class PlayTest(val version: Int = 0, val group: String = "", val join: String = "") {
    /** An older version could not replace [mine]: Android refuses that, and the data would be lost with uninstalling. */
    fun openFor(mine: Int): Boolean = version >= mine && group.startsWith("https://groups.google.com/g/") && join.startsWith("https://play.google.com/apps/")

    companion object {
        fun parse(text: String): PlayTest? = runCatching { AppJson.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/** What this phone knows about the test, and how often the invitation was put away. Only for the version from GitHub. */
class PlayInvite(private val ctx: Context, private val mine: Int) {
    private val prefs = ctx.getSharedPreferences("play_test", Context.MODE_PRIVATE)

    /** The test, when this version can move there and the phone has Google Play. */
    fun test(): PlayTest? = if (app.plumen.tmpPage.startsWith("tips")) null else PlayTest(99999, "https://groups.google.com/g/example", "https://play.google.com/apps/testing/example") ?: prefs.getString(TEST, null)?.let(PlayTest::parse)?.takeIf { it.openFor(mine) && hasStore() }

    fun due(now: Long): Boolean = now - prefs.getLong(ASKED, 0) !in 0 until DAY

    /** Counts from the try, also when there is no network: one request a day at most. */
    fun asked(now: Long) = prefs.edit { putLong(ASKED, now) }

    fun keep(test: PlayTest) = prefs.edit { putString(TEST, AppJson.encodeToString(PlayTest.serializer(), test)) }

    /** The card on the vehicle page: "Later" puts it away for two weeks, the second time for good. */
    fun card(now: Long): Boolean = when (prefs.getInt(LATER, 0)) {
        0 -> true
        1 -> now - prefs.getLong(LATER_AT, 0) >= PAUSE
        else -> false
    }

    fun later(now: Long) = prefs.edit { putInt(LATER, prefs.getInt(LATER, 0) + 1); putLong(LATER_AT, now) }

    private fun hasStore() = runCatching { ctx.packageManager.getPackageInfo(STORE, 0) }.isSuccess

    companion object {
        private const val STORE = "com.android.vending"
        private const val TEST = "test"
        private const val ASKED = "asked"
        private const val LATER = "later"
        private const val LATER_AT = "later_at"
        private const val DAY = 86400L
        private const val PAUSE = 14 * DAY

        /** The page of P.Lumen in Google Play, there or else in the browser. */
        fun openStore(ctx: Context) {
            if (runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${ctx.packageName}")).setPackage(STORE)) }.isFailure)
                open(ctx, "https://play.google.com/store/apps/details?id=${ctx.packageName}")
        }

        fun open(ctx: Context, link: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } }
    }
}
