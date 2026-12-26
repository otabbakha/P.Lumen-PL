package app.plumen.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Does the car report new values while it drives, and how often? One short line for every reading on the
 * road, for the problem report. Holds only what changed: kilometres since the reading before, never the
 * mileage or a position. Stays on this phone for 7 days, not in backups (a "raw:" entry).
 */
object DriveCheck {
    const val KEY = "raw:drive_check"
    private const val KEEP_SEC = 7 * 86400L
    private const val MAX_LINES = 900
    /** A longer pause starts a new drive. */
    private const val PAUSE_SEC = 1200L
    /** A position that jumps by less has not changed (km). */
    private const val MOVED_KM = 0.05

    private data class Read(val at: Long, val km: Double, val odoAt: Long?, val soc: Double?, val socAt: Long?, val moved: Double, val posAt: Long?)

    /** [log] with the reading [new] after [prev]. */
    fun add(log: String?, prev: VehicleStatus?, new: VehicleStatus): String {
        val at = new.fetchedAt
        val km = if (prev?.odometerKm != null && new.odometerKm != null) new.odometerKm - prev.odometerKm else 0.0
        val moved = if (prev?.latitude != null && prev.longitude != null && new.latitude != null && new.longitude != null)
            MyPlaces.distanceM(prev.latitude, prev.longitude, new.latitude, new.longitude) / 1000 else 0.0
        val line = listOf(at, num(km), new.odometerAt ?: "", new.soc?.let(::num) ?: "", new.levelAt ?: "", num(moved), new.positionAt ?: "").joinToString(";")
        return (recent(log, at).lines().filter { it.isNotEmpty() } + line).takeLast(MAX_LINES).joinToString("\n")
    }

    /** [log] without what is older than 7 days. */
    fun recent(log: String?, now: Long): String =
        log.orEmpty().lines().filter { l -> l.substringBefore(';').toLongOrNull()?.let { now - it in 0..KEEP_SEC } == true }.joinToString("\n")

    private fun num(v: Double) = "%.2f".format(Locale.ROOT, v)

    private fun decode(log: String?): List<Read> = log.orEmpty().lines().mapNotNull { l ->
        val p = l.split(';')
        if (p.size != 7) null else p[0].toLongOrNull()?.let { Read(it, p[1].toDoubleOrNull() ?: 0.0, p[2].toLongOrNull(), p[3].toDoubleOrNull(), p[4].toLongOrNull(), p[5].toDoubleOrNull() ?: 0.0, p[6].toLongOrNull()) }
    }

    /** The last drives, newest first, each in one line. */
    fun summary(log: String?, zone: ZoneId = Stats.zone, most: Int = 6): List<String> {
        val drives = mutableListOf<MutableList<Read>>()
        decode(log).sortedBy { it.at }.forEach { r ->
            val open = drives.lastOrNull()
            if (open == null || r.at - open.last().at > PAUSE_SEC) drives += mutableListOf(r) else open += r
        }
        return drives.asReversed().take(most).map { d ->
            // The first reading only tells what happened before the drive.
            val rest = d.drop(1)
            val odo = rest.filter { it.km > 0 }
            val soc = d.zipWithNext().filter { (a, b) -> a.soc != null && b.soc != null && abs(a.soc - b.soc) >= 0.01 }.map { it.second }
            val pos = rest.filter { it.moved >= MOVED_KM }
            val from = d.first().at; val to = d.last().at
            listOf(
                time(from, zone, "d MMM HH:mm") + "–" + time(to, zone, "HH:mm"),
                "${d.size} readings",
                "mileage new ${times(odo, from) { it.odoAt }}" + if (odo.isEmpty()) "" else ", +%.1f km".format(Locale.ROOT, odo.sumOf { it.km }),
                "battery new ${times(soc, from) { it.socAt }}",
                "position new ${times(pos, from) { it.posAt }}",
            ).joinToString(" · ")
        }
    }

    /** "4×, every 6 to 12 min, 1 min old": how often, how far apart and how old a new value was when it was read. */
    private fun times(new: List<Read>, from: Long, reported: (Read) -> Long?): String {
        if (new.isEmpty()) return "0×"
        val gaps = (listOf(from) + new.map { it.at }).zipWithNext { a, b -> ((b - a) / 60.0).roundToInt() }.sorted()
        val old = new.mapNotNull { r -> reported(r)?.let { r.at - it } }.sorted().let { if (it.isEmpty()) null else (it[it.size / 2] / 60.0).roundToInt() }
        return "${new.size}×, every " + (if (gaps.first() == gaps.last()) "${gaps.first()}" else "${gaps.first()} to ${gaps.last()}") + " min" + (old?.let { ", $it min old" } ?: "")
    }

    private fun time(ts: Long, zone: ZoneId, pattern: String) = Instant.ofEpochSecond(ts).atZone(zone).format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
}
