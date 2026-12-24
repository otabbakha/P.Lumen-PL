package app.plumen.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** Lenient JSON reader shared by the whole app. */
val AppJson = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

/** Null-safe navigation helpers for loosely typed API responses. */
fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
fun JsonElement?.arr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray
fun JsonElement?.el(key: String): JsonElement? = (this as? JsonObject)?.get(key)?.takeIf { it !is JsonNull }

fun JsonElement?.str(key: String): String? = (el(key) as? JsonPrimitive)?.contentOrNull
fun JsonElement?.num(key: String): Double? = (el(key) as? JsonPrimitive)?.let { p ->
    p.doubleOrNull ?: p.contentOrNull?.replace(',', '.')?.toDoubleOrNull()
}
fun JsonElement?.bool(key: String): Boolean? = (el(key) as? JsonPrimitive)?.let { p ->
    p.booleanOrNull ?: when (p.contentOrNull?.lowercase()) { "1", "true", "yes" -> true; "0", "false", "no" -> false; else -> null }
}

/** Walks a dotted path such as "extension.electric.charging". */
fun JsonElement?.path(path: String): JsonElement? =
    path.split('.').fold(this) { acc, k -> acc.el(k) }

/** First object in [array] whose [key] equals [value]. */
fun JsonArray?.firstWith(key: String, value: String): JsonObject? =
    this?.firstOrNull { (it as? JsonObject)?.str(key) == value } as? JsonObject

/** Flattens any JSON value into "a.b[0].c" → value pairs (used for the cloud data screen). */
fun flatten(e: JsonElement?, prefix: String = "", out: MutableList<Pair<String, String>> = mutableListOf()): List<Pair<String, String>> {
    when (e) {
        is JsonObject -> e.forEach { (k, v) -> if (!k.startsWith("_")) flatten(v, if (prefix.isEmpty()) k else "$prefix.$k", out) }
        is JsonArray -> e.forEachIndexed { i, v -> flatten(v, "$prefix[$i]", out) }
        is JsonPrimitive -> out += prefix to (e.contentOrNull ?: "null")
        else -> out += prefix to "null"
    }
    return out
}

private val ISO_DURATION = Regex("""P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?""")

/** ISO-8601 duration like "PT2H10M" → seconds. */
fun isoDurationSeconds(s: String?): Long? {
    if (s.isNullOrBlank()) return null
    val m = ISO_DURATION.matchEntire(s.trim()) ?: return null
    val (d, h, mi, se) = m.destructured
    if (d.isEmpty() && h.isEmpty() && mi.isEmpty() && se.isEmpty()) return null
    return (d.toLongOrNull() ?: 0) * 86400 + (h.toLongOrNull() ?: 0) * 3600 + (mi.toLongOrNull() ?: 0) * 60 + (se.toDoubleOrNull()?.toLong() ?: 0)
}

/** ISO-8601 timestamp → epoch seconds. */
fun isoToEpoch(s: String?): Long? = try {
    if (s.isNullOrBlank()) null else java.time.OffsetDateTime.parse(s.replace("Z", "+00:00")).toEpochSecond()
} catch (_: Exception) {
    try { java.time.Instant.parse(s).epochSecond } catch (_: Exception) { null }
}
