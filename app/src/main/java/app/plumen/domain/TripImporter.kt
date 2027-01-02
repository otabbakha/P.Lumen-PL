package app.plumen.domain

import app.plumen.api.StellantisApi
import app.plumen.core.LogText
import app.plumen.core.arr
import app.plumen.core.el
import app.plumen.core.isoToEpoch
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.str
import app.plumen.db.Trip
import app.plumen.db.TripDao
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Result of one import run (shown in the cloud-data screen for diagnosis). */
data class ImportResult(val seen: Int, val added: Int, val skipped: Map<String, Int>, val timesFixed: Int, val filled: Int = 0,
    /** Trips that were saved before they had ended and now got their real end. */
    val extended: Int = 0,
    /** Trips saved twice (only counted here, see TripCleanup). */
    val possibleDoubles: Int = 0,
    /** Saved energy values that lack the correction factor (only counted, never changed). */
    val uncorrected: Int = 0,
    /** Start of the newest trip in the history, also when it was skipped. */
    val newestStart: Long? = null,
    /** End of the newest trip when that was only just now: it may still go on. */
    val runningEnd: Long? = null,
    /** The history was read to the end. */
    val complete: Boolean = true,
    /** How it was delivered, see [TripHistoryReader]. */
    val delivery: String = "",
)

/**
 * Imports trips from the cloud trip history.
 * Duplicate protection: a trip is skipped if its kilometre range (±0.3 km) lies inside an existing
 * trip, or if its time span lies inside an existing trip (±5 min). Existing trips without a real
 * duration take start and end from the history. Two trips one after the other are never the same
 * trip, however short the pause.
 *
 * Trips from a file ([TripFile]) do not count as saved: they go once the history has the same way.
 *
 * Every trip is saved as soon as the history has it, also while it is still running: with each
 * later answer the saved trip grows ([hasGrown], [isPartOf]), it is not added again.
 *
 * The history often lists a fresh trip before its energy use is known. A trip already saved
 * without consumption (or without positions) therefore takes those values from a later answer:
 * only gaps are filled, nothing that is already there or that the user set is changed. Normal
 * imports do this for trips of the last [FILL_WINDOW_SEC]; the manual history import for all.
 */
class TripImporter(private val trips: TripDao, private val page: suspend (vehicleId: String, span: String, next: String?) -> JsonElement) {
    constructor(api: StellantisApi, trips: TripDao) : this(trips, { v, span, next -> api.tripsPage(v, span, next) })

    /** [keepBefore]: saved trips that ended before that stay exactly as they are; only missing ones are added there. */
    suspend fun import(
        vehicleId: String, sinceEpoch: Long, kwhFactor: Double, fillAll: Boolean = false, now: Long = System.currentTimeMillis() / 1000,
        keepBefore: Long = Long.MIN_VALUE, onRaw: (JsonElement) -> Unit = {},
    ): ImportResult {
        // Trips from a file are only compared at the end: what the history has takes their place.
        val (files, saved) = trips.since(vehicleId, sinceEpoch - 86400).partition { it.source == TripFile.SOURCE }
        val existing = saved.toMutableList()
        val skipped = mutableMapOf<String, Int>()
        val fix = mutableMapOf<Long, LongArray>()
        var seen = 0
        var added = 0
        var filled = 0
        var extended = 0
        var newestStart: Long? = null
        var runningEnd: Long? = null
        val uncorrected = mutableSetOf<Long>()
        val fillFrom = if (fillAll) Long.MIN_VALUE else now - FILL_WINDOW_SEC
        // Saves the gaps that a later answer for the same trip can fill.
        suspend fun fill(hit: Trip, fresh: Trip) {
            if (lacksFactor(hit, fresh, kwhFactor)) uncorrected += hit.id
            // What the history reports is noted for every trip, its energy in the list stays.
            val noted = LevelUse.noted(hit, fresh)
            val merged = if (hit.endTs < fillFrom || hit.endTs < keepBefore) null else fillGaps(noted ?: hit, fresh)
            val out = merged ?: noted ?: return
            trips.update(out)
            val i = existing.indexOfFirst { it.id == hit.id }
            if (i >= 0) existing[i] = out
            if (merged != null) filled++
        }
        suspend fun take(raw: JsonElement) {
            seen++
            onRaw(raw)
            val t = parse(raw, vehicleId, kwhFactor)
            if (t == null) { skipped.inc("invalid"); return }
            newestStart = maxOf(newestStart ?: 0, t.startTs)
            if (t.endTs > now - RUNNING_SEC) { runningEnd = maxOf(runningEnd ?: 0, t.endTs) }
            val grown = existing.indexOfFirst { hasGrown(it, t) }
            if (grown >= 0) {
                if (existing[grown].endTs < keepBefore) { skipped.inc("duplicate"); return }
                existing[grown] = grow(existing[grown], t).also { trips.update(it) }
                extended++; return
            }
            val startOdo = t.startOdo
            if (startOdo != null) {
                val hit = existing.firstOrNull { e ->
                    e.startOdo != null && e.endOdo != null && e.startOdo - 0.3 <= startOdo && startOdo + t.distanceKm <= e.endOdo + 0.3
                }
                if (hit != null) {
                    fill(hit, t)
                    if (hit.durationSec < 120 && hit.endTs >= keepBefore) {
                        val f = fix.getOrPut(hit.id) { longArrayOf(t.startTs, t.endTs) }
                        f[0] = minOf(f[0], t.startTs); f[1] = maxOf(f[1], t.endTs)
                    }
                    skipped.inc("duplicate"); return
                }
            }
            val byTime = existing.firstOrNull { e -> !isPartOf(e, t) && !isApart(e, t) && t.startTs in (e.startTs - 300)..(e.endTs + 300) && t.endTs in (e.startTs - 300)..(e.endTs + 300) }
            if (byTime != null) {
                fill(byTime, t)
                skipped.inc("duplicate"); return
            }
            val part = existing.indexOfFirst { isPartOf(it, t) }
            if (part >= 0) {
                if (existing[part].endTs < keepBefore) { skipped.inc("duplicate"); return }
                existing[part] = extend(existing[part], t).also { trips.update(it) }
                extended++; return
            }
            val id = trips.insert(t)
            existing += t.copy(id = id)
            added++
        }
        val reader = TripHistoryReader(if (fillAll) 200 else 40, now) { span, next -> page(vehicleId, span, next) }
        val complete = reader.read(sinceEpoch) { take(it) }
        var fixed = 0
        fix.forEach { (id, se) ->
            existing.firstOrNull { it.id == id }?.let { e ->
                // The history may really have such a short trip: then there is nothing to fix.
                if (e.startTs == se[0] && e.endTs == se[1]) return@let
                val d = (se[1] - se[0]).coerceAtLeast(1)
                trips.update(e.copy(startTs = se[0], endTs = se[1], avgSpeed = speed(e.distanceKm, d)))
                fixed++
            }
        }
        val fromFile = TripFile.replaced(files, existing)
        fromFile.update.forEach { u -> trips.update(trips.byIds(listOf(u.id)).first().copy(category = u.category)) }
        if (fromFile.delete.isNotEmpty()) fromFile.delete.map { it.id }.chunked(500).forEach { trips.deleteByIds(it) }
        val delivery = listOfNotNull(
            reader.firstPage?.let { "first answer: $it" }, "${reader.requests} requests", "divided ${reader.divided} times".takeIf { reader.divided > 0 }, "not complete".takeIf { !complete },
        ).joinToString(", ")
        return ImportResult(seen, added, skipped, fixed, filled, extended, possibleDoubles(existing), uncorrected.size, newestStart, runningEnd, complete, delivery)
    }

    private fun MutableMap<String, Int>.inc(k: String) { this[k] = (this[k] ?: 0) + 1 }

    companion object {
        /** How far back a normal import fills gaps in saved trips. */
        const val FILL_WINDOW_SEC = 48 * 3600L

        /** A trip that ended less than this ago may still go on: it is saved, and looked at again. */
        const val RUNNING_SEC = 600L

        /** Between two imports: normally, and while the history is behind the car. */
        const val INTERVAL_SEC = 3600L
        const val CATCH_UP_SEC = 840L
        /** In the first hour after the last kilometre. */
        const val CATCH_UP_SOON_SEC = 280L
        /** So long after the last kilometre the app keeps asking more often. */
        const val CATCH_UP_FOR_SEC = 6 * 3600L

        /**
         * Whether the trip history should be read now. [recheckAt]: when a trip that may
         * still have been running should have ended. [odoNow] (reported at [odoAt]) beyond [lastEndOdo], the end of
         * the newest saved trip, means that a trip is missing.
         */
        fun importDue(now: Long, lastImport: Long, recheckAt: Long?, odoNow: Double?, odoAt: Long?, lastEndOdo: Double?): Boolean {
            if (now - lastImport > INTERVAL_SEC) return true
            if (recheckAt != null && now >= recheckAt) return true
            val behindFor = behindFor(now, odoNow, odoAt, lastEndOdo) ?: return false
            return now - lastImport >= if (behindFor < 3600) CATCH_UP_SOON_SEC else CATCH_UP_SEC
        }

        /** Seconds since the car reported kilometres that no saved trip covers; null when there are none, or for too long. */
        fun behindFor(now: Long, odoNow: Double?, odoAt: Long?, lastEndOdo: Double?): Long? {
            if (odoNow == null || odoAt == null || lastEndOdo == null || odoNow - lastEndOdo <= 0.5) return null
            return (now - odoAt).takeIf { it < CATCH_UP_FOR_SEC }
        }

        /** [saved] is the beginning of [fresh]: same start, overlapping, but shorter and ended earlier. */
        fun isPartOf(saved: Trip, fresh: Trip): Boolean {
            if (saved.source != "cloud" || fresh.endTs <= saved.endTs || (fresh.startTs >= saved.endTs && fresh.startTs != saved.startTs)) return false
            if (fresh.distanceKm <= saved.distanceKm + 0.3) return false
            val a = saved.startOdo; val b = fresh.startOdo
            return if (a != null && b != null) kotlin.math.abs(a - b) <= 0.3 else kotlin.math.abs(saved.startTs - fresh.startTs) <= 300
        }

        /** [fresh] is [saved] with a later end or more energy, as the history had it while the trip was running. */
        fun hasGrown(saved: Trip, fresh: Trip): Boolean {
            if (saved.source != "cloud" || kotlin.math.abs(saved.startTs - fresh.startTs) > 60) return false
            val a = saved.startOdo; val b = fresh.startOdo
            if (a != null && b != null && kotlin.math.abs(a - b) > 0.3) return false
            if (fresh.endTs > saved.endTs) return fresh.distanceKm >= saved.distanceKm - 0.05
            // The same end, but the energy was not complete yet.
            fun more(old: Double?, new: Double?) = old != null && new != null && new > old * 1.01
            return fresh.endTs == saved.endTs && kotlin.math.abs(fresh.distanceKm - saved.distanceKm) < 0.05 && saved.socEntry == null &&
                ((!saved.kwhEstimated && more(saved.kwh, fresh.kwh) && !lacksFactor(saved, fresh, app.plumen.domain.StatusParser.KWH_FACTOR)) || more(saved.fuelL, fresh.fuelL))
        }

        /**
         * [saved] grown to [fresh]. With more kilometres the battery level at the end is no longer
         * right ([extend]); if only the end or the energy became more exact, everything else stays.
         */
        fun grow(saved: Trip, fresh: Trip): Trip {
            if (fresh.distanceKm > saved.distanceKm + 0.3) return extend(saved, fresh)
            return saved.copy(
                endTs = fresh.endTs, distanceKm = fresh.distanceKm, endOdo = fresh.endOdo ?: saved.endOdo, avgSpeed = fresh.avgSpeed ?: saved.avgSpeed,
                kwh = fresh.kwh ?: saved.kwh, kwhEstimated = fresh.kwh == null && saved.kwhEstimated,
                reportedStartSoc = fresh.reportedStartSoc, reportedEndSoc = fresh.reportedEndSoc, reportedWh = fresh.reportedWh,
                byLevel = false, reportedOff = false, packKwh = saved.packKwh.takeIf { !saved.byLevel }, fuelL = fresh.fuelL ?: saved.fuelL,
                endLat = fresh.endLat ?: saved.endLat, endLon = fresh.endLon ?: saved.endLon, endAlt = fresh.endAlt ?: saved.endAlt,
            )
        }

        /**
         * Different kilometres, or without a mileage different times: not the same trip, even if
         * both lie within a few minutes.
         */
        fun isApart(a: Trip, b: Trip): Boolean {
            val a0 = a.startOdo; val a1 = a.endOdo; val b0 = b.startOdo; val b1 = b.endOdo
            if (a0 != null && a1 != null && b0 != null && b1 != null && a1 > a0) return minOf(a1, b1) - maxOf(a0, b0) < b.distanceKm / 2
            return minOf(a.endTs, b.endTs) - maxOf(a.startTs, b.startTs) < b.durationSec / 2
        }

        /**
         * [saved] with the real end from [fresh]. The energy of the part is not that of the trip, so
         * it is replaced, also by none. The start and what the user set stay.
         */
        fun extend(saved: Trip, fresh: Trip): Trip = saved.copy(
            endTs = fresh.endTs, distanceKm = fresh.distanceKm, endOdo = fresh.endOdo, avgSpeed = fresh.avgSpeed,
            kwh = fresh.kwh, kwhEstimated = false, reportedStartSoc = fresh.reportedStartSoc, reportedEndSoc = fresh.reportedEndSoc, reportedWh = fresh.reportedWh,
            byLevel = false, reportedOff = false, packKwh = saved.packKwh.takeIf { !saved.byLevel }, fuelL = fresh.fuelL, endSoc = null, socEntry = null,
            endLat = fresh.endLat, endLon = fresh.endLon, endAlt = fresh.endAlt,
        )

        /** Trips saved twice: those that [TripCleanup] would remove and those it leaves alone. */
        fun possibleDoubles(list: List<Trip>): Int = TripCleanup.plan(list).doubles

        /** The energy of [saved] is the history's value of the same trip ([fresh]) without [factor]. */
        fun lacksFactor(saved: Trip, fresh: Trip, factor: Double): Boolean {
            val a = saved.kwh ?: return false
            val b = fresh.kwh ?: return false
            if (factor == 1.0 || b < 0.2 || saved.kwhEstimated || kotlin.math.abs(saved.distanceKm - fresh.distanceKm) > 0.5) return false
            return kotlin.math.abs(a - b / factor) < b * 0.01
        }

        /** Trips shorter than this are not worth asking about a missing consumption. */
        const val MIN_FILL_KM = 1.0

        /**
         * Where an import starts. Normal runs continue from the last import (one day of overlap),
         * reaching back to [oldestGapStart] for recent trips without consumption. The manual
         * history import ([fillAll]) always covers all [days], so older gaps are filled too.
         */
        fun importSince(now: Long, days: Int, lastImport: Long, fillAll: Boolean, oldestGapStart: Long?): Long {
            val full = now - days * 86400L
            if (fillAll) return full
            val since = maxOf(full, lastImport - 86400)
            return oldestGapStart?.let { minOf(since, it - 600) } ?: since
        }

        /**
         * Where the first import starts that knows whether the history was read to the end: older versions
         * did not notice when it broke off. It covers [days], and goes back to before the oldest place in
         * [saved] where kilometres are missing between two trips.
         */
        fun catchUpSince(now: Long, days: Int, saved: List<Trip>): Long {
            val full = now - days * 86400L
            val hole = saved.sortedBy { it.startTs }.zipWithNext().firstOrNull { (a, b) ->
                a.startTs >= now - MAX_DAYS * 86400L && a.endOdo != null && b.startOdo != null && b.startOdo - a.endOdo > 1
            } ?: return full
            return minOf(full, hole.first.endTs - 600)
        }

        /** How far back the history is asked for at all. */
        const val MAX_DAYS = 400

        /** So often an import that did not get to the end is repeated from the same start. */
        const val TRIES = 3

        /** A saved trip that still lacks its energy use (or positions) and is long enough to have one. */
        fun hasGaps(t: Trip): Boolean =
            t.source != TripFile.SOURCE && t.distanceKm >= MIN_FILL_KM && (((t.kwh == null || t.kwhEstimated) && !t.byLevel && !t.reportedOff && t.fuelL == null) || t.startLat == null || t.endLat == null)

        /**
         * [saved] with the gaps that [fresh] can fill: energy use and positions, only where [saved]
         * has none. Null when nothing changes, or when [fresh] is not the same trip (its distance
         * differs by more than 0.5 km, e.g. one part of a longer trip). Category, times and
         * everything else stay as they are.
         */
        fun fillGaps(saved: Trip, fresh: Trip): Trip? {
            if (saved.distanceKm < MIN_FILL_KM || kotlin.math.abs(saved.distanceKm - fresh.distanceKm) > 0.5) return null
            // Electricity and fuel separately, so a plug-in hybrid gets the part that was missing.
            // A value calculated from the battery level counts as a gap: the measured one replaces it.
            val measuredKwh = saved.kwh.takeIf { !saved.kwhEstimated }
            // The value from the level or the battery stays when the reported energy is known not to fit it (LevelUse, TripProof).
            val freshKwh = fresh.kwh?.takeIf { it > 0 && !saved.byLevel && !saved.reportedOff }
            val kwh = measuredKwh ?: freshKwh ?: saved.kwh
            val estimated = measuredKwh == null && freshKwh == null && saved.kwhEstimated
            val fuel = saved.fuelL ?: fresh.fuelL?.takeIf { it > 0 }
            val start = saved.startLat == null && fresh.startLat != null && fresh.startLon != null
            val end = saved.endLat == null && fresh.endLat != null && fresh.endLon != null
            val out = saved.copy(
                kwh = kwh, kwhEstimated = estimated, fuelL = fuel,
                startLat = if (start) fresh.startLat else saved.startLat,
                startLon = if (start) fresh.startLon else saved.startLon,
                startAlt = if (start) saved.startAlt ?: fresh.startAlt else saved.startAlt,
                endLat = if (end) fresh.endLat else saved.endLat,
                endLon = if (end) fresh.endLon else saved.endLon,
                endAlt = if (end) saved.endAlt ?: fresh.endAlt else saved.endAlt,
            )
            return out.takeIf { it != saved }
        }

        /** Start and end of a history entry (field names differ by brand and version); null without a start. */
        fun times(o: JsonObject): Pair<Long, Long>? {
            val ts = o.obj("timestamps")
            val duration = o.num("duration")?.toLong() ?: 0
            val end = isoToEpoch(o.str("stoppedAt") ?: o.str("endDate") ?: ts.str("end") ?: ts.str("stoppedAt"))
            val start = isoToEpoch(o.str("startedAt") ?: o.str("startDate") ?: ts.str("start") ?: ts.str("startedAt"))
                ?: end?.takeIf { duration > 0 }?.let { it - duration }
                ?: isoToEpoch(o.str("createdAt")) ?: return null
            return start to (end ?: (start + duration))
        }

        /** Why [parse] cannot use an entry; null when it can. */
        fun unusable(raw: JsonElement): LogText? = when {
            raw !is JsonObject || times(raw) == null -> LogText.NO_START
            raw.num("distance") == null -> LogText.NO_DISTANCE
            raw.num("distance")!! < 0.1 -> LogText.TOO_SHORT
            else -> null
        }

        /** Parses one entry of the trip history. Returns null for unusable entries. */
        fun parse(raw: JsonElement, vehicleId: String, kwhFactor: Double): Trip? {
            val o = raw as? JsonObject ?: return null
            val (start, end) = times(o) ?: return null
            val dist = o.num("distance") ?: return null
            if (dist < 0.1) return null
            var kwh: Double? = null
            var wh: Double? = null
            var fuel: Double? = null
            (o.el("energyConsumptions") as? JsonArray)?.forEach { ec ->
                when (ec.str("type")) {
                    "Electric" -> { wh = ec.num("consumption")?.takeIf { it > 0 }; kwh = wh?.let { it / 1000 * kwhFactor } }
                    "Fuel" -> fuel = ec.num("consumption")?.takeIf { it > 0 }?.let { it / 1000 }
                }
            }
            fun level(field: String) = o.arr(field)?.firstOrNull { it.str("type") == "Electric" }?.num("level")?.takeIf { it in 0.0..100.0 }
            val sp = o.obj("startPosition").obj("geometry").arr("coordinates")
            val ep = (o.obj("stopPosition") ?: o.obj("endPosition")).obj("geometry").arr("coordinates")
            fun n(a: JsonArray?, i: Int) = (a?.getOrNull(i) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
            fun c(a: JsonArray?, i: Int) = n(a, i)?.takeIf { ReadingCheck.place(n(a, 1), n(a, 0)) }
            val startOdo = o.num("startMileage")
            return Trip(
                vehicleId = vehicleId,
                startTs = start,
                endTs = end,
                distanceKm = Math.round(dist * 10) / 10.0,
                startOdo = startOdo,
                endOdo = startOdo?.let { Math.round((it + dist) * 10) / 10.0 },
                kwh = kwh,
                fuelL = fuel,
                // kinetic.avgSpeed has no reliable unit (HA integration #730): distance ÷ driving time instead.
                avgSpeed = speed(dist, end - start),
                startLat = c(sp, 1), startLon = c(sp, 0), startAlt = c(sp, 2),
                endLat = c(ep, 1), endLon = c(ep, 0), endAlt = c(ep, 2),
                source = "cloud",
                reportedStartSoc = level("startEnergies"), reportedEndSoc = level("endEnergies"), reportedWh = wh,
            )
        }

        fun speed(km: Double, sec: Long): Double? =
            if (sec >= 60) (km / (sec / 3600.0)).takeIf { it <= 200 }?.let { Math.round(it * 10) / 10.0 } else null
    }
}
