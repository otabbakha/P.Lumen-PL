package app.plumen.domain

import app.plumen.db.Charge
import java.util.Locale
import kotlin.math.abs

/**
 * How much energy the battery really holds between 0 and 100 %, worked out from [charges] charges:
 * the energy that went in ÷ the rise of the level. An estimate: the level comes in whole percent
 * and the loss while charging is assumed. [wallbox]: only home charges measured by evcc count.
 */
data class Capacity(val kwh: Double, val charges: Int, val wallbox: Boolean = false) {
    /**
     * One charge as the car reported it. [percent] and [wh] (raw, without the correction factor) are
     * the rise between its first and last reading that has both; 0 when there are none. [climate]:
     * the climate control ran meanwhile, so not all the energy went into the battery.
     */
    data class Rise(val start: Long, val end: Long, val percent: Double, val wh: Double, val climate: Boolean)

    companion object {
        /** kv key of the kept [Rise]s: the log of the readings only reaches back 14 days. */
        const val KEY = "capacity_rises"
        private const val KEEP = 40

        /** Share of the metered energy that reaches the battery; the loss on AC is usually 8 to 15 %. */
        private const val AC_EFFICIENCY = 0.88
        private const val MIN_CHARGES = 3
        private const val NEWEST = 10
        /** The level comes in whole percent, so a small rise says little. */
        private const val METER_MIN_PERCENT = 30.0
        private const val CAR_MIN_PERCENT = 10.0
        private const val CAR_MIN_TOTAL = 100.0
        /** Level and energy of one reading further apart than this do not belong together. */
        private const val MAX_APART_SEC = 300L

        /** The wallbox measures better than the car, so it comes first. Null without enough charges. */
        fun of(charges: List<Charge>, rises: List<Rise>, factor: Double, nominalKwh: Double?): Capacity? =
            fromMeter(charges, rises, nominalKwh) ?: fromCar(rises, factor, nominalKwh)

        /** The middle one of the newest home charges that evcc measured. */
        fun fromMeter(charges: List<Charge>, rises: List<Rise>, nominalKwh: Double?): Capacity? {
            val each = metered(charges, rises, nominalKwh).take(NEWEST).sorted()
            return if (each.size < MIN_CHARGES) null else Capacity((each[(each.size - 1) / 2] + each[each.size / 2]) / 2, each.size, wallbox = true)
        }

        /** The size each of them stands for, newest first. */
        private fun metered(charges: List<Charge>, rises: List<Rise>, nominalKwh: Double?): List<Double> =
            charges.filter { it.kind == "charge" && it.source == ChargeCalc.EVCC && it.dc != true && !it.provisional }
                .sortedByDescending { it.startTs }.mapNotNull { c ->
                    val percent = (c.socEnd ?: return@mapNotNull null) - (c.socStart ?: return@mapNotNull null)
                    val from = c.chargeStartTs ?: c.startTs; val to = c.chargeEndTs ?: c.endTs ?: return@mapNotNull null
                    val kwh = (c.meterKwh ?: return@mapNotNull null) / percent * 100 * AC_EFFICIENCY
                    val climate = rises.any { it.climate && it.start < to && it.end > from }
                    // Far off: evcc or the car missed a part of the charge.
                    kwh.takeIf { c.endTs != null && percent >= METER_MIN_PERCENT && !climate && plausible(it, nominalKwh, 1.5) }
                }

        /** How many more charges it takes, at least, until there is a [known] size. */
        fun missing(charges: List<Charge>, rises: List<Rise>, known: Capacity?, nominalKwh: Double?): Int {
            if (known != null) return 0
            val have = maxOf(metered(charges, rises, nominalKwh).size, rises.count(::usable))
            return (MIN_CHARGES - have).coerceAtLeast(1)
        }

        private fun usable(r: Rise) = !r.climate && r.percent >= CAR_MIN_PERCENT && r.wh > 0

        /** From the energy the car reports: the newest charges together, so that the rounding of the level weighs less. */
        fun fromCar(rises: List<Rise>, factor: Double, nominalKwh: Double?): Capacity? {
            var n = 0; var percent = 0.0; var wh = 0.0
            for (r in rises.filter(::usable).sortedByDescending { it.start }) {
                if (n >= NEWEST && percent >= CAR_MIN_TOTAL) break
                n++; percent += r.percent; wh += r.wh
            }
            if (n < MIN_CHARGES || percent < CAR_MIN_TOTAL) return null
            return Capacity(wh / 1000 * factor / percent * 100, n).takeIf { plausible(it.kwh, nominalKwh, 1.1) }
        }

        private fun plausible(kwh: Double, nominalKwh: Double?, most: Double) =
            if (nominalKwh != null && nominalKwh > 0) kwh in nominalKwh * 0.5..nominalKwh * most else kwh in 5.0..150.0

        /** The finished charges in the readings [log]. */
        fun rises(log: List<SocPoint>): List<Rise> {
            val runs = mutableListOf<MutableList<SocPoint>>()
            var last: SocPoint? = null
            for (p in log.sortedBy { it.ts }) {
                val before = last
                last = p
                if (!p.charging) continue
                // Driven in between without a reading: another charge.
                val same = before != null && before.charging && p.soc >= before.soc &&
                    !(p.odo != null && before.odo != null && p.odo - before.odo > SocLog.ODO_TOLERANCE_KM)
                if (same) runs.last() += p else runs += mutableListOf(p)
            }
            return runs.filter { it.last() !== last }.map { run ->
                val known = run.filter { p -> p.load?.residualWh != null && (p.load.at == null || abs(p.load.at - p.ts) <= MAX_APART_SEC) }
                val a = known.firstOrNull(); val b = known.lastOrNull()
                Rise(run.first().ts, run.last().ts, if (a == null) 0.0 else b!!.soc - a.soc,
                    if (a == null) 0.0 else b!!.load!!.residualWh!! - a.load!!.residualWh!!, run.any { it.precond })
            }
        }

        /** [old] with those of [new] that are not in it yet. Of the same charge the longer one stays: the log may have lost its start. */
        fun merge(old: List<Rise>, new: List<Rise>): List<Rise> {
            fun same(a: Rise, b: Rise) = a.start <= b.end && b.start <= a.end
            val better = new.filter { n -> old.none { same(it, n) && it.end - it.start > n.end - n.start } }
            return (old.filter { o -> better.none { same(it, o) } } + better).sortedBy { it.start }.takeLast(KEEP)
        }

        fun encode(list: List<Rise>): String =
            list.joinToString(";") { String.format(Locale.US, "%d,%d,%.1f,%.1f,%d", it.start, it.end, it.percent, it.wh, if (it.climate) 1 else 0) }

        fun decode(s: String?): List<Rise> = s.orEmpty().split(';').mapNotNull { e ->
            val p = e.split(',')
            Rise(
                p[0].toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null,
                p.getOrNull(2)?.toDoubleOrNull() ?: return@mapNotNull null, p.getOrNull(3)?.toDoubleOrNull() ?: return@mapNotNull null, p.getOrNull(4) == "1",
            )
        }
    }
}
