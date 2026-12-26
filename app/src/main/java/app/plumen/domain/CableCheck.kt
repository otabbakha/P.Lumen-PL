package app.plumen.domain

import app.plumen.core.arr
import app.plumen.core.bool
import app.plumen.core.firstWith
import app.plumen.core.isoToEpoch
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.path
import app.plumen.core.str
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What the car said about its cable, for the problem report: one line for every change in the raw
 * answers, to see whether "plugged" and the charging status contradict each other and how old they
 * were. No place and no mileage, only the kilometres until the next change.
 */
object CableCheck {
    private data class Read(val at: Long, val plugged: Boolean?, val status: String?, val mode: String?, val rate: Double?, val ignition: String?, val reported: Long?, val km: Double?)

    private fun read(a: RawAnswer): Read? {
        val j = a.json ?: return null
        val el = (j.arr("energies") ?: j.arr("energy"))?.firstWith("type", "Electric") ?: return null
        val ch = el.path("extension.electric.charging")
        return Read(a.at, ch.bool("plugged"), ch.str("status"), ch.str("chargingMode"), ch.num("chargingRate"), j.obj("ignition").str("type"), isoToEpoch(el.str("updatedAt")), j.obj("odometer").num("mileage"))
    }

    /** The last [most] changes in [answers] (oldest first, see [RawLog.filled]), newest first. The first line there is tells the state the answers begin with. */
    fun summary(answers: List<RawAnswer>, zone: ZoneId = Stats.zone, most: Int = 10): List<String> {
        val all = answers.mapNotNull(::read)
        val at = all.indices.filter { i -> i == 0 || all[i].plugged != all[i - 1].plugged || all[i].status != all[i - 1].status }
        return at.mapIndexed { n, i ->
            val r = all[i]
            // The last answer before the next change, or the newest one.
            val until = all[at.getOrNull(n + 1)?.minus(1) ?: all.lastIndex]
            val km = if (r.km != null && until.km != null) "+%.0f km".format(Locale.ROOT, until.km - r.km) else "–"
            listOf(
                Instant.ofEpochSecond(r.at).atZone(zone).format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)),
                "plugged " + when (r.plugged) { true -> "yes"; false -> "no"; null -> "–" },
                "status ${r.status ?: "–"}", "mode ${r.mode ?: "–"}", "rate ${r.rate?.roundToInt() ?: "–"}", "ignition ${r.ignition ?: "–"}",
                "car data " + (r.reported?.let { "${(r.at - it) / 60} min old" } ?: "–"), "since then $km",
            ).joinToString(" · ")
        }.takeLast(most).asReversed()
    }
}
