package app.plumen.domain

import app.plumen.core.arr
import app.plumen.core.num
import app.plumen.core.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.YearMonth
import java.util.Locale

/**
 * Lines for a problem report: how much energy one percent of the battery stands for, once while
 * driving and once while charging. All values as reported, without the correction factor, and only
 * sums: no single trip, no place, no time. Nothing in the app is calculated with them.
 */
object EnergyCheck {
    const val KEY = "import_energy"
    /** The level comes in whole percent, so a small change says little about a single trip or charge. */
    const val MIN_PERCENT = 5.0
    /** Level and energy in the battery have their own times; further apart than this they do not belong together. */
    private const val MAX_APART_SEC = 300L

    private class Drive(val month: YearMonth, val km: Double, val percent: Double, val wh: Double)

    /** The trips of the history as [answers] delivered them; a trip that came twice counts once, with its last answer. */
    fun trips(answers: List<JsonElement>): List<String> {
        val read = answers.filterIsInstance<JsonObject>().mapNotNull { t -> TripImporter.times(t)?.let { it.first to t } }.toMap()
        val used = mutableListOf<Drive>()
        var noLevels = 0; var oneLevel = 0; var noEnergy = 0; var noDrop = 0
        read.forEach { (start, t) ->
            val from = level(t, "startEnergies"); val to = level(t, "endEnergies")
            val wh = electric(t, "energyConsumptions")?.num("consumption")?.takeIf { it > 0 }
            when {
                from == null && to == null -> noLevels++
                from == null || to == null -> oneLevel++
                wh == null -> noEnergy++
                from - to <= 0 -> noDrop++
                else -> used += Drive(YearMonth.from(Instant.ofEpochSecond(start).atZone(Stats.zone)), t.num("distance") ?: 0.0, from - to, wh)
            }
        }
        val large = used.filter { it.percent >= MIN_PERCENT }
        val each = large.map { it.wh / it.percent }.sorted()
        return buildList {
            add("${read.size} trips read · no levels $noLevels · only one level $oneLevel · levels but no energy $noEnergy · level not lower $noDrop")
            add("used: ${sum(used)}")
            add("from ${n(MIN_PERCENT)} % on: ${sum(large)}" + if (each.isEmpty()) "" else " · lowest ${n(each.first())} · median ${n(median(each))} · highest ${n(each.last())}")
            used.groupBy { it.month }.toSortedMap().forEach { (month, l) -> add("$month: ${sum(l)}") }
        }
    }

    private fun sum(l: List<Drive>): String {
        val percent = l.sumOf { it.percent }; val wh = l.sumOf { it.wh }
        return "${l.size} trips · ${n(l.sumOf { it.km })} km · ${n(percent)} % · ${n(wh)} Wh · ${if (percent > 0) n(wh / percent) else "–"} Wh per %"
    }

    /** The charges in [points] of the time from [from] on, newest first, and all of them together. */
    fun charging(points: List<SocPoint>, from: Long): List<String> {
        val charges = mutableListOf<MutableList<SocPoint>>()
        var open = false
        var apart = 0
        for (p in points.filter { it.ts >= from }.sortedBy { it.ts }) {
            if (!p.charging) { open = false; continue }
            val load = p.load?.takeIf { it.residualWh != null } ?: continue
            if (load.at != null && kotlin.math.abs(load.at - p.ts) > MAX_APART_SEC) { apart++; continue }
            val last = charges.lastOrNull()?.last()
            // Driven in between without a reading: another charge.
            val same = open && last != null && p.soc >= last.soc && !(p.odo != null && last.odo != null && p.odo - last.odo > SocLog.ODO_TOLERANCE_KM)
            if (same) charges.last() += p else charges += mutableListOf(p)
            open = true
        }
        val rises = charges.map { c -> c.last().soc - c.first().soc to c.last().load!!.residualWh!! - c.first().load!!.residualWh!! }.filter { it.first >= MIN_PERCENT }
        fun text(percent: Double, wh: Double) = "${n(percent)} % · ${n(wh)} Wh · ${n(wh / percent)} Wh per %"
        return buildList {
            add("${rises.size} charges" + (if (rises.isEmpty()) "" else " · " + text(rises.sumOf { it.first }, rises.sumOf { it.second })) +
                if (apart > 0) " · left out, energy from another time: $apart readings" else "")
            rises.reversed().forEach { (percent, wh) -> add(text(percent, wh)) }
        }
    }

    private fun electric(t: JsonObject, field: String): JsonElement? = t.arr(field)?.firstOrNull { it.str("type") == "Electric" }
    private fun level(t: JsonObject, field: String): Double? = electric(t, field)?.num("level")?.takeIf { it in 0.0..100.0 }
    private fun median(sorted: List<Double>) = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    private fun n(v: Double): String = String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")
}
