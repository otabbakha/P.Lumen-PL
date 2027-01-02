package app.plumen.navi

import app.plumen.core.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.LocalTime

/**
 * Speed limits from OpenStreetMap for exactly the pieces of road the route runs on. Where nobody has entered one, or it depends on
 * something the phone cannot know, such as rain or a display above the road, there is none: no sign is better than a wrong one.
 */
internal class Limits {
    private class Way(val tags: Map<String, String>, val along: Boolean)
    private val ways = HashMap<Pair<Long, Long>, Way>()
    /** Each way with the place of its points: the route leaves out some in between. */
    private val whole = HashMap<Long, MutableList<Pair<Map<String, String>, Map<Long, Int>>>>()
    /** Up to here (km) the service has been asked. */
    var until = 0.0
        private set

    /** The next points of [r] to ask for from [km] on; empty when enough is known. */
    fun missing(r: NaviRoute, km: Double): List<Long> {
        if (r.nodes.isEmpty() || until >= r.km || until - km > SPARE_KM) return emptyList()
        val from = r.nodeAt(maxOf(km, until))
        return r.nodes.asList().subList(from, minOf(r.nodes.size, from + MOST))
    }

    /** The answer for [asked]; false when it is none. */
    fun add(r: NaviRoute, asked: List<Long>, json: String): Boolean {
        val list = (runCatching { AppJson.parseToJsonElement(json) }.getOrNull() as? JsonObject)?.get("elements") as? JsonArray ?: return false
        list.filterIsInstance<JsonObject>().forEach { w ->
            val tags = (w["tags"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { k to it.content } }.toMap()
            val n = (w["nodes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.longOrNull }
            n.zipWithNext { a, b -> ways[a to b] = Way(tags, true); ways.getOrPut(b to a) { Way(tags, false) } }
            val place = n.withIndex().associate { (i, id) -> id to i }
            n.toSet().forEach { whole.getOrPut(it) { ArrayList() } += tags to place }
        }
        val last = r.nodes.asList().lastIndexOf(asked.last())
        until = if (last >= r.nodes.lastIndex) r.km else r.nodeKm[maxOf(last, 0)]
        return true
    }

    /** The limit (km/h) at [km], [NONE] where there is none, null when it is not certain. */
    fun at(r: NaviRoute, km: Double, now: LocalTime): Int? {
        if (r.nodes.size < 2) return null
        val i = r.nodeAt(km)
        val a = r.nodes[i]; val b = r.nodes[minOf(i + 1, r.nodes.lastIndex)]
        val w = ways[a to b] ?: whole[a]?.singleOrNull { (_, place) -> b in place }?.let { (tags, place) -> Way(tags, place.getValue(a) < place.getValue(b)) } ?: return null
        return read(w.tags, w.along, now)
    }

    companion object {
        const val NONE = 999
        private const val SPARE_KM = 4.0
        /** Points in one question: a few kilometres in a town, far more on a motorway. */
        private const val MOST = 500

        fun question(nodes: List<Long>) = "[out:json][timeout:20];node(id:${nodes.distinct().joinToString(",")});way(bn)[highway][maxspeed];out body;"

        private val TIMES = Regex("""(\S+(?: mph)?) ?@ ?\(?(\d\d):(\d\d)-(\d\d):(\d\d)\)?""")

        internal fun read(tags: Map<String, String>, along: Boolean, now: LocalTime): Int? {
            val way = if (along) "maxspeed:forward" else "maxspeed:backward"
            if ("maxspeed:variable" in tags || "maxspeed:lanes" in tags || "$way:variable" in tags || "$way:lanes" in tags) return null
            val base = number(tags[way] ?: tags["maxspeed"] ?: return null) ?: return null
            val other = tags["$way:conditional"] ?: tags["maxspeed:conditional"] ?: return base
            // Only times of the day can be told for certain.
            other.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { c ->
                val (v, h, m, h2, m2) = (TIMES.matchEntire(c) ?: return null).destructured
                val a = h.toInt() * 60 + m.toInt(); val b = h2.toInt() * 60 + m2.toInt(); val t = now.hour * 60 + now.minute
                if (if (a <= b) t in a until b else t >= a || t < b) return number(v)
            }
            return base
        }

        private fun number(s: String): Int? = when {
            s == "none" -> NONE
            s.endsWith("mph") -> s.removeSuffix("mph").trim().toIntOrNull()?.let { Math.round(it * 1.609344).toInt() }
            else -> s.toIntOrNull()?.takeIf { it in 5..140 }
        }
    }
}
