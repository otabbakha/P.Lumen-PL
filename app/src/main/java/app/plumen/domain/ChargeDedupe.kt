package app.plumen.domain

import app.plumen.db.Charge

/**
 * One plug-in must be one charging session. Sessions of the same vehicle that start within
 * [WINDOW_SEC] of each other are the same plug-in recorded twice (for example once by the app and
 * once from a backup). They are merged into one: the running session wins, otherwise the one that
 * got furthest; the others are deleted.
 */
object ChargeDedupe {
    const val WINDOW_SEC = 600L

    data class Plan(val update: List<Charge>, val delete: List<Long>) {
        val empty get() = update.isEmpty() && delete.isEmpty()
    }

    fun plan(charges: List<Charge>): Plan {
        val update = mutableListOf<Charge>()
        val delete = mutableListOf<Long>()
        charges.filter { it.kind == "charge" }.groupBy { it.vehicleId }.values.forEach { list ->
            val sorted = list.sortedBy { it.startTs }
            var i = 0
            while (i < sorted.size) {
                var j = i + 1
                while (j < sorted.size && sorted[j].startTs - sorted[i].startTs <= WINDOW_SEC) j++
                val group = sorted.subList(i, j)
                if (group.size > 1) {
                    val keep = group.firstOrNull { it.running } ?: group.maxBy { it.socEnd ?: -1.0 }
                    // A metered value beats an estimated one.
                    val meter = group.firstOrNull { it.meterKwh != null }
                    val merged = keep.copy(
                        socStart = group.firstNotNullOfOrNull { it.socStart } ?: keep.socStart,
                        socEnd = group.mapNotNull { it.socEnd }.maxOrNull() ?: keep.socEnd,
                        kwh = meter?.meterKwh ?: group.mapNotNull { it.kwh }.maxOrNull() ?: keep.kwh,
                        meterKwh = meter?.meterKwh, meterPrice = meter?.meterPrice, source = meter?.source ?: keep.source,
                        batteryKwh = keep.batteryKwh ?: group.firstNotNullOfOrNull { it.batteryKwh },
                        chargeStartTs = keep.chargeStartTs ?: group.firstNotNullOfOrNull { it.chargeStartTs },
                        chargeEndTs = if (keep.running) keep.chargeEndTs else keep.chargeEndTs ?: group.firstNotNullOfOrNull { it.chargeEndTs },
                        provisional = meter == null && keep.provisional,
                        priceParts = if (keep.priceManual) null else meter?.priceParts ?: keep.priceParts,
                        pricePerKwh = keep.pricePerKwh.takeIf { keep.priceManual } ?: meter?.pricePerKwh ?: keep.pricePerKwh ?: group.firstNotNullOfOrNull { it.pricePerKwh },
                        odometerKm = keep.odometerKm ?: group.firstNotNullOfOrNull { it.odometerKm },
                        latitude = keep.latitude ?: group.firstNotNullOfOrNull { it.latitude },
                        longitude = keep.longitude ?: group.firstNotNullOfOrNull { it.longitude },
                        endTs = if (keep.running) null else group.mapNotNull { it.endTs }.maxOrNull(),
                    )
                    if (merged != keep) update += merged
                    group.filter { it.id != keep.id }.forEach { delete += it.id }
                }
                i = j
            }
        }
        return Plan(update, delete)
    }

    /** True when [c] is the same plug-in as one of [existing] (same vehicle, start within the window). */
    fun isDuplicate(c: Charge, existing: List<Charge>) = c.kind == "charge" &&
        existing.any { it.kind == "charge" && it.vehicleId == c.vehicleId && kotlin.math.abs(it.startTs - c.startTs) <= WINDOW_SEC }
}
