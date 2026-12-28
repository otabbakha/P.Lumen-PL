package app.plumen.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import app.plumen.core.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/**
 * The versions Google Play already gives out, as written in [SOURCE]: [beta] in the internal test, [stable] for everybody
 * else. A number goes in there only after Google Play has released it, not with the release on GitHub.
 */
@Serializable
data class PlayVersions(val beta: String = "", val stable: String = "") {
    /** The version above [mine] on the same track; the app cannot know the track, but its own version tells. */
    fun above(mine: String): String? = (if ('-' in mine) beta else stable).takeIf { NUMBER.matches(it) && Version.compare(it, mine) > 0 }

    companion object {
        /** On a branch of its own, so a new number builds no new version. */
        const val SOURCE = "play-versions/versions.json"
        private val NUMBER = Regex("""\d+\.\d+\.\d+(-beta\.\d+)?""")
        fun parse(text: String): PlayVersions? = runCatching { AppJson.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/** The hint at a newer version in Google Play. Only for the version from there: it installs nothing itself. */
class PlayUpdate(ctx: Context, private val mine: String) {
    private val prefs = ctx.getSharedPreferences("play_update", Context.MODE_PRIVATE)
    private val _card = MutableStateFlow(card())
    /** The version to show on the vehicle page; null without one or after it was closed. */
    val card = _card.asStateFlow()

    /** Looks once a day at most, also after the switch was turned off and on. Returns a version to notify about, once each. */
    suspend fun look(now: Long, load: suspend () -> PlayVersions?): String? {
        if (now - prefs.getLong(ASKED, 0) in 0 until PAUSE) return null
        prefs.edit { putLong(ASKED, now) }
        val v = (load() ?: return null).above(mine)
        prefs.edit { putString(NEWEST, v) }
        _card.value = card()
        if (v == null || v == prefs.getString(TOLD, null)) return null
        prefs.edit { putString(TOLD, v) }
        return v
    }

    /** Away until the next version. */
    fun close() {
        prefs.edit { putString(CLOSED, prefs.getString(NEWEST, null)) }
        _card.value = null
    }

    /** Checked again: the version may have been installed since. */
    private fun card(): String? = prefs.getString(NEWEST, null)?.takeIf { Version.compare(it, mine) > 0 && it != prefs.getString(CLOSED, null) }

    private companion object {
        const val ASKED = "asked"
        const val NEWEST = "newest"
        const val TOLD = "told"
        const val CLOSED = "closed"
        // A little under a day: Android moves the daily check around.
        const val PAUSE = 20 * 3600L
    }
}

/** The page of P.Lumen in Google Play. */
object PlayStore {
    fun page(ctx: Context) = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${ctx.packageName}"))

    /** In the app of Google Play, or else in the browser. */
    fun open(ctx: Context) {
        if (runCatching { ctx.startActivity(page(ctx).setPackage("com.android.vending")) }.isFailure) runCatching { ctx.startActivity(page(ctx)) }
    }
}
