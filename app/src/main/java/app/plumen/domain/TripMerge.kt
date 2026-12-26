package app.plumen.domain

import app.plumen.db.Trip

/**
 * Merges trips from a file (a backup or another trip log) into the saved ones. A trip that is
 * already saved is not added again, also when the file cut it differently or a few seconds apart,
 * but it gets the consumption and battery levels it is missing.
 */
object TripMerge {
    /** @property delete saved trips from a CSV file ([TripFile]) that the backup has with all their values */
    data class Plan(val insert: List<Trip>, val update: List<Trip>, val delete: List<Trip> = emptyList())

    fun plan(saved: List<Trip>, file: List<Trip>): Plan {
        val current = saved.associateBy { it.id }.toMutableMap()
        val changed = LinkedHashSet<Long>()
        val byVehicle = saved.groupBy { it.vehicleId }
        val insert = mutableListOf<Trip>()
        file.forEach { f ->
            // A trip from a CSV file is no match for one with more values: that one is added and takes its place.
            val same = byVehicle[f.vehicleId].orEmpty().filter { sameTime(it, f) && (it.source != TripFile.SOURCE || f.source == TripFile.SOURCE) }.sortedBy { it.startTs }
            if (same.isEmpty()) { insert.add(f.copy(id = 0)); return@forEach }
            fill(same.map { current.getValue(it.id) }, f).forEach { current[it.id] = it; changed.add(it.id) }
        }
        val delete = saved.filter { it.source == TripFile.SOURCE }.groupBy { it.vehicleId }
            .map { (v, files) -> TripFile.replaced(files, insert.filter { it.vehicleId == v && it.source != TripFile.SOURCE }) }
        val marked = delete.flatMap { it.update }.associateBy { it.startTs to it.vehicleId }
        return Plan(insert.map { marked[it.startTs to it.vehicleId] ?: it }, changed.map { current.getValue(it) }, delete.flatMap { it.delete })
    }

    /** The two overlap for at least half of the shorter one (or start in the same second). */
    fun sameTime(a: Trip, b: Trip): Boolean {
        if (a.startTs == b.startTs) return true
        // Another log may have saved a trip without a duration.
        val overlap = minOf(maxOf(a.endTs, a.startTs + 1), maxOf(b.endTs, b.startTs + 1)) - maxOf(a.startTs, b.startTs)
        return overlap > 0 && overlap * 2 >= minOf(a.durationSec, b.durationSec)
    }

    /** Both cover the same way: the kilometres differ by at most 1 km or 5 %. */
    fun sameKm(a: List<Trip>, b: List<Trip>): Boolean {
        val km = b.sumOf { it.distanceKm }
        return kotlin.math.abs(a.sumOf { it.distanceKm } - km) <= maxOf(1.0, km * 0.05)
    }

    /**
     * The changed ones of [same], the saved trips that make up the file trip [f]. Its energy, minus
     * what is already measured, is shared out by kilometres among the trips without a value. Only
     * when the kilometres match, so a partly saved trip never gets the energy of the whole one.
     */
    private fun fill(same: List<Trip>, f: Trip): List<Trip> {
        if (!sameKm(same, listOf(f))) return emptyList()
        // The other log detected the trip itself and calculated the energy from the battery level.
        val calculated = f.kwhEstimated || (f.source == "live" && f.startSoc != null && f.endSoc != null)
        val open = same.filter { it.kwh == null && !it.byLevel }
        val openKm = open.sumOf { it.distanceKm }
        val rest = f.kwh?.let { it - same.sumOf { t -> t.kwh ?: 0.0 } }?.takeIf { it > 0 && openKm > 0 }
        return same.mapIndexedNotNull { i, t ->
            val share = if (t in open && rest != null) Math.round(rest * t.distanceKm / openKm * 100) / 100.0 else null
            val out = t.copy(
                startSoc = t.startSoc ?: f.startSoc.takeIf { i == 0 },
                endSoc = t.endSoc ?: f.endSoc.takeIf { i == same.lastIndex },
                kwh = t.kwh ?: share,
                kwhEstimated = if (share != null) calculated || same.size > 1 else t.kwhEstimated,
                // Says where the energy came from: SocLog does not recalculate "live" values (see Trip.source).
                source = if (share != null) f.source else t.source,
                socEntry = if (share != null) f.socEntry else t.socEntry,
                packKwh = if (share != null) f.packKwh else t.packKwh,
            )
            out.takeIf { it != t }
        }
    }
}
