package app.plumen.car

import app.plumen.core.AppJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/** What is kept of one country, for the list of stored data. */
@Serializable
data class StoredCountry(val code: String, val date: String, val stations: Int, val bytes: Long, /** The name of its file at the source, when it is not the code. */ val file: String? = null)

/** A file on its way: how much of it is here (0–1), or that the last try [failed] and the old one stays in use. */
data class ChargerLoad(val part: Float = 0f, val failed: Boolean = false)

/** The list of all files: per country its date, number of stations and the squares of half a degree with stations in them. */
@Serializable
internal data class ChargerIndex(val version: Int, val countries: Map<String, Entry>) {
    @Serializable
    data class Entry(val date: String, val stations: Int, val cells: List<String>, /** Date of the file about what is near the fast stations. */ val near: String? = null,
        /** The name of the file at the source, when it is not the code of the country. */ val file: String? = null,
        /** A file that also has the stations of an official register, instead of this one; older versions of the app do not know it. */ val more: Entry? = null) {
        val squares by lazy { cells.toHashSet() }
    }
}

/**
 * The charging stations of whole countries, kept on the phone (tools/chargers.py makes the files from
 * OpenStreetMap once a week, for Germany and the Netherlands also from the official registers). Which country a place is in follows from the squares with stations in the
 * list, so nobody has to be asked, and near a border the neighbour comes along. Stored stations are used
 * at once, whatever their age; a newer file is fetched in the background, only for countries in use.
 */
class ChargerFiles(
    private val dir: File,
    private val background: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis,
    /** The version of the app: after an update the list is asked for at once, it may have files the old version did not know. */
    private val app: Int = 0,
    /** Contents of a file at the source, telling how much of it (0–1) is here; throws when there is no answer. */
    private val fetch: suspend (String, (Float) -> Unit) -> ByteArray,
) {
    private val lock = Mutex()
    @Volatile private var index: ChargerIndex? = null
    private val _loads = MutableStateFlow<Map<String, ChargerLoad>>(emptyMap())
    /** By country: files on their way, and those that could not be renewed. */
    val loads: StateFlow<Map<String, ChargerLoad>> = _loads.asStateFlow()

    private fun file(cc: String) = File(dir, "$cc.tsv.gz")
    private fun about(cc: String) = File(dir, "$cc.json")
    /** What is near the fast stations: the date is part of the name. */
    private fun nearFiles(cc: String) = dir.listFiles { f -> f.name.startsWith("$cc.near.") }.orEmpty()
    private fun deleted(cc: String) = File(dir, "$cc.deleted")
    /** The version of the app the list was asked for with. */
    private val askedBy = File(dir, "index.app")
    /** Not asked for since the app was updated or a country was deleted: then nobody has to wait a day. */
    private fun stale() = runCatching { askedBy.readText().toInt() }.getOrNull() != app

    /** The countries on the phone. */
    fun stored(): List<StoredCountry> = dir.listFiles { f -> f.name.endsWith(".tsv.gz") }.orEmpty()
        .mapNotNull { f -> about(f.name.substringBefore('.')).let { a -> runCatching { AppJson.decodeFromString(StoredCountry.serializer(), a.readText()) }.getOrNull() } }
        .map { c -> c.copy(bytes = c.bytes + nearFiles(c.code).sumOf { it.length() }) }.sortedBy { it.code }

    /** Removes the stations of one country, nothing else. They come back when a search needs them, not by themselves. */
    suspend fun delete(cc: String) = lock.withLock {
        withContext(Dispatchers.IO) { file(cc).delete(); about(cc).delete(); nearFiles(cc).forEach { it.delete() }; deleted(cc).createNewFile(); askedBy.delete() }
        triedAt = 0L
        _loads.update { it - cc }
    }

    /**
     * All stations within [radiusKm] of one of [points], with the distance to the first point.
     * [fast]: only CCS or at least 50 kW, for a route.
     * Null when this is no country with a file, or its file cannot be had: then a server has to be asked.
     */
    internal suspend fun within(points: List<Pair<Double, Double>>, radiusKm: Double, fast: Boolean = false): List<Charger>? = withContext(Dispatchers.IO) {
        val old = list() ?: return@withContext null
        // Shown with the new files right away, unless that takes too long.
        if (stale()) background.launch { refresh(countries(old, points, radiusKm)) }.let { withTimeoutOrNull(WAIT_MS) { it.join() } }
        val list = index ?: old
        // A stretch without any country with a file: "none" would be wrong there.
        if (points.size > 1 && points.any { (la, lo) -> countries(list, listOf(la to lo), 0.0, 1).isEmpty() }) return@withContext null
        val countries = countries(list, points, radiusKm).ifEmpty { return@withContext null }
        for (cc in countries) if (!file(cc).exists()) try { load(cc) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            // Around the car, what is on the phone is better than nothing; a route needs every country.
            if (fast || countries.none { file(it).exists() }) return@withContext null
        }
        background.launch { refresh(countries) }
        val found = mutableListOf<Charger>()
        for (cc in countries.filter { file(it).exists() }) try { found += withNear(cc, read(file(cc).readBytes(), points, radiusKm, fast)) } catch (_: IOException) {
            // Damaged: away with it, the next search loads it again.
            file(cc).delete()
            return@withContext null
        }
        found
    }

    /** The fast stations within [radiusKm] of one of [points] in the countries on the phone; loads nothing. */
    internal suspend fun onPhone(points: List<Pair<Double, Double>>, radiusKm: Double): List<Charger> = withContext(Dispatchers.IO) {
        if (points.isEmpty()) return@withContext emptyList()
        val list = index ?: runCatching { decode(File(dir, INDEX).readBytes()) }.getOrNull() ?: return@withContext emptyList()
        countries(list, points, radiusKm).filter { file(it).exists() }.flatMap { cc ->
            runCatching { read(file(cc).readBytes(), points, radiusKm, fast = true) }.getOrDefault(emptyList())
        }
    }

    private fun withNear(cc: String, found: List<Charger>): List<Charger> {
        val f = nearFiles(cc).maxByOrNull { it.name } ?: return found
        if (found.isEmpty()) return found
        val near = HashMap<Pair<Int, Int>, Int>()
        // Damaged: away with it, the stations are complete without it.
        try {
            lines(f.readBytes()) { l -> l.split('\t').map { it.toIntOrNull() }.let { n -> if (n.size == 3 && null !in n) near[n[0]!! to n[1]!!] = n[2]!! } }
        } catch (_: IOException) { f.delete() }
        return found.map { c -> near[(c.lat * 1e5).roundToInt() to (c.lon * 1e5).roundToInt()]?.let { c.copy(near = it) } ?: c }
    }

    /** What is near the stations of a country on the phone. Without it only the symbols are missing: no reason to fail. */
    private suspend fun loadNear(cc: String) = lock.withLock { fetchNear(cc) }

    private suspend fun fetchNear(cc: String) {
        val entry = index?.countries?.get(cc) ?: return
        val date = entry.near ?: return
        val f = File(dir, "$cc.near.$date${entry.file?.let { "-$it" }.orEmpty()}")
        if (f.exists() || !file(cc).exists() || now() - (nearTried[cc] ?: 0) < HOUR_MS) return
        nearTried[cc] = now()
        try {
            val b = fetch("${entry.file ?: cc}.near.tsv.gz") {}
            lines(b) {}
            val before = nearFiles(cc)
            put(f, b)
            before.forEach { it.delete() }
        } catch (_: IOException) {}
    }

    /** Has the country around the car ready before anybody looks at the map; one that was deleted stays away. */
    suspend fun keep(lat: Double, lon: Double) = withContext(Dispatchers.IO) {
        val list = list() ?: return@withContext
        // Where nobody has put up a station for miles, the country follows from the squares further out.
        val countries = (0..2).firstNotNullOfOrNull { wider -> countries(list, listOf(lat to lon), NEAR_KM, wider).ifEmpty { null } }.orEmpty()
        for (cc in countries) if (!file(cc).exists() && !deleted(cc).exists()) runCatching { load(cc) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        refresh(countries)
    }

    /**
     * The country a place is in, as far as the phone knows: near a border, where a square has stations
     * of several countries, the one with the nearest stored station. Asks nobody.
     */
    suspend fun countryAt(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        val list = index ?: runCatching { decode(File(dir, INDEX).readBytes()) }.getOrNull() ?: return@withContext null
        val here = (0..2).firstNotNullOfOrNull { wider -> countries(list, listOf(lat to lon), 0.0, wider).ifEmpty { null } } ?: return@withContext null
        here.singleOrNull() ?: here.filter { file(it).exists() }.mapNotNull { cc ->
            runCatching { read(file(cc).readBytes(), listOf(lat to lon), NEAR_KM, false) }.getOrNull()?.minOfOrNull { it.distanceKm }?.let { cc to it }
        }.minByOrNull { it.second }?.first
    }

    /** Countries with stations in the squares around the points, and [wider] squares further out. */
    private fun countries(list: ChargerIndex, points: List<Pair<Double, Double>>, radiusKm: Double, wider: Int = 0): List<String> {
        val squares = points.flatMapTo(HashSet()) { (la, lo) -> squares(la, lo, radiusKm, wider) }
        return list.countries.filter { (_, e) -> squares.any { it in e.squares } }.keys.sorted()
    }

    private suspend fun list(): ChargerIndex? = index ?: lock.withLock {
        index ?: (runCatching { decode(File(dir, INDEX).readBytes()) }.getOrNull() ?: try { loadIndex() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }).also { index = it }
    }

    private fun decode(b: ByteArray) = AppJson.decodeFromString(ChargerIndex.serializer(), b.decodeToString()).also { require(it.version == VERSION && it.countries.isNotEmpty()) }
        .let { list -> list.copy(countries = list.countries.mapValues { (_, e) -> e.more ?: e }) }

    private suspend fun loadIndex(): ChargerIndex {
        val b = fetch(INDEX) {}
        return decode(b).also { put(File(dir, INDEX), b); put(askedBy, app.toString().toByteArray()) }
    }

    private suspend fun load(cc: String) = lock.withLock {
        val entry = index?.countries?.get(cc) ?: throw IOException("no file for $cc")
        val was = runCatching { AppJson.decodeFromString(StoredCountry.serializer(), about(cc).readText()) }.getOrNull()
        if (file(cc).exists() && was != null && was.date >= entry.date && was.file == entry.file) return@withLock
        if (now() - (incomplete[cc] ?: 0) < HOUR_MS) throw IOException("$cc was incomplete")
        _loads.update { it + (cc to ChargerLoad()) }
        var done = false
        try {
            store(cc, entry, fetch("${entry.file ?: cc}.tsv.gz") { part -> _loads.update { it + (cc to ChargerLoad(part)) } })
            fetchNear(cc)
            done = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            done = true
            throw e
        } finally {
            _loads.update { if (done || !file(cc).exists()) it - cc else it + (cc to ChargerLoad(failed = true)) }
        }
    }

    private fun store(cc: String, entry: ChargerIndex.Entry, b: ByteArray) {
        // Complete and readable before it takes the place of the old one.
        var n = 0
        lines(b) { if (parse(it) != null) n++ }
        if (n == 0 || n < entry.stations * 0.8) {
            incomplete[cc] = now()
            throw IOException("$cc: $n of ${entry.stations} stations")
        }
        put(file(cc), b)
        put(about(cc), AppJson.encodeToString(StoredCountry.serializer(), StoredCountry(cc, entry.date, n, b.size.toLong(), entry.file)).toByteArray())
        deleted(cc).delete()
    }

    /** When a country's file was incomplete: it is not loaded again and again. */
    private val incomplete = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val nearTried = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var triedAt = 0L

    /** The list at most once a day, and of the files only newer ones for [countries] on the phone; without an answer the old file stays. */
    private suspend fun refresh(countries: List<String>) {
        runCatching {
            lock.withLock {
                val t = now()
                // Every day: a file with a mistake in it is replaced soon.
                val stale = stale()
                if (!stale && t - File(dir, INDEX).lastModified() < DAY_MS || t - triedAt < (if (stale) MINUTE_MS else HOUR_MS)) return@withLock
                triedAt = t
                index = loadIndex()
                File(dir, INDEX).setLastModified(t)
            }
            for (cc in countries) if (file(cc).exists()) { load(cc); loadNear(cc) }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun put(f: File, b: ByteArray) {
        dir.mkdirs()
        val part = File(dir, f.name + ".part")
        part.writeBytes(b)
        if (!part.renameTo(f)) { part.delete(); throw IOException("could not store ${f.name}") }
    }

    internal companion object {
        const val INDEX = "index.json"
        const val VERSION = 1
        const val SOURCE = "https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/chargers/"
        const val DAY_MS = 86_400_000L
        const val HOUR_MS = 3_600_000L
        const val MINUTE_MS = 60_000L
        /** So long a search waits for a new list and new files. */
        const val WAIT_MS = 10_000L
        const val NEAR_KM = 25.0
        /** Limits for what comes from outside: a file, and what it unpacks to. */
        const val MAX_FILE = 8L * 1024 * 1024
        const val MAX_TEXT = 64L * 1024 * 1024
        private const val CELL = 2
        private const val KM_PER_DEGREE = 111.2

        /** The app's own: files from the project's page on GitHub. */
        fun open(dir: File) = ChargerFiles(dir, app = app.plumen.BuildConfig.VERSION_CODE) { name, onPart ->
            withContext(Dispatchers.IO) {
                app.plumen.api.Http.client.newCall(okhttp3.Request.Builder().url(SOURCE + name).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val body = r.body ?: throw IOException("no body")
                    val all = body.contentLength()
                    val s = body.source()
                    val out = okio.Buffer()
                    while (s.read(out, 16_384) != -1L) {
                        if (out.size > MAX_FILE) throw IOException("too large")
                        if (all > 0) onPart((out.size.toFloat() / all).coerceAtMost(1f))
                    }
                    out.readByteArray()
                }
            }
        }

        private fun squares(lat: Double, lon: Double, radiusKm: Double, wider: Int): List<String> {
            val dLat = radiusKm / KM_PER_DEGREE
            val dLon = dLat / cos(Math.toRadians(lat)).coerceAtLeast(0.1)
            fun cell(v: Double) = floor(v * CELL).toInt()
            return (cell(lat - dLat) - wider..cell(lat + dLat) + wider).flatMap { y -> (cell(lon - dLon) - wider..cell(lon + dLon) + wider).map { x -> "$y,$x" } }
        }

        private fun lines(gz: ByteArray, each: (String) -> Unit) {
            var read = 0L
            GZIPInputStream(gz.inputStream()).bufferedReader().useLines { all ->
                for (l in all) { read += l.length; if (read > MAX_TEXT) throw IOException("too large"); each(l) }
            }
        }

        /** One line of a file; null when it is damaged. */
        internal fun parse(line: String): Charger? {
            val f = line.split('\t')
            if (f.size != 7) return null
            val lat = (f[0].toIntOrNull() ?: return null) / 1e5
            val lon = (f[1].toIntOrNull() ?: return null) / 1e5
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            val plugs = f[4].toIntOrNull() ?: 0
            val kw = Chargers.power(f[3].toDoubleOrNull(), f[5])
            return Charger(
                f[5], lat, lon, 0.0, Chargers.count(f[2].toIntOrNull(), kw), kw,
                ccs = plugs and 1 != 0, type2 = plugs and 2 != 0, operator = (f[5] + " " + f[6]).trim(),
            )
        }

        internal fun read(gz: ByteArray, points: List<Pair<Double, Double>>, radiusKm: Double, fast: Boolean): List<Charger> {
            val dLat = radiusKm / KM_PER_DEGREE * 1.01
            val from = ((points.minOf { it.first } - dLat) * 1e5).toInt()
            val to = ((points.maxOf { it.first } + dLat) * 1e5).toInt()
            // By latitude, so that a station is only compared with the points around it: a long route has many.
            fun band(lat: Double) = floor(lat / dLat).toInt()
            val bands = points.groupBy { band(it.first) }
            val out = mutableListOf<Charger>()
            lines(gz) { l ->
                // The latitude first: most lines are out of it at once.
                val lat = l.substringBefore('\t').toIntOrNull() ?: return@lines
                if (lat < from || lat > to) return@lines
                val c = parse(l) ?: return@lines
                if (fast && !c.ccs && (c.maxKw ?: 0.0) < 50) return@lines
                val here = band(c.lat)
                if ((here - 1..here + 1).any { b -> bands[b].orEmpty().any { (la, lo) -> abs(la - c.lat) <= dLat && Chargers.distanceKm(la, lo, c.lat, c.lon) <= radiusKm } })
                    out += c.copy(distanceKm = Chargers.distanceKm(points[0].first, points[0].second, c.lat, c.lon))
            }
            return out
        }
    }
}
