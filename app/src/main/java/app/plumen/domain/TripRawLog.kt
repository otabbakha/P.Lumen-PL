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

    private fun decode(s: String?): List<JsonObject> =
        runCatching { (AppJson.parseToJsonElement(s ?: "[]") as JsonArray).filterIsInstance<JsonObject>() }.getOrDefault(emptyList())

    private fun time(e: JsonObject): Long = e.num("at")?.toLong() ?: 0

    /** Start of the trip as the import reads it (padded, so it sorts by time), otherwise its id. */
    private fun key(t: JsonObject?): String =
        t?.let { TripImporter.times(it) }?.first?.toString()?.padStart(12, '0') ?: t.str("id").orEmpty()
}
