package app.plumen.domain

import app.plumen.core.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.time.LocalDate

/** The kinds of raw answers the app keeps for 7 days. Trips have their own log ([TripRawLog]). */
enum class RawKind { STATUS, TRIPS, VEHICLES, MAINTENANCE, ALERTS, COMMANDS }

/** One fetched answer. [text]: its JSON, or null when it was the same as the one before. */
data class RawAnswer(val at: Long, val changed: Boolean, val text: String?) {
    val json: JsonElement? by lazy { text?.let { t -> runCatching { AppJson.parseToJsonElement(t) }.getOrNull() } }
}

/** How answers are written and compared; one line per answer: "time|1|{json}". */
object RawLog {
    const val DAYS = 7
    /** Times alone are not a change: the car sends new ones with every answer. */
    private val TIMES = setOf("createdAt", "updatedAt")

    fun line(a: RawAnswer): String = "${a.at}|${if (a.changed) 1 else 0}|${a.text.orEmpty()}"

    fun parse(line: String): RawAnswer? {
        val p = line.split('|', limit = 3)
        if (p.size < 3) return null
        return RawAnswer(p[0].toLongOrNull() ?: return null, p[1] == "1", p[2].ifEmpty { null })
    }

    /** Without the links, which only repeat the address of the entry. */
    fun clean(e: JsonElement): JsonElement = without(e, setOf("_links"))
    fun same(a: JsonElement?, b: JsonElement): Boolean = a != null && without(a, TIMES) == without(b, TIMES)

    private fun without(e: JsonElement, keys: Set<String>): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.filterKeys { it !in keys }.mapValues { without(it.value, keys) })
        is JsonArray -> JsonArray(e.map { without(it, keys) })
        else -> e
    }

    /** Oldest first. An unchanged answer gets the text of the one it repeats, so each can be opened. */
    fun filled(list: List<RawAnswer>): List<RawAnswer> {
        var last: String? = null
        return list.map { a ->
            if (a.text != null || a.changed) { last = a.text; a } else a.copy(text = last)
        }
    }
}

/**
 * The raw answers of the last [RawLog.DAYS] days, one file per kind, vehicle and day in [dir] (the
 * app's private storage). Files are not part of backups.
 */
class RawStore(private val dir: File, private val date: (Long) -> LocalDate) {
    private val last = HashMap<String, JsonElement?>()
    private val _version = MutableStateFlow(0)
    /** Counts up with every stored answer. */
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Stores [answer]; returns whether it differs from the one before. */
    @Synchronized
    fun add(kind: RawKind, vehicleId: String, answer: JsonElement, now: Long): Boolean {
        val day = date(now).toEpochDay()
        dir.mkdirs()
        prune(day)
        val a = RawLog.clean(answer)
        val key = prefix(kind, vehicleId)
        if (key !in last) last[key] = files(key).lastOrNull()?.let { f -> read(f).lastOrNull { it.text != null }?.json }
        val changed = !RawLog.same(last[key], a)
        last[key] = a
        val f = File(dir, "$key$day.log")
        // The first answer of a day is always complete, because older days get deleted.
        val text = a.toString().takeIf { (changed || !f.exists()) && f.length() < MAX_BYTES }
        f.appendText(RawLog.line(RawAnswer(now, changed, text)) + "\n")
        _version.value++
        return changed
    }

    /** All stored answers, oldest first. */
    @Synchronized
    fun read(kind: RawKind, vehicleId: String, now: Long): List<RawAnswer> {
        val from = date(now).toEpochDay() - RawLog.DAYS + 1
        return RawLog.filled(files(prefix(kind, vehicleId)).filter { day(it) >= from }.flatMap { read(it) })
    }

    /** Deletes what is older than 7 days, for all vehicles. */
    @Synchronized
    fun prune(today: Long) {
        dir.listFiles()?.forEach { if (day(it) <= today - RawLog.DAYS) it.delete() }
    }

    private fun prefix(kind: RawKind, vehicleId: String) = "${kind.name.lowercase()}-${vehicleId.filter { it.isLetterOrDigit() }}-"
    private fun day(f: File): Long = f.name.removeSuffix(".log").substringAfterLast('-').toLongOrNull() ?: 0
    private fun files(prefix: String): List<File> = dir.listFiles()?.filter { it.name.startsWith(prefix) }.orEmpty().sortedBy { day(it) }
    private fun read(f: File): List<RawAnswer> = f.readLines().mapNotNull { RawLog.parse(it) }

    companion object { const val MAX_BYTES = 2_000_000L }
}
