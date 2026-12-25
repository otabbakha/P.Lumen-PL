package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.db.TripCategory

/**
 * Finds trips that are saved twice, for example from the trip history and from another trip log.
 * Works on groups, because the two may have cut the same drive differently: one trip of the other
 * log can cover several of the history and the other way round.
 *
 * Trips from the history ("cloud") stay, and of a half and a whole one the whole one. They take
 * over what they lack: energy (shared by kilometres, marked as estimated), battery levels,
 * temperature, positions, and Tax or Business. Where the kilometres or the category disagree, or an
 * energy value could not be taken over, the whole group stays as it is and is only counted. Nothing here changes the database.
 */
object TripCleanup {
    /**
     * @property delete the doubles
     * @property update trips that stay and take something over
     * @property leftAlone doubles that stay because kilometres, consumption or category do not match
     * @property energy trips that get an energy value, [category] trips that get Tax or Business
     */
    data class Plan(val delete: List<Trip> = emptyList(), val update: List<Trip> = emptyList(), val leftAlone: Int = 0, val energy: Int = 0, val category: Int = 0) {
        /** What the import reports as "possible doubles". */
        val doubles get() = delete.size + leftAlone
    }

    /** Trips from a file ([TripFile]) only go when the others have the same way; they never give anything but Tax or Business. */
    fun plan(all: List<Trip>): Plan {
        val (files, trips) = all.partition { it.source == TripFile.SOURCE }
        val plan = planOthers(trips)
        if (files.isEmpty()) return plan
        val gone = plan.delete.toSet(); val changed = plan.update.associateBy { it.id }
        val left = trips.filter { it !in gone }.map { changed[it.id] ?: it }
        val more = files.groupBy { it.vehicleId }.map { (v, f) -> TripFile.replaced(f, left.filter { it.vehicleId == v }) }
        val update = more.flatMap { it.update }
        return plan.copy(
            delete = plan.delete + more.flatMap { it.delete }, update = (changed + update.associateBy { it.id }).values.toList(), category = plan.category + update.size,
        )
    }

    private fun planOthers(trips: List<Trip>): Plan {
        val plans = trips.groupBy { it.vehicleId }.values.flatMap { groups(it) }.map { resolve(it) }
        return Plan(plans.flatMap { it.delete }, plans.flatMap { it.update }, plans.sumOf { it.leftAlone }, plans.sumOf { it.energy }, plans.sumOf { it.category })
    }

    /** Trips connected by overlapping each other; those without a double are left out. */
    private fun groups(trips: List<Trip>): List<List<Trip>> {
        val s = trips.sortedBy { it.startTs }
        val root = IntArray(s.size) { it }
        fun find(i: Int): Int { var r = i; while (root[r] != r) r = root[r]; root[i] = r; return r }
        for (i in s.indices) {
            var j = i + 1
            while (j < s.size && s[j].startTs < maxOf(s[i].endTs, s[i].startTs + 1)) {
                if (TripMerge.sameTime(s[i], s[j])) root[find(j)] = find(i)
                j++
            }
        }
        return s.indices.groupBy { find(it) }.values.filter { it.size > 1 }.map { g -> g.map { s[it] } }
    }

    private fun resolve(group: List<Trip>): Plan {
        val (cloud, live) = group.partition { it.source == "cloud" }
        // Whole trips first, then the ones that lie inside them.
        val keep = mutableListOf<Trip>()
        val parts = mutableListOf<Trip>()
        cloud.sortedWith(compareByDescending<Trip> { it.distanceKm }.thenBy { !ManualSoc.measured(it) }.thenBy { it.id })
            .forEach { t -> if (keep.any { contains(it, t) }) parts += t else keep += t }
        keep.sortBy { it.startTs }
        val gone = (live + parts).sortedBy { it.startTs }

        if (keep.isEmpty()) return Plan(leftAlone = group.size - 1)
        val left = Plan(leftAlone = gone.size.coerceAtLeast(1))
        if (gone.isEmpty() || keep.indices.any { i -> (i + 1 until keep.size).any { TripMerge.sameTime(keep[i], keep[it]) } }) return left
        if (live.isNotEmpty() && !TripMerge.sameKm(keep, live)) return left

        val category = keep.map { k ->
            val c = (gone.filter { TripMerge.sameTime(k, it) } + k).map { it.category }.filter { it != TripCategory.PRIVATE }.distinct()
            if (c.size > 1) return left
            c.firstOrNull() ?: TripCategory.PRIVATE
        }
        var out: List<Trip> = keep
        if (live.isNotEmpty()) out = fill(out, live)
        // A double inside a trip of the history only has its values when it is the same trip, or all of its parts are there.
        out = out.flatMapIndexed { i, k ->
            val inside = parts.filter { contains(keep[i], it) }
            val from = inside.filter { TripMerge.sameKm(listOf(k), listOf(it)) }.maxByOrNull { if (it.kwh != null) 1 else 0 }?.let { listOf(it) }
                ?: inside.takeIf { it.isNotEmpty() && TripMerge.sameKm(listOf(k), it) }
            if (from == null) listOf(k) else fill(listOf(k), from)
        }
        // A value of the other log that finds no place would be lost with it: then nothing is touched.
        // Pieces from the history itself are only earlier states of the whole trip.
        fun lost(value: (Trip) -> Double?) = live.any { l -> value(l) != null && out.any { TripMerge.sameTime(it, l) && value(it) == null } }
        if (lost { it.kwh } || lost { it.fuelL }) return left
        val filled = out.indices.count { keep[it].kwh == null && out[it].kwh != null }
        out = out.mapIndexed { i, k -> k.copy(category = category[i]) }
        return Plan(gone, out.filterIndexed { i, k -> k != keep[i] }, 0, filled, out.indices.count { keep[it].category != out[it].category })
    }

    /** [part] is [whole] or a piece of it: same time (± 5 min) and, where known, mileage (± 1 km). */
    private fun contains(whole: Trip, part: Trip): Boolean {
        if (!TripMerge.sameTime(whole, part) || part.startTs < whole.startTs - 300 || part.endTs > whole.endTs + 300) return false
        val a = whole.startOdo; val b = whole.endOdo; val c = part.startOdo; val d = part.endOdo
        return a == null || b == null || c == null || d == null || (c >= a - 1 && d <= b + 1)
    }

    /** [keep] with the gaps filled from [from], which covers the same kilometres (both oldest first). */
    private fun fill(keep: List<Trip>, from: List<Trip>): List<Trip> {
        val calculated = from.size > 1 || keep.size > 1 || from.any { it.kwhEstimated || it.source != "cloud" || (it.startSoc != null && it.endSoc != null) }
        // Only when all of them have a value: a part of the energy would be too little for the whole way.
        val total = from.takeIf { f -> f.all { it.kwh != null } }?.sumOf { it.kwh!! }
        val open = keep.filter { it.kwh == null && !it.byLevel }
        val km = open.sumOf { it.distanceKm }
        val rest = total?.let { it - keep.sumOf { k -> k.kwh ?: 0.0 } }?.takeIf { it > 0 && km > 0 }
        val first = from.first(); val last = from.last()
        return keep.mapIndexed { i, k ->
            val share = if (k in open && rest != null) Math.round(rest * k.distanceKm / km * 100) / 100.0 else null
            val start = i == 0 && k.startLat == null && first.startLat != null
            val end = i == keep.lastIndex && k.endLat == null && last.endLat != null
            k.copy(
                kwh = k.kwh ?: share,
                kwhEstimated = if (share != null) calculated else k.kwhEstimated,
                // As in TripMerge: SocLog does not recalculate "live" values.
                source = if (share != null && calculated) "live" else k.source,
                socEntry = if (share != null) from.singleOrNull()?.socEntry else k.socEntry,
                packKwh = if (share != null) from.firstNotNullOfOrNull { it.packKwh } else k.packKwh,
                fuelL = k.fuelL ?: from.singleOrNull()?.fuelL?.takeIf { keep.size == 1 },
                startSoc = k.startSoc ?: first.startSoc.takeIf { i == 0 },
                endSoc = k.endSoc ?: last.endSoc.takeIf { i == keep.lastIndex },
                temp = k.temp ?: from.filter { TripMerge.sameTime(k, it) }.mapNotNull { it.temp }.takeIf { it.isNotEmpty() }?.average(),
                startLat = if (start) first.startLat else k.startLat,
                startLon = if (start) first.startLon else k.startLon,
                startAlt = k.startAlt ?: first.startAlt.takeIf { i == 0 },
                endLat = if (end) last.endLat else k.endLat,
                endLon = if (end) last.endLon else k.endLon,
                endAlt = k.endAlt ?: last.endAlt.takeIf { i == keep.lastIndex },
            )
        }
    }
}
