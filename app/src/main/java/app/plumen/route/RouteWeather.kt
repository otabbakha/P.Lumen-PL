package app.plumen.route

import app.plumen.car.Chargers
import app.plumen.core.AppJson
import app.plumen.db.Trip
import app.plumen.domain.Stats
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** Weather on one part of the route when the car gets there; wind in m/s, [windFrom] in degrees (0 = from the north). */
data class Air(val tempC: Double, val wind: Double, val windFrom: Double)

/** Height (m) at a distance from the start. */
data class HeightAt(val km: Double, val m: Double)

/** Heights and weather along a route; [air] covers equal parts of it, in order. */
data class RouteConditions(val heights: List<HeightAt>, val air: List<Air>)

/** What changes the energy for the whole route (kWh, more is plus), [base] without it. */
@kotlinx.serialization.Serializable
data class Influence(val base: Double, val temperature: Double, val height: Double, val wind: Double, val tempC: Double) {
    val extra: Double get() = temperature + height + wind

    enum class Reason { HEADWIND, TAILWIND, UPHILL, DOWNHILL, TEMPERATURE }

    /** The one or two things that matter most in the direction of the sum. */
    val reasons: List<Reason> get() = listOf(
        wind to (if (wind > 0) Reason.HEADWIND else Reason.TAILWIND),
        height to (if (height > 0) Reason.UPHILL else Reason.DOWNHILL),
        temperature to Reason.TEMPERATURE,
    ).filter { it.first * extra > 0 }.sortedByDescending { abs(it.first) }.let { all ->
        all.filterIndexed { i, r -> i == 0 || abs(r.first) >= abs(extra) / 4 }.take(2).map { it.second }
    }
}

/**
 * Hills, wind and temperature for the route planner. The own consumption stays the base; these only add to it or
 * take from it. All numbers here are starting values for an electric car of about 1,650 kg, not measured ones.
 */
object RouteWeather {
    /** Below this, a route has no points far enough from its start and destination. */
    const val MIN_KM = 5.0
    private const val MAX_HEIGHTS = 100
    private const val MAX_AIR = 20
    private const val AIR_KM = 30.0
    /** No point that is sent lies closer to the start or destination. */
    private const val KEEP_AWAY_KM = 1.0
    private const val WAIT_MS = 4000L

    /** kWh per metre up, and what comes back per metre down. */
    private const val UP = 0.005
    private const val DOWN = 0.003
    /** Smaller steps are noise, bridges or tunnels. */
    private const val STEP_M = 10.0
    /** This much up and down per km is already in the own consumption. */
    private const val USUAL_CLIMB = 5.0

    /** The forecast is for 10 m above the ground; at the car it is less. */
    private const val WIND_AT_CAR = 0.6
    /** Half the air density times drag area of the car (kg/m), and what gets lost between battery and wheel. */
    private const val DRAG = 0.5 * 1.2 * 0.72
    private const val DRIVE = 0.85

    /** Limits as a share of the base: downwards for everything together, upwards for temperature and wind. */
    private const val LESS = -0.15
    private const val MORE = 0.40

    /** [check]: how long a trip must be, and how many go into a report. */
    private const val CHECK_KM = 30.0
    private const val CHECK_TRIPS = 60

    // ---------- calculation ----------

    /** Energy along [road] with [c], and what it is made of. [per100] is the own consumption now, [useAt] the one at another temperature. */
    fun energy(road: Road, per100: Double, c: RouteConditions, useAt: (Double) -> Double?): Pair<RouteEnergy, Influence> {
        val km = road.km
        val base = km * per100 / 100
        val part = km / c.air.size
        val speed = (km / (road.minutes / 60).coerceAtLeast(0.01) / 3.6).coerceIn(8.0, 36.0)
        val temp = c.air.map { a -> ((useAt(a.tempC) ?: per100) - per100) / 100 * part }
        val wind = c.air.mapIndexed { i, a -> windKwhPerKm(road, i * part, (i + 1) * part, speed, a) * part }
        val weather = temp.sum() + wind.sum()
        val fit = if (weather > base * MORE) base * MORE / weather else 1.0
        val hills = hills(c.heights, km)
        // Downhill all the way is worth something, but never so much that the reserve depends on it. Only what is
        // saved shrinks: a climb before it still costs all it costs.
        val parts = (temp + wind).map { it * fit } + hills.map { it.second }
        val more = parts.filter { it > 0 }.sum(); val less = parts.filter { it < 0 }.sum()
        val ease = if (more + less < base * LESS) (base * LESS - more) / less else 1.0
        fun eased(v: Double) = if (v < 0) v * ease else v
        val warm = temp.map { eased(it * fit) }; val blown = wind.map { eased(it * fit) }
        val steps = hills.map { (at, v) -> at to eased(v) }
        val cuts = (hills.map { it.first } + c.air.indices.map { (it + 1) * part } + km).filter { it in 0.0..km }.toSortedSet().toList()
        val marks = listOf(0.0) + cuts.filter { it > 0 }
        var done = 0.0
        val kwh = marks.mapIndexed { i, x ->
            if (i > 0) {
                val from = marks[i - 1]
                val a = ((from + x) / 2 / part).toInt().coerceIn(c.air.indices)
                done += (x - from) * (per100 / 100 + (warm[a] + blown[a]) / part) + steps.filter { it.first > from && it.first <= x }.sumOf { it.second }
            }
            done
        }
        val influence = Influence(base, warm.sum(), steps.sumOf { it.second }, blown.sum(), c.air.map { it.tempC }.average())
        return RouteEnergy(marks.toDoubleArray(), kwh.toDoubleArray()) to influence
    }

    /** Extra kWh for each real step up or down (at its distance), without the ups and downs of an ordinary road. */
    private fun hills(heights: List<HeightAt>, km: Double): List<Pair<Double, Double>> {
        if (heights.size < 2) return emptyList()
        var ref = heights.first().m
        val steps = heights.drop(1).mapNotNull { h ->
            val d = h.m - ref
            if (abs(d) < STEP_M) null else { ref = h.m; h.km to d }
        }
        val up = steps.sumOf { it.second.coerceAtLeast(0.0) }
        val between = up - (ref - heights.first().m).coerceAtLeast(0.0)
        val usual = minOf(between, USUAL_CLIMB * km) * (UP - DOWN)
        // The ordinary part is taken out again where the road climbs.
        return steps.map { (at, d) -> at to if (d > 0) d * UP - (if (up > 0) usual * d / up else 0.0) else d * DOWN }
    }

    private fun windKwhPerKm(road: Road, from: Double, to: Double, speed: Double, a: Air): Double {
        val scale = scale(road)
        var len = 0.0; var along = 0.0
        road.points.zipWithNext { p, q ->
            val mid = (p.km + q.km) / 2 * scale
            val d = q.km - p.km
            if (d > 0 && mid >= from && mid < to) { len += d; along += d * cos(Math.toRadians(a.windFrom - bearing(p, q))) }
        }
        if (len == 0.0) return 0.0
        val head = a.wind * WIND_AT_CAR * along / len
        val rel = speed + head
        return DRAG * (rel * abs(rel) - speed * speed) / DRIVE * 1000 / 3.6e6
    }

    private fun bearing(p: RoutePoint, q: RoutePoint): Double {
        val a = Math.toRadians(p.lat); val b = Math.toRadians(q.lat); val d = Math.toRadians(q.lon - p.lon)
        return Math.toDegrees(atan2(sin(d) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(d)))
    }

    /** The router's own length and the one measured along its points differ a little. */
    private fun scale(road: Road): Double = road.points.last().km.let { if (it > 0) road.km / it else 1.0 }

    /**
     * For problem reports: what [Stats.consumptionAt] knew before each longer trip at its temperature, without and with
     * the height between its two ends, beside what the car measured. No dates, no clock times and no places; newest first.
     */
    fun check(trips: List<Trip>): List<String> {
        val measured = trips.filter(Stats::measured)
        return measured.filter { it.distanceKm >= CHECK_KM }.sortedByDescending { it.startTs }.take(CHECK_TRIPS).map { t ->
            val known = Stats.consumptionFrom(measured, t.temp, t.startTs)
            val flat = known?.let { (use, _) -> use * t.distanceKm / 100 }
            val hill = t.altDiff?.let { it * if (it > 0) UP else DOWN }
            fun n(v: Double?, digits: Int) = v?.let { String.format(Locale.ROOT, "%.${digits}f", it) } ?: "–"
            "${n(t.distanceKm, 1)} km · ${n((t.endTs - t.startTs) / 60.0, 0)} min · ${n(t.avgSpeed, 0)} km/h · ${n(t.temp, 0)} °C · ${n(t.altDiff, 0)} m · measured ${n(t.kwh, 2)} kWh · expected ${n(flat, 2)} kWh, with height ${n(if (flat != null && hill != null) flat + hill else null, 2)} kWh · from ${n(known?.second, 0)} km of earlier trips"
        }
    }

    // ---------- points that are sent ----------

    private fun away(road: Road, p: RoutePoint): Boolean = listOf(road.points.first(), road.points.last())
        .all { Chargers.distanceKm(it.lat, it.lon, p.lat, p.lon) >= KEEP_AWAY_KM }

    /** At most 100 points for the heights, evenly along the road. */
    internal fun heightPoints(road: Road): List<RoutePoint> {
        val all = road.points.filter { away(road, it) }
        if (all.size < 2) return emptyList()
        val step = maxOf((all.last().km - all.first().km) / (MAX_HEIGHTS - 2), 0.3)
        return Routing.sample(all, step).take(MAX_HEIGHTS)
    }

    /** At most 20 points for the weather, each for an equal part of the road: the allowed one nearest to its middle. */
    internal fun airPoints(road: Road): List<RoutePoint> {
        val all = road.points.filter { away(road, it) }
        if (all.isEmpty()) return emptyList()
        val n = ceil(road.km / AIR_KM).toInt().coerceIn(1, MAX_AIR)
        val total = road.points.last().km
        return (0 until n).map { i -> val mid = total * (i + 0.5) / n; all.minBy { abs(it.km - mid) } }
    }

    internal fun heightUrl(points: List<RoutePoint>): String =
        "https://api.open-meteo.com/v1/elevation?latitude=" + points.joinToString(",") { round(it.lat, 3) } + "&longitude=" + points.joinToString(",") { round(it.lon, 3) }

    internal fun airUrl(points: List<RoutePoint>): String =
        "https://api.open-meteo.com/v1/forecast?latitude=" + points.joinToString(",") { round(it.lat, 2) } + "&longitude=" + points.joinToString(",") { round(it.lon, 2) } +
            "&hourly=temperature_2m,wind_speed_10m,wind_direction_10m&wind_speed_unit=ms&timeformat=unixtime&timezone=GMT&forecast_days=3"

    private fun round(v: Double, digits: Int) = String.format(Locale.ROOT, "%.${digits}f", v)

    // ---------- answers ----------

    internal fun parseHeights(json: String, points: List<RoutePoint>, scale: Double): List<HeightAt>? {
        val list = (AppJson.parseToJsonElement(json) as? JsonObject)?.get("elevation") as? JsonArray ?: return null
        val m = list.map { (it as? JsonPrimitive)?.doubleOrNull?.takeIf { v -> v.isFinite() } ?: return null }
        return if (m.size == points.size) points.mapIndexed { i, p -> HeightAt(p.km * scale, m[i]) } else null
    }

    /** For each place the hour nearest to [at] (seconds). One place comes as an object, several as a list. */
    internal fun parseAir(json: String, at: List<Long>): List<Air>? {
        val root = AppJson.parseToJsonElement(json)
        val places: List<JsonElement> = if (root is JsonArray) root else listOf(root)
        if (places.size != at.size) return null
        return places.mapIndexed { i, e ->
            val h = (e as? JsonObject)?.get("hourly") as? JsonObject ?: return null
            val times = (h["time"] as? JsonArray)?.map { (it as? JsonPrimitive)?.longOrNull ?: return null } ?: return null
            val n = times.indices.minByOrNull { abs(times[it] - at[i]) } ?: return null
            if (abs(times[n] - at[i]) > 3600) return null
            fun v(k: String) = ((h[k] as? JsonArray)?.getOrNull(n) as? JsonPrimitive)?.doubleOrNull
            Air(v("temperature_2m") ?: return null, v("wind_speed_10m") ?: return null, v("wind_direction_10m") ?: return null)
        }
    }

    /** Asks Open-Meteo twice at the same time; null when it doesn't answer completely within a few seconds. */
    suspend fun load(http: OkHttpClient, road: Road, now: Long): RouteConditions? {
        val heights = heightPoints(road); val air = airPoints(road)
        if (heights.size < 2 || air.isEmpty()) return null
        val total = road.points.last().km
        val at = air.indices.map { now + ((it + 0.5) / air.size * road.minutes * 60).toLong() }
        return try {
            withTimeoutOrNull(WAIT_MS) {
                coroutineScope {
                    val h = async { http.text(heightUrl(heights)) }
                    val a = async { http.text(airUrl(air)) }
                    val hs = parseHeights(h.await(), heights, if (total > 0) road.km / total else 1.0)
                    val aa = parseAir(a.await(), at)
                    if (hs == null || aa == null) null else RouteConditions(hs, aa)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }

    private suspend fun OkHttpClient.text(url: String): String = suspendCancellableCoroutine { c ->
        val call = newCall(Request.Builder().url(url).header("Accept", "application/json").build())
        c.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (c.isActive) c.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                val r = runCatching { response.use { if (!it.isSuccessful) throw IOException("http ${it.code}"); it.body?.string().orEmpty() } }
                if (c.isActive) r.fold({ c.resume(it) }, { c.resumeWithException(it) })
            }
        })
    }
}
