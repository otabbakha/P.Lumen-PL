package app.plumen.domain

import app.plumen.core.el
import app.plumen.core.obj
import app.plumen.core.str
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the car said about its climate control and its privacy setting, for the problem report: one line
 * for every change in the raw answers. It shows why the climate control did not start, and whether the
 * car keeps its location to itself. No place, only the words of the car.
 */
object CarSays {
    private data class Read(val at: Long, val climate: String, val reason: String, val privacy: String, val place: Boolean)

    /** "–": not in the answer. Anything but a single word is not repeated: it could hold more than a state. */
    private fun word(s: String?): String = if (s == null) "–" else if (WORD.matches(s)) s else "other"
    private val WORD = Regex("[A-Za-z][A-Za-z_]{0,29}")

    private fun read(a: RawAnswer): Read? {
        val j = a.json?.takeIf { it.el("energies") != null || it.el("energy") != null || it.el("preconditioning") != null || it.el("privacy") != null } ?: return null
        val ac = j.obj("preconditioning").obj("airConditioning")
        return Read(a.at, word(ac.str("status")), word(ac.str("failureCause")), word(j.obj("privacy").str("state")), j.obj("lastPosition").obj("geometry") != null)
    }

    /** The last [most] changes in [answers] (oldest first, see [RawLog.filled]), newest first. The oldest line tells the state the answers begin with. */
    fun summary(answers: List<RawAnswer>, zone: ZoneId = Stats.zone, most: Int = 10): List<String> {
        val all = answers.mapNotNull(::read)
        return all.filterIndexed { i, r -> i == 0 || r.copy(at = 0) != all[i - 1].copy(at = 0) }.takeLast(most).asReversed().map { r ->
            listOf(
                Instant.ofEpochSecond(r.at).atZone(zone).format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)),
                "climate ${r.climate}", "reason ${r.reason}", "privacy ${r.privacy}", "location sent ${if (r.place) "yes" else "no"}",
            ).joinToString(" · ")
        }
    }
}
