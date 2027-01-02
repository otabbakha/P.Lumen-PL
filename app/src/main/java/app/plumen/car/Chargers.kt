package app.plumen.car

import app.plumen.route.RoutePoint
import app.plumen.route.Routing
import app.plumen.core.AppJson
import app.plumen.data.PlugFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A public charging station from OpenStreetMap or an official register. */
@kotlinx.serialization.Serializable
data class Charger(
    /** Empty when nobody has entered one; shown with [app.plumen.ui.label]. */
    val name: String,
    val lat: Double,
    val lon: Double,
    val distanceKm: Double,
    val points: Int?,
    val maxKw: Double?,
    val ccs: Boolean,
    val type2: Boolean,
    /** Operator, network and brand names as tagged in OpenStreetMap. */
    val operator: String = "",
    val preferred: Boolean = false,
    /** What OpenStreetMap knows within 200 m, see [nearby]; only known for fast chargers. */
    val near: Int = 0,
    /** Weaker charge points of the same operator in the same spot, see [Chargers.spots]; [points] and [maxKw] do not count them. */
    val slower: Slower? = null,
) {
    fun nearby(): List<Nearby> = Nearby.entries.filter { near shr it.ordinal and 1 == 1 }
}

/** Charge points with less power beside those of a [Charger]; [points] is null when nobody has entered how many. */
@kotlinx.serialization.Serializable
data class Slower(val points: Int?, val kw: Double)

/** What there can be near a station, in the order of the bits in the files (tools/chargers.py). */
enum class Nearby { TOILETS, FOOD, CAFE, SHOP, SEATING, PLAYGROUND }

/** The stations of the last successful search, kept on the phone: shown at once, and when no server answers. */
@kotlinx.serialization.Serializable
data class SavedChargers(val lat: Double, val lon: Double, val at: Long, val list: List<Charger>) {
    /** For another position close by: distances and preferred networks anew. Null when too far away or too old. */
    fun near(lat: Double, lon: Double, preferred: Set<String>, now: Long): List<Charger>? {
        if (now - at > KEEP_SEC || Chargers.distanceKm(this.lat, this.lon, lat, lon) > MAX_KM) return null
        return list.map { it.copy(distanceKm = Chargers.distanceKm(lat, lon, it.lat, it.lon), preferred = Chargers.matches(it.operator, preferred)) }
            .sortedWith(compareBy({ !it.preferred }, { it.distanceKm }))
    }

    companion object {
        const val KEEP_SEC = 30 * 86400L
        const val MAX_KM = 5.0
        const val KEY = "raw:chargers"
    }
}

/**
 * Charging stations near a place, from OpenStreetMap: out of the [files] on the phone, and in countries
 * without one from the Overpass API (free, no key).
 */
class Chargers(private val http: OkHttpClient, private val files: ChargerFiles) {

    /**
     * Nearest stations; those of a [preferred] network come first (still nearest first among them).
     * [minKw] > 0 keeps only stations known to deliver at least that power; [plug] keeps only
     * stations with that socket. The circle grows until it holds [enough]. Where slow stations stand at
     * every corner, all fast ones within [radiusKm] come along [withFast], beyond the [limit].
     */
    suspend fun near(
        lat: Double, lon: Double, preferred: Set<String> = emptySet(), radiusKm: Int = 25, limit: Int = 6,
        minKw: Int = 0, plug: PlugFilter = PlugFilter.ANY, enough: Int = limit, withFast: Boolean = false,
    ): List<Charger> = withContext(Dispatchers.IO) {
        // Small circle first, wider only if it holds too few: no output limit is needed, so the
        // nearest station is never cut off in a city. nwr + center: also parks mapped as areas.
        // Errors throw, so "none found" is never a server problem.
        val stored = files.within(listOf(lat to lon), radiusKm.toDouble())
        var found = emptyList<Charger>()
        for (r in listOf(2, 8, radiusKm).filter { it <= radiusKm }.distinct()) {
            val all = stored?.filter { it.distanceKm <= r }
                ?: parse(query("[out:json][timeout:25];nwr(around:${r * 1000},$lat,$lon)[\"amenity\"=\"charging_station\"];out center;"), lat, lon)
            found = spots(filter(all, minKw, plug))
            if (found.size >= enough) break
        }
        val order = compareBy<Charger>({ !it.preferred }, { it.distanceKm })
        val nearest = found.map { it.copy(preferred = matches(it.operator, preferred)) }.sortedWith(order).take(limit)
        if (!withFast || stored == null) return@withContext nearest
        val fast = spots(filter(stored, minKw, plug)).filter { it.ccs || (it.maxKw ?: 0.0) >= 50 }.map { it.copy(preferred = matches(it.operator, preferred)) }
        (nearest + fast).distinct().sortedWith(order)
    }

    /**
     * Fast chargers (CCS or at least 50 kW) within [radiusM] of a [road]. One Overpass query along
     * the whole line, unless the stations are on the phone.
     */
    suspend fun alongRoute(road: List<RoutePoint>, radiusM: Int = NEXT_TO_ROAD_M): List<Charger> = withContext(Dispatchers.IO) {
        if (road.isEmpty()) return@withContext emptyList()
        fun every(km: Double) = Routing.sample(road, km).map { it.lat to it.lon }
        // The distance is measured to points on the road: the further apart they are, the more is missed at the edge.
        files.within(every(1.0), radiusM / 1000.0, fast = true)?.let { return@withContext it }
        // A server gets fewer of them, that is enough to leave no gap along the road.
        val points = every(3.0)
        val line = points.joinToString(",") { (la, lo) -> String.format(java.util.Locale.US, "%.5f,%.5f", la, lo) }
        // Filtered on the server (CCS socket, or an output of 50 kW or more) so the limit is not
        // spent on slow chargers; nwr + center also finds charging parks mapped as areas.
        val around = "(around:$radiusM,$line)[\"amenity\"=\"charging_station\"]"
        val q = "[out:json][timeout:60];(" +
            "nwr$around[~\"^socket:type2_combo\"~\".\"];" +
            "nwr$around[~\"output\"~\"^([5-9][0-9]|[1-9][0-9][0-9])([.,][0-9]+)? ?kW\",i];" +
            ");out center 3000;"
        val first = points.first()
        parse(query(q, 30), first.first, first.second).filter { it.ccs || (it.maxKw ?: 0.0) >= 50 }
    }

    /**
     * Runs an Overpass query on the first server, and on the other one when it is busy. A busy
     * server answers 429/504, or 200 with a "remark" about a timeout and no results: both count
     * as errors, never as "no chargers".
     */
    internal fun query(q: String, seconds: Long = 15): String {
        // A limit per server, so a dead one does not hold up the next. A long route takes longer to search than a circle.
        val perServer = http.newBuilder().callTimeout(seconds, java.util.concurrent.TimeUnit.SECONDS).readTimeout(seconds, java.util.concurrent.TimeUnit.SECONDS).build()
        var last: Exception? = null
        for (url in order(System.currentTimeMillis())) {
            try {
                val req = Request.Builder().url(url).post(okhttp3.FormBody.Builder().add("data", q).build()).header("User-Agent", UA).build()
                val body = perServer.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("Overpass HTTP ${r.code}")
                    r.body?.string().orEmpty()
                }
                val o = AppJson.parseToJsonElement(body) as? JsonObject ?: throw java.io.IOException("Overpass: no JSON")
                val remark = (o["remark"] as? JsonPrimitive)?.contentOrNull
                if (remark != null && (o["elements"] as? JsonArray).isNullOrEmpty()) throw java.io.IOException("Overpass: $remark")
                failedAt.remove(url)
                return body
            } catch (e: Exception) {
                last = e
                failedAt[url] = System.currentTimeMillis()
            }
        }
        throw last ?: java.io.IOException("Overpass failed")
    }

    companion object {
        /** So far from the road (m) a station still counts as next to it. */
        const val NEXT_TO_ROAD_M = 2500

        /** The public server that is open to apps first; the main server is meant for the mapping community, so only as a way out. */
        internal val SERVERS = listOf(
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass-api.de/api/interpreter",
        )
        /** The servers refuse apps that do not say who they are, so with the project page as contact. */
        private val UA get() = "P.Lumen/" + app.plumen.BuildConfig.VERSION_NAME + " (+https://github.com/otabbakha/P.Lumen-PL)"
        /** When a server last failed: for ten minutes the other one is asked first. */
        internal val failedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
        internal fun order(now: Long): List<String> = SERVERS.sortedBy { url -> failedAt[url]?.let { now - it < 600_000 } == true }

        /** Common networks in Germany and Europe, offered as "preferred" choices. */
        val NETWORKS = listOf(
            "EnBW", "Ionity", "Tesla", "Aral pulse", "EWE Go", "Fastned", "Allego", "Shell Recharge",
            "E.ON", "Mer", "Pfalzwerke", "TotalEnergies", "Electra", "Lidl", "Kaufland", "Stadtwerke",
        )

        fun filter(list: List<Charger>, minKw: Int, plug: PlugFilter): List<Charger> = list.filter { c ->
            (minKw <= 0 || (c.maxKw ?: 0.0) >= minKw) && when (plug) {
                PlugFilter.ANY -> true
                PlugFilter.CCS -> c.ccs
                PlugFilter.TYPE2 -> c.type2
            }
        }

        /** The words of a name in small letters; dots are dropped first, so "E.ON" is one word. */
        private fun words(s: String): List<String> =
            s.lowercase().replace(".", "").split(NO_LETTER).filter { it.isNotEmpty() }

        private val NO_LETTER = Regex("[^\\p{L}\\p{Nd}]+")

        /**
         * "Aral pulse" matches "Aral" and "aral pulse GmbH"; "E.ON" matches "E.ON Drive" and "E-ON", but not
         * "ChargeOne". A name has to begin where a word begins; words in a row count as one. Names of up to
         * three letters must be whole words, those from eight on may also stand inside one ("Filderstadtwerke").
         */
        fun matches(operator: String, preferred: Set<String>): Boolean {
            if (preferred.isEmpty()) return false
            val words = words(operator)
            if (words.isEmpty()) return false
            val all = words.joinToString("")
            // Where words begin, and with it where the one before ends.
            val edges = words.runningFold(0) { at, w -> at + w.length }.toSet()
            fun has(name: String): Boolean {
                if (name.isEmpty()) return false
                var at = all.indexOf(name)
                while (at >= 0) {
                    if (name.length >= 8 || at in edges && (name.length > 3 || at + name.length in edges)) return true
                    at = all.indexOf(name, at + 1)
                }
                return false
            }
            return preferred.any { p ->
                val name = words(p)
                has(name.joinToString("")) || name.size > 1 && name[0].length >= 4 && has(name[0])
            }
        }

        fun parse(json: String, lat: Double, lon: Double): List<Charger> {
            val els = (AppJson.parseToJsonElement(json) as? JsonObject)?.get("elements") as? JsonArray ?: return emptyList()
            return els.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                // Nodes carry lat/lon, ways and relations (charging parks) their centre.
                val at = o["center"] as? JsonObject ?: o
                val la = (at["lat"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val lo = (at["lon"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val t = (o["tags"] as? JsonObject)?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() } ?: emptyMap()
                val name = listOfNotNull(t["operator"] ?: t["network"] ?: t["brand"], t["name"]?.takeIf { n -> n != t["operator"] })
                    .joinToString(" · ")
                val kw = power(
                    t.filterKeys { it.endsWith(":output") || it == "charging_station:output" }.values
                        .mapNotNull { KW.find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
                        .maxOrNull(),
                    name,
                )
                val ccs = (t["socket:type2_combo"]?.toIntOrNull() ?: 0) > 0 || t["socket:type2_combo"] == "yes"
                val type2 = (t["socket:type2"]?.toIntOrNull() ?: 0) > 0 || t["socket:type2"] == "yes"
                val op = listOfNotNull(t["operator"], t["network"], t["brand"], t["name"]).joinToString(" ")
                Charger(name, la, lo, distanceKm(lat, lon, la, lo), count(t["capacity"]?.toIntOrNull(), kw), kw, ccs, type2, op)
            }
        }

        /** The power of a station: as entered ([kw]), or when that is missing out of its [name] ("Ladepark 8x300 kW"). */
        internal fun power(kw: Double?, name: String): Double? =
            kw ?: NAMED_KW.findAll(name).mapNotNull { it.groupValues[1].replace(',', '.').toDoubleOrNull() }.filter { it in 3.0..1000.0 }.maxOrNull()

        /** The number of charge points, unless something else was entered there, like the power. */
        internal fun count(points: Int?, kw: Double?): Int? = points?.takeIf { it in 1..MAX_POINTS && it.toDouble() != kw }

        private const val MAX_POINTS = 60
        private val NAMED_KW = Regex("(?<![\\d.,])(\\d{1,4}(?:[.,]\\d+)?)\\s*kW(?!h)", RegexOption.IGNORE_CASE)

        /** Entries of one operator this close together (km) are one place. */
        private const val SAME_PLACE_KM = 0.2

        /**
         * Many places are entered charger by charger: those of the same operator within 200 m become one, at the
         * position of the strongest, with all their charge points. Entries on different sides of the road
         * ([side]) stay apart, as on both sides of a motorway.
         */
        fun places(list: List<Charger>, side: (Charger) -> Int = { 0 }): List<Charger> {
            class Place(val first: Charger, val name: List<String>, val side: Lazy<Int>) { val all = mutableListOf(first) }
            val found = mutableListOf<Place>()
            for (c in list.sortedWith(compareByDescending<Charger> { it.maxKw ?: 0.0 }.thenByDescending { it.points ?: 0 })) {
                val name = operator(c.name)
                val at = lazy { side(c) }
                val place = if (name.isEmpty()) null else found.firstOrNull { p ->
                    kotlin.math.abs(p.first.lat - c.lat) < 0.002 && p.name.isNotEmpty() && sameStart(p.name, name) &&
                        distanceKm(p.first.lat, p.first.lon, c.lat, c.lon) <= SAME_PLACE_KM && p.side.value == at.value
                }
                if (place != null) place.all += c else found += Place(c, name, at)
            }
            return found.map { p ->
                if (p.all.size == 1) p.first
                // Where no number is entered there is at least one.
                else p.first.copy(
                    points = p.all.sumOf { it.points ?: 1 }, near = p.all.fold(0) { n, c -> n or c.near }, operator = p.all.map { it.operator }.distinct().joinToString(" "),
                    ccs = p.all.any { it.ccs }, type2 = p.all.any { it.type2 }, preferred = p.all.any { it.preferred },
                )
            }
        }

        /**
         * Entries of one operator in exactly the same spot are one station: an official register has its fast and its
         * slow charge points apart. The strongest are shown, the next ones are in [Charger.slower]. Filter first: what
         * is not wanted would be in it otherwise.
         */
        fun spots(list: List<Charger>): List<Charger> {
            val gone = HashSet<Int>()
            val one = HashMap<Int, Charger>()
            for (same in list.indices.groupBy { list[it].lat to list[it].lon }.values) {
                val left = same.sortedByDescending { list[it].maxKw ?: 0.0 }.toMutableList()
                while (left.size > 1) {
                    val first = left.removeAt(0)
                    // CCS of unknown power stays by itself: the power of the slow ones would look like its own.
                    val rest = left.filter { sameOperator(list[first].name, list[it].name) && (list[first].ccs || !list[it].ccs || list[it].maxKw != null) }
                    if (rest.isEmpty()) continue
                    left -= rest.toSet()
                    gone += rest
                    val all = (listOf(first) + rest).map { list[it] }
                    // Unknown as soon as one of them is: nothing is made up.
                    fun points(kw: Double?) = all.filter { it.maxKw == kw }.map { it.points }.let { n -> if (null in n) null else n.sumOf { it!! } }
                    val c = all[0]
                    one[first] = c.copy(
                        points = points(c.maxKw), slower = all.firstNotNullOfOrNull { it.maxKw?.takeIf { kw -> kw != c.maxKw } }?.let { Slower(points(it), it) },
                        ccs = all.any { it.ccs }, type2 = all.any { it.type2 }, near = all.fold(0) { n, x -> n or x.near },
                        operator = all.map { it.operator }.distinct().joinToString(" "),
                    )
                }
            }
            return list.indices.filter { it !in gone }.map { one[it] ?: list[it] }
        }

        /** Only the operator: the rest of a name may be different at every charger. */
        private fun operator(name: String) = words(name.substringBefore(" \u00B7 "))

        /** Whether two stations, given by their names, are of the same operator; false when nobody has entered one. */
        fun sameOperator(a: String, b: String): Boolean {
            val x = operator(a); val y = operator(b)
            return x.isNotEmpty() && y.isNotEmpty() && sameStart(x, y)
        }

        /** "EnBW" and "EnBW Energie Baden-W\u00FCrttemberg AG" are the same operator. */
        private fun sameStart(a: List<String>, b: List<String>) = minOf(a.size, b.size).let { n -> a.take(n) == b.take(n) }

        private val KW = Regex("""([\d.]+)\s*kW""", RegexOption.IGNORE_CASE)

        fun distanceKm(a1: Double, o1: Double, a2: Double, o2: Double): Double = app.plumen.domain.MyPlaces.distanceM(a1, o1, a2, o2) / 1000
    }
}
