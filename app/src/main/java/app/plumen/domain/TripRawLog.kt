package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.core.arr
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate

/**
 * The trip history's own answers of the last 7 days, to see whether and when a value arrived. For
 * each trip an answer is stored with its time only when it differs from the one before. Kept only
 * on the phone (a "raw:" entry, so not in backups).
 */
object TripRawLog {
    const val KEEP_SEC = 7 * 86400L
    const val MAX_CHARS = 300_000

    fun add(saved: String?, answers: List<JsonElement>, now: Long): String {
        val list = decode(saved).filter { time(it) >= now - KEEP_SEC }.toMutableList()
        val last = HashMap<String, JsonElement?>()
        list.forEach { last[key(it.obj("trip"))] = it["trip"] }
        answers.forEach { a ->
            // The links only repeat the address of the entry.
            val trip = JsonObject((a as? JsonObject ?: return@forEach).filterKeys { it != "_links" })
            val k = key(trip)
            if (last[k] == trip) return@forEach
            last[k] = trip
            list += buildJsonObject { put("at", JsonPrimitive(now)); put("trip", trip) }
        }
        // Over the limit: the oldest trips go first.
        val sizes = list.associateWith { it.toString().length + 1 }
        var total = sizes.values.sum()
        val out = list.toMutableList()
        for (e in list.sortedBy { key(it.obj("trip")) }) {
            if (total <= MAX_CHARS) break
            out.remove(e); total -= sizes.getValue(e)
        }
        return JsonArray(out).toString()
    }

    /** The newest [n] trips for a problem report: distance, energy and field names, no times or places. */
    fun summary(saved: String?, n: Int = 5): List<String> =
        decode(saved).groupBy { key(it.obj("trip")) }.toSortedMap().values.toList().takeLast(n).reversed().map { answers ->
            val t = answers.last().obj("trip")
            val energy = t.arr("energyConsumptions")?.joinToString(" + ") { "${it.str("type") ?: "?"} ${it.num("consumption") ?: "none"}" }
            "${t.num("distance") ?: "?"} km · energy: ${energy?.ifEmpty { "empty" } ?: "missing"} · answers: ${answers.size} · fields: ${t?.keys.orEmpty().sorted().joinToString()}"
        }

    /**
     * Whether the places of the newest [n] trips can be right, for a problem report: only distances
     * between them, never a place. "moved": how far the place of a later answer is from the first one.
     */
    fun placeCheck(saved: String?, n: Int = 5): List<String> {
        val trips = decode(saved).groupBy { key(it.obj("trip")) }.toSortedMap().values.toList().takeLast(n)
            .map { l -> l.sortedBy { time(it) }.mapNotNull { TripImporter.parse(it.obj("trip") ?: return@mapNotNull null, "", 1.0) } }.filter { it.isNotEmpty() }
        fun km(a: Pair<Double, Double>?, b: Pair<Double, Double>?) =
            if (a == null || b == null) "?" else "%.1f km".format(java.util.Locale.ROOT, MyPlaces.distanceM(a.first, a.second, b.first, b.second) / 1000)
        fun start(t: app.plumen.db.Trip) = t.startLat?.let { la -> t.startLon?.let { la to it } }
        fun end(t: app.plumen.db.Trip) = t.endLat?.let { la -> t.endLon?.let { la to it } }
        return trips.mapIndexed { i, l ->
            val t = l.last()
            val next = trips.getOrNull(i + 1)?.last()
            "driven ${t.distanceKm} km · straight line ${km(start(t), end(t))} · start moved ${km(start(l.first()), start(t))} · end moved ${km(end(l.first()), end(t))}" +
                (next?.let { " · end to next start ${km(end(t), start(it))}" } ?: "")
        }.reversed()
    }

    /**
     * The battery at the start and at the end of the newest [n] trips beside the energy reported for
     * them, for a problem report: whether that is all that left the battery, heating included. How
     * these fields are built is not documented, so every number in them is named by its field.
     */
    fun energyCheck(saved: String?, n: Int = 5): List<String> =
        decode(saved).groupBy { key(it.obj("trip")) }.toSortedMap().values.toList().takeLast(n).reversed().map { answers ->
            val t = answers.last().obj("trip")
            val from = numbers(t?.get("startEnergies")); val to = numbers(t?.get("endEnergies"))
            val both = (from.keys + to.keys).take(12).joinToString(" · ") { k ->
                val a = from[k]; val b = to[k]
                "$k ${plain(a)} → ${plain(b)}" + if (a != null && b != null) " (difference ${plain(a - b)})" else ""
            }
            val reported = t.arr("energyConsumptions")?.joinToString(" + ") { "${it.str("type") ?: "?"} ${plain(it.num("consumption"))}" }
            "${both.ifEmpty { "no numbers" }} · reported ${reported?.ifEmpty { null } ?: "nothing"}"
        }

    private fun plain(v: Double?): String = v?.let { java.math.BigDecimal(it).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() } ?: "?"

    /** All numbers below [e] by the names on the way to them; a list entry by its type. No texts, no places. */
    private fun numbers(e: JsonElement?, path: String = ""): Map<String, Double> = when (e) {
        is JsonObject -> e.filterKeys { k -> PLACE.none { it in k.lowercase() } }
            .map { (k, v) -> numbers(v, if (path.isEmpty()) k else "$path.$k") }.fold(emptyMap()) { a, b -> a + b }
        is JsonArray -> e.mapIndexed { i, v -> numbers(v, listOf(path, v.str("type") ?: "$i").filter { it.isNotEmpty() }.joinToString(".")) }.fold(emptyMap()) { a, b -> a + b }
        is JsonPrimitive -> if (e.isString) emptyMap() else e.content.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { mapOf(path to it) } ?: emptyMap()
        null -> emptyMap()
    }

    private val PLACE = listOf("position", "coord", "geometry", "lat", "lon")

    /** One stored answer for a trip. [first]: the first one with an energy value. */
    data class Answer(val at: Long, val kwh: Double?, val fuelL: Double?, val first: Boolean, val raw: JsonObject)
    /** A trip with all its answers (oldest first) and the distance from the newest one. */
    data class RawTrip(val start: Long?, val km: Double?, val answers: List<Answer>)
    /** What was stored on one day. */
    data class Day(val chars: Int, val answers: Int)

    /** All trips of the log, newest first. Electric energy with [kwhFactor], as in the trip list. */
    fun trips(saved: String?, kwhFactor: Double): List<RawTrip> =
        decode(saved).groupBy { key(it.obj("trip")) }.toSortedMap().values.reversed().map { list ->
            var found = false
            val answers = list.sortedBy { time(it) }.map { e ->
                val t = e.obj("trip") ?: JsonObject(emptyMap())
                fun energy(type: String) = t.arr("energyConsumptions")?.firstOrNull { it.str("type") == type }?.num("consumption")?.takeIf { it > 0 }?.let { it / 1000 }
                val kwh = energy("Electric")?.let { it * kwhFactor }
                val fuel = energy("Fuel")
                val first = !found && (kwh != null || fuel != null)
                if (first) found = true
                Answer(time(e), kwh, fuel, first, t)
            }
            val newest = answers.last().raw
            RawTrip(TripImporter.times(newest)?.first, newest.num("distance"), answers)
        }

    /** How much was stored on which day (only days with data). */
    fun days(saved: String?, date: (Long) -> LocalDate): Map<LocalDate, Day> =
        decode(saved).groupBy { date(time(it)) }.mapValues { (_, l) -> Day(l.sumOf { it.toString().length }, l.size) }

    private fun decode(s: String?): List<JsonObject> =
        runCatching { (AppJson.parseToJsonElement(s ?: "[]") as JsonArray).filterIsInstance<JsonObject>() }.getOrDefault(emptyList())

    private fun time(e: JsonObject): Long = e.num("at")?.toLong() ?: 0

    /** Start of the trip as the import reads it (padded, so it sorts by time), otherwise its id. */
    private fun key(t: JsonObject?): String =
        t?.let { TripImporter.times(it) }?.first?.toString()?.padStart(12, '0') ?: t.str("id").orEmpty()
}
