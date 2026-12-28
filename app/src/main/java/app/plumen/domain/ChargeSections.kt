package app.plumen.domain

import kotlin.math.max
import kotlin.math.min

/**
 * The parts of a charge in which energy went in, and the pauses between them, worked out from the
 * readings (time and level) alone. Pure functions; only for showing, nothing of it is stored.
 */
object ChargeSections {
    /** Shorter breaks belong to the section: the app only looks at the car now and then. */
    const val PAUSE_SEC = 20 * 60L
    /** With a smaller rise the rounding of the level would weigh too much for a power. */
    const val MIN_GAIN = 5.0
    const val MIN_GAIN_DC = 3.0
    private const val MIN_SEC = 6 * 60L

    /** Energy went in from [from] to [to]; [kw] is null when the rise is too small to tell. */
    data class Section(val from: Long, val to: Long, val levelFrom: Double, val levelTo: Double, val kw: Double?, val points: List<Pair<Long, Double>>) {
        val seconds get() = to - from
        val gain get() = levelTo - levelFrom
    }

    /**
     * A whole charge. [openPause] are the seconds of a pause after the last section of a charge that
     * went on just now, so that the level has not risen again yet. [traced]: it began before the first
     * reading, so when is only known roughly.
     */
    data class Course(val sections: List<Section> = emptyList(), val openPause: Long = 0, val steps: List<Step> = emptyList(), val traced: Boolean = false) {
        /** When it went on after [openPause]. */
        val resumed get() = if (openPause > 0) sections.last().to + openPause else null
        /** The charging time is an estimate. */
        val about get() = pauses > 0 || traced
        /** All pauses together (seconds). They do not count for the charging time and the average power. */
        val pauses get() = pauseSeconds(sections) + openPause
    }

    /** One piece of the line for fast charging: the mean power between two levels, and when that was. */
    data class Step(val levelFrom: Double, val levelTo: Double, val kw: Double, val from: Long, val to: Long)

    /**
     * [samples] are the readings during the charge and [charging] what the car said at them, as far
     * as that is still known. Only the time from [start] to [end] counts, not the one on the cable
     * before and after. A [running] charge counts up to its last reading. The [kwh] of the whole charge are shared out by the rise of the level, so
     * that all sections together have the mean power of the charge.
     */
    fun of(samples: List<Pair<Long, Double>>, charging: Map<Long, Boolean>, start: Long?, end: Long?, kwh: Double?, dc: Boolean, running: Boolean = false): List<Section> {
        val p = points(samples, start, end)
        val rises = (1..p.lastIndex).filter { p[it].second > p[it - 1].second }
        if (rises.isEmpty()) return emptyList()
        val perPercent = secondsPerPercent(p, rises)
        val pauseSec = max(PAUSE_SEC, (1.8 * perPercent).toLong())
        // The last level of a section, the time it ends, the time the next one begins, and its first level.
        class Pause(val last: Int, val from: Long, val to: Long, val next: Int)
        val pauses = rises.zipWithNext().mapNotNull { (a, b) ->
            val idle = (a until b).filter { charging[p[it].first] == false }
            val known = (a until b).any { charging[p[it].first] == true }
            // Went on at the speed of the rest of the charge, at the latest when the car said so.
            val traced = p[b].first - ((p[b].second - p[b - 1].second) * perPercent).toLong()
            val from: Long; val to: Long
            if (idle.isNotEmpty()) {
                from = p[idle.first()].first
                val again = (idle.last() + 1 until b).firstOrNull { charging[p[it].first] == true }?.let { p[it].first } ?: p[b].first
                to = min(again, traced).coerceAtLeast(p[idle.last()].first)
                if (to - from < PAUSE_SEC) return@mapNotNull null
            } else {
                if (known) return@mapNotNull null
                from = p[a].first; to = traced.coerceIn(p[b - 1].first, p[b].first)
                if (p[b - 1].first - from < pauseSec) return@mapNotNull null
            }
            Pause(a, from, to, b)
        }
        val total = rises.sumOf { p[it].second - p[it - 1].second }
        return (0..pauses.size).map { i ->
            val before = pauses.getOrNull(i - 1); val after = pauses.getOrNull(i)
            val first = before?.next ?: rises.first(); val last = after?.last ?: rises.last()
            val from = before?.to ?: start ?: p[first - 1].first
            // The level may stand still at the end (100 %, or one more percent takes a while): that is still charging.
            val to = after?.from ?: end ?: if (running) openPause(p, charging, last)?.first ?: p.last().first else p[last].first
            val gain = p[last].second - p[first - 1].second
            val kw = if (kwh == null || gain < (if (dc) MIN_GAIN_DC else MIN_GAIN) || to - from < MIN_SEC) null
            else (kwh * gain / total * 3600 / (to - from)).takeIf { it in 0.5..350.0 }
            Section(from, to, p[first - 1].second, p[last].second, kw, listOf(from to p[first - 1].second) + p.subList(first, last + 1).filter { it.first > from })
        }
    }

    /**
     * [of] with everything that belongs to it. Without readings there are no sections and no pauses.
     * [arrived]: the level the car came with; the charge may have begun before the first reading.
     * [left]: the level it was unplugged with. It can come only then, after the last reading of the charge.
     */
    fun course(seen: List<Pair<Long, Double>>, charging: Map<Long, Boolean>, start: Long?, end: Long?, kwh: Double?, dc: Boolean, running: Boolean = false, arrived: Double? = null, left: Double? = null): Course {
        val first = seen.minByOrNull { it.first }
        val traced = arrived != null && start != null && first != null && start < first.first && arrived < first.second
        val closed = !running && end != null && left != null && seen.any { it.first <= end } && seen.all { it.first > end || it.second < left }
        val samples = (if (traced) listOf(start!! to arrived!!) else emptyList()) +
            if (closed) seen.filter { it.first < end!! } + (end!! to left!!) else seen
        val sections = of(samples, charging, start, end, kwh, dc, running)
        if (sections.isEmpty()) return Course(traced = traced)
        val p = points(samples, start, end)
        val open = if (running && end == null) openPause(p, charging, p.indexOfLast { it.second < p.last().second } + 1) else null
        return Course(sections, open?.let { it.last - it.first } ?: 0, if (dc) steps(sections, kwh, traced, closed) else emptyList(), traced)
    }

    /** From when to when the car stopped after the [last] rise, before it went on without a new rise so far. */
    private fun openPause(p: List<Pair<Long, Double>>, charging: Map<Long, Boolean>, last: Int): LongRange? {
        val idle = (last..p.lastIndex).filter { charging[p[it].first] == false }.ifEmpty { return null }
        val from = p[idle.first()].first; val to = p[min(idle.last() + 1, p.lastIndex)].first
        return (from..to).takeIf { to - from >= PAUSE_SEC }
    }

    /** Pauses between [sections]. */
    fun pauseSeconds(sections: List<Section>): Long = sections.zipWithNext { a, b -> b.from - a.to }.sum()

    /**
     * For the line of a fast charge: pieces of at least 3 %. Fewer than four say too little for a line.
     * Nothing is drawn before the first reading of a [traced] charge. The last level of a [closed] one
     * is no piece of its own: when exactly it was reached is not known.
     */
    fun steps(sections: List<Section>, kwh: Double?, traced: Boolean = false, closed: Boolean = false): List<Step> {
        val perPercent = (kwh ?: return emptyList()) / sections.sumOf { it.gain }
        return sections.flatMapIndexed { i, s ->
            val points = if (traced && i == 0) s.points.drop(1) else s.points
            val cuts = mutableListOf(points.firstOrNull() ?: return@flatMapIndexed emptyList())
            for (q in points.drop(1).dropLast(if (closed && i == sections.lastIndex) 1 else 0)) if (q.second - cuts.last().second >= MIN_GAIN_DC) cuts += q
            // What is left over belongs to the last piece.
            if (cuts.size > 1) cuts[cuts.lastIndex] = points.last()
            cuts.zipWithNext { a, b -> Step(a.second, b.second, (b.second - a.second) * perPercent * 3600 / (b.first - a.first).coerceAtLeast(1), a.first, b.first) }
        }.takeIf { it.size >= 4 && it.all { s -> s.kw <= 350 } }.orEmpty()
    }

    /** What the car said at each reading, "ts:1;ts:0". */
    fun encode(charging: Map<Long, Boolean>): String = charging.toSortedMap().entries.joinToString(";") { "${it.key}:${if (it.value) 1 else 0}" }
    fun decode(text: String?): Map<Long, Boolean> = text.orEmpty().split(';').mapNotNull {
        (it.substringBefore(':').toLongOrNull() ?: return@mapNotNull null) to (it.substringAfter(':', "") == "1")
    }.toMap()

    /** A round top for the axis (kW). */
    fun top(kw: Double): Int = listOf(10, 25, 50, 100, 150, 200, 250, 300).firstOrNull { it >= kw } ?: 350

    /** The readings of the charging time; a level never goes down in it. */
    private fun points(samples: List<Pair<Long, Double>>, start: Long?, end: Long?): List<Pair<Long, Double>> {
        val all = samples.sortedBy { it.first }
        val out = mutableListOf<Pair<Long, Double>>()
        if (start != null) (all.lastOrNull { it.first <= start } ?: all.firstOrNull())?.let { out += start to it.second }
        for (s in all) if ((start == null || s.first > start) && (end == null || s.first <= end)) out += s.first to max(s.second, out.lastOrNull()?.second ?: 0.0)
        return out
    }

    /** Usual time for one more percent: the middle one of all rises, so pauses do not count. */
    private fun secondsPerPercent(p: List<Pair<Long, Double>>, rises: List<Int>): Double {
        var from = p[rises.first() - 1].first
        val each = rises.map { i -> ((p[i].first - from) / (p[i].second - p[i - 1].second)).also { from = p[i].first } }.sorted()
        return each[(each.size - 1) / 2]
    }
}
