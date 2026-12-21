package app.plumen.domain

import app.plumen.api.StellantisApi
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
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Result of one import run (shown in the cloud-data screen for diagnosis). */
data class ImportResult(val seen: Int, val added: Int, val skipped: Map<String, Int>, val timesFixed: Int, val filled: Int = 0, val pageLimitReached: Boolean = false)

/**
 * Imports trips from the cloud trip history.
 * Duplicate protection: a trip is skipped if its kilometre range (±0.3 km) lies inside an existing
 * trip, or if its time span lies inside an existing trip (±5 min). Existing trips without a real
 * duration take start and end from the history.
 *
 * The history often lists a fresh trip before its energy use is known. A trip already saved
 * without consumption (or without positions) therefore takes those values from a later answer:
 * only gaps are filled, nothing that is already there or that the user set is changed. Normal
 * imports do this for trips of the last [FILL_WINDOW_SEC]; the manual history import for all.
 */
class TripImporter(private val api: StellantisApi, private val trips: TripDao) {

    suspend fun import(vehicleId: String, sinceEpoch: Long, kwhFactor: Double, fillAll: Boolean = false, now: Long = System.currentTimeMillis() / 1000): ImportResult {
        val existing = trips.since(vehicleId, sinceEpoch - 86400).toMutableList()
        val skipped = mutableMapOf<String, Int>()
        val fix = mutableMapOf<Long, LongArray>()
        var seen = 0
        var added = 0
        var filled = 0
        val fillFrom = if (fillAll) Long.MIN_VALUE else now - FILL_WINDOW_SEC
        // Saves the gaps that a later answer for the same trip can fill.
        suspend fun fill(hit: Trip, fresh: Trip) {
            if (hit.endTs < fillFrom) return
            val merged = fillGaps(hit, fresh) ?: return
            trips.update(merged)
            val i = existing.indexOfFirst { it.id == hit.id }
            if (i >= 0) existing[i] = merged
            filled++
        }
        var next: String? = null
        val fromIso = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(sinceEpoch).atOffset(ZoneOffset.UTC))
        var limitReached = false
        val maxPages = if (fillAll) 200 else 40
        for (page in 0 until maxPages) {
            val j = api.tripsPage(vehicleId, fromIso, next)
            val list = j.obj("_embedded").arr("trips") ?: JsonArray(emptyList())
            for (raw in list) {
                seen++
                val t = parse(raw, vehicleId, kwhFactor)
                if (t == null) { skipped.inc("invalid"); continue }
                val startOdo = t.startOdo
                if (startOdo != null) {
                    val hit = existing.firstOrNull { e ->
                        e.startOdo != null && e.endOdo != null && e.startOdo - 0.3 <= startOdo && startOdo + t.distanceKm <= e.endOdo + 0.3
                    }
                    if (hit != null) {
                        fill(hit, t)
                        if (hit.durationSec < 120) {
                            val f = fix.getOrPut(hit.id) { longArrayOf(t.startTs, t.endTs) }
                            f[0] = minOf(f[0], t.startTs); f[1] = maxOf(f[1], t.endTs)
                        }
                        skipped.inc("duplicate"); continue
                    }
                }
                val byTime = existing.firstOrNull { e -> t.startTs in (e.startTs - 300)..(e.endTs + 300) && t.endTs in (e.startTs - 300)..(e.endTs + 300) }
                if (byTime != null) {
                    fill(byTime, t)
                    skipped.inc("duplicate"); continue
                }
                val id = trips.insert(t)
                existing += t.copy(id = id)
                added++
            }
            next = (j.obj("_links").obj("next")).str("href")?.takeIf { "/trips" in it } ?: break
            if (page == maxPages - 1) limitReached = true
        }
        var fixed = 0
        fix.forEach { (id, se) ->
            existing.firstOrNull { it.id == id }?.let { e ->
                val d = (se[1] - se[0]).coerceAtLeast(1)
                trips.update(e.copy(startTs = se[0], endTs = se[1], avgSpeed = speed(e.distanceKm, d)))
                fixed++
            }
        }
        return ImportResult(seen, added, skipped, fixed, filled, limitReached)
    }

    private fun MutableMap<String, Int>.inc(k: String) { this[k] = (this[k] ?: 0) + 1 }

    companion object {
        /** How far back a normal import fills gaps in saved trips. */
        const val FILL_WINDOW_SEC = 48 * 3600L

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

        /** A saved trip that still lacks its energy use (or positions) and is long enough to have one. */
        fun hasGaps(t: Trip): Boolean =
            t.distanceKm >= MIN_FILL_KM && (((t.kwh == null || t.kwhEstimated) && t.fuelL == null) || t.startLat == null || t.endLat == null)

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
            val freshKwh = fresh.kwh?.takeIf { it > 0 }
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

        /** Parses one entry of the trip history. Returns null for unusable entries. */
        fun parse(raw: JsonElement, vehicleId: String, kwhFactor: Double): Trip? {
            val o = raw as? JsonObject ?: return null
            val ts = o.obj("timestamps")
            val duration = o.num("duration")?.toLong() ?: 0
            var start = isoToEpoch(o.str("startedAt") ?: o.str("startDate") ?: ts.str("start") ?: ts.str("startedAt"))
            var end = isoToEpoch(o.str("stoppedAt") ?: o.str("endDate") ?: ts.str("end") ?: ts.str("stoppedAt"))
            if (start == null && end != null && duration > 0) start = end - duration
            if (start == null) start = isoToEpoch(o.str("createdAt"))
            if (start == null) return null
            if (end == null) end = start + duration
            val dist = o.num("distance") ?: return null
            if (dist < 0.1) return null
            var kwh: Double? = null
            var fuel: Double? = null
            (o.el("energyConsumptions") as? JsonArray)?.forEach { ec ->
                when (ec.str("type")) {
                    "Electric" -> kwh = ec.num("consumption")?.takeIf { it > 0 }?.let { it / 1000 * kwhFactor }
                    "Fuel" -> fuel = ec.num("consumption")?.takeIf { it > 0 }?.let { it / 1000 }
                }
            }
            val sp = o.obj("startPosition").obj("geometry").arr("coordinates")
            val ep = (o.obj("stopPosition") ?: o.obj("endPosition")).obj("geometry").arr("coordinates")
            fun c(a: JsonArray?, i: Int) = (a?.getOrNull(i) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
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
            )
        }

        fun speed(km: Double, sec: Long): Double? =
            if (sec >= 60) (km / (sec / 3600.0)).takeIf { it <= 200 }?.let { Math.round(it * 10) / 10.0 } else null
    }
}
