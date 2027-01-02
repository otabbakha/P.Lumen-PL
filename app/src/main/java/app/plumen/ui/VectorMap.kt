package app.plumen.ui

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.RectF
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.plumen.api.Http
import app.plumen.domain.DayPlan
import app.plumen.core.AppLog
import app.plumen.core.HouseGuard
import app.plumen.core.LogEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

private const val MAX_PICTURES = 60

/** A place on a map. */
typealias MapPoint = DayPlan.Point

/** A line on the map; [width] in dp, [color] as ARGB. Later ones lie on top. */
data class MapLine(val points: List<MapPoint>, val color: Int, val width: Float, val dotted: Boolean = false)

/**
 * A picture on the map that keeps its size. [icon] names the [bitmap]: the same name is the same
 * picture. [x] and [y] say which part of it lies on the place, 0.5 being the middle; [size] 1 is
 * its own size.
 */
class MapPin(val at: MapPoint, val icon: String, val bitmap: Bitmap, val x: Float = 0.5f, val y: Float = 0.5f, val size: Float = 1f, val onClick: (() -> Unit)? = null)

/** The ground of the map, for edges that set the app's own things apart from it. */
internal fun mapGround(dark: Boolean) = if (dark) 0xFF15181C.toInt() else 0xFFF3F3F1.toInt()

/** A way in the active colour with an edge, so that it stands out from every road. */
internal fun wayLines(points: List<MapPoint>, color: Int, edge: Int) = listOf(MapLine(points, edge, 14f), MapLine(points, color, 8f))

/** The first [part] of a way that draws itself. Coarser while it does, so that each step is quick. */
internal fun List<MapPoint>.first(part: Float): List<MapPoint> {
    if (part >= 1f || size < 2) return this
    val end = part.coerceAtLeast(0f) * (size - 1)
    val whole = end.toInt()
    val step = size / 400 + 1
    val a = this[whole]; val b = this[whole + 1]
    return (0..whole step step).map { this[it] } + MapPoint(a.lat + (b.lat - a.lat) * (end - whole), a.lon + (b.lon - a.lon) * (end - whole))
}

private var ready = false

/** The map library needs no account and no key. Tiles come from OpenFreeMap, which asks apps to name themselves. */
internal fun setUp(ctx: Context) {
    if (ready) return
    ready = true
    val app = ctx.applicationContext
    MapLibre.getInstance(app)
    HttpRequestUtil.setLogEnabled(false)
    HttpRequestUtil.setPrintRequestUrlOnFailure(false)
    // Many small tiles at once, all from one server.
    HttpRequestUtil.setOkHttpClient(
        OkHttpClient.Builder().dispatcher(Dispatcher().apply { maxRequestsPerHost = 20 }).addInterceptor { c ->
            c.proceed(c.request().newBuilder().header("User-Agent", Http.USER_AGENT).build())
        }.build(),
    )
    // The picture tiles of the former map are not needed any more.
    thread { File(app.cacheDir, "osm").deleteRecursively(); app.deleteSharedPreferences("osmdroid") }
}

/** The map parts already loaded, all in one file: they cannot be told apart by country. */
private fun mapStore(ctx: Context) = File(ctx.filesDir, "mbgl-offline.db")

/** Bytes of the stored map parts; 0 when there is nothing but the empty file. */
internal fun mapStoreSize(ctx: Context): Long = mapStore(ctx).length().takeIf { it > EMPTY_STORE } ?: 0

private const val EMPTY_STORE = 256_000L

/** Deletes the stored map parts. On the main thread; so is [onDone], with false when it did not work. */
internal fun clearMapStore(ctx: Context, onDone: (Boolean) -> Unit) {
    setUp(ctx)
    OfflineManager.getInstance(ctx.applicationContext).clearAmbientCache(object : OfflineManager.FileSourceCallback {
        override fun onSuccess() = onDone(true)
        override fun onError(message: String) = onDone(false)
    })
}

/** The map style with the colours of one theme: "@name" in [style] stands for a colour in [colors]. */
@VisibleForTesting
internal fun mapStyle(style: String, colors: String, dark: Boolean): String {
    val names = Json.parseToJsonElement(colors).jsonObject.getValue(if (dark) "dark" else "light").jsonObject
    return Regex("\"@(\\w+)\"").replace(style) { "\"" + names.getValue(it.groupValues[1]).jsonPrimitive.content + "\"" }
}

/** [style] with the sources and layers of the own houses, or of the places. Only with these it knows anything of them. */
@VisibleForTesting
internal fun cityStyle(style: String, city: String): String {
    val all = Json.parseToJsonElement(style).jsonObject
    val more = Json.parseToJsonElement(city).jsonObject
    val before = more.getValue("before").jsonObject
    return JsonObject(all + mapOf(
        "sources" to JsonObject(all.getValue("sources").jsonObject + more.getValue("sources").jsonObject),
        "layers" to JsonArray(all.getValue("layers").jsonArray.flatMap { l -> before[l.jsonObject.getValue("id").jsonPrimitive.content]?.jsonArray.orEmpty() + l }),
    )).toString()
}

/** [colors] with those of the own houses. */
@VisibleForTesting
internal fun cityColors(colors: String, city: String): String {
    val more = Json.parseToJsonElement(city).jsonObject.getValue("colors").jsonObject
    return JsonObject(Json.parseToJsonElement(colors).jsonObject.mapValues { (theme, c) -> JsonObject(c.jsonObject + more.getValue(theme).jsonObject) }).toString()
}

internal fun asset(ctx: Context, name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }

private fun MapPoint.json(): JsonArray = buildJsonArray { add(lon); add(lat) }

private fun feature(type: String, coordinates: JsonElement, properties: JsonObjectBuilder.() -> Unit) = buildJsonObject {
    put("type", "Feature")
    putJsonObject("geometry") { put("type", type); put("coordinates", coordinates) }
    putJsonObject("properties", properties)
}

private fun collection(features: List<JsonElement>) = buildJsonObject {
    put("type", "FeatureCollection")
    put("features", JsonArray(features))
}.toString()

@VisibleForTesting
internal fun linesJson(lines: List<MapLine>) = collection(lines.withIndex().filter { it.value.points.size > 1 }.map { (i, l) ->
    feature("LineString", JsonArray(l.points.map { it.json() })) {
        put("color", String.format(Locale.US, "rgba(%d,%d,%d,%.3f)", l.color shr 16 and 255, l.color shr 8 and 255, l.color and 255, (l.color ushr 24) / 255f))
        put("width", l.width)
        put("dotted", l.dotted)
        put("order", i)
    }
})

/** How far the middle of a pin's picture lies from its place, in dp; [density] is pixels per dp. */
private fun offset(p: MapPin, density: Float) = (0.5f - p.x) * p.bitmap.width / density to (0.5f - p.y) * p.bitmap.height / density

internal fun pinsJson(pins: List<MapPin>, density: Float) = collection(pins.mapIndexed { i, p ->
    feature("Point", p.at.json()) {
        put("icon", p.icon)
        // The map multiplies it with the size.
        val (x, y) = offset(p, density)
        putJsonArray("offset") { add(JsonPrimitive(x)); add(JsonPrimitive(y)) }
        put("size", p.size)
        put("order", i)
    }
})

/** Draws a picture for a [MapPin], sized in dp. */
internal fun mapBitmap(ctx: Context, width: Float, height: Float, draw: (Canvas) -> Unit): Bitmap {
    val m = ctx.resources.displayMetrics
    val b = Bitmap.createBitmap((width * m.density).toInt().coerceAtLeast(1), (height * m.density).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    b.density = m.densityDpi
    draw(Canvas(b))
    return b
}

/** A layer that is not to be seen at all gives up its room as well. */
private const val UNSEEN = 0.01f

/** What the app's own view of a town takes the place of. */
private val PLAIN = listOf("building", "building_3d") +
    listOf("service", "minor", "tertiary", "secondary", "primary", "trunk", "motorway").flatMap { listOf("case_$it", "road_$it") }

/** The app's own view of a town: houses, trees, shadows and roads as wide as they are. */
private fun Style.own() = layers.map { it.id }.filter { it.startsWith("city_") }

private fun Style.show(layers: List<String>, on: Boolean) =
    layers.forEach { getLayer(it)?.setProperties(PropertyFactory.visibility(if (on) Property.VISIBLE else Property.NONE)) }

private fun Style.shows(layer: String) = getLayer(layer)?.visibility?.value == Property.VISIBLE

private fun Style.set(source: String, to: FeatureCollection) = getSourceAs<GeoJsonSource>(source)?.setGeoJson(to)

/** The plain map with (or without) plain houses. What was drawn before gives its memory back. */
internal fun Style.plain(raised: Boolean) {
    // Seen from the side the street names lie on the ground, and the houses stand in front of them.
    // The upper names stay, unseen: they hold their room, so that no place on the map takes it from a street.
    show(listOf("name_road_low"), raised); getLayer("name_road")?.setProperties(PropertyFactory.textOpacity(if (raised) UNSEEN else 1f))
    // Without the own houses in the style there is only this one layer to switch.
    if (getLayer("city_wall") == null) { show(listOf("building_3d"), raised); return }
    val own = shows("city_wall")
    show(PLAIN, true); show(listOf("building_3d"), raised); show(own(), false)
    light?.setIntensity(0.22f)
    if (own) listOf("city_walls", "city_windows", "city_trees", "city_tree_shade").forEach { set(it, NOTHING) }
}

private class Town(val walls: FeatureCollection, val windows: FeatureCollection, val trees: FeatureCollection, val shade: FeatureCollection)

/**
 * Draws the app's own houses and trees for the part of the map in view, until cancelled. The map's plain houses stay
 * until the own ones are really there, and come back wherever there are none. A new view ends the work for the former
 * one. Houses in front of the [way] let it shine through. [light] is how strong the sun is on the own houses.
 */
private suspend fun MapState.town(style: Style, way: List<MapPoint>, light: Float, pace: Pace, up: (Boolean) -> Unit) {
    // What the houses on the map were made from: the map comes to rest once more when they are drawn.
    var made: Pair<CameraPosition, Int>? = null
    // While the map is pushed far, too: new parts of it come into view on the way.
    snapshotFlow { Triple(rests, loads, ground) }.collectLatest {
        // Zooming on its own needs no new houses until it ends: each new set takes memory while the former one is still there.
        delay(if (moving) SETTLE_MOVING else SETTLE)
        val m = map ?: return@collectLatest
        val camera = m.cameraPosition
        val target = camera.target ?: return@collectLatest
        if (camera.zoom < TOWN_ZOOM) { made = null; style.plain(raised = true); up(false); return@collectLatest }
        up(true)
        val source = style.getSourceAs<VectorSource>("map") ?: return@collectLatest
        // Only the main thread may ask the map: one thing for each frame, so that nothing stands still.
        suspend fun find(layer: String, only: Expression? = null): List<Feature> {
            withFrameNanos { }
            val from = System.nanoTime()
            return source.querySourceFeatures(arrayOf(layer), only).also { pace.query(from) }
        }
        val close = camera.zoom >= WINDOW_ZOOM
        val shapes = CityShapes(target.latitude, target.longitude)
        val middle = shapes.spot(target.latitude, target.longitude)
        fun away(at: CityShapes.Spot) = hypot(at.x - middle.x, at.y - middle.y)
        // No house beyond the farthest corner of the view, whichever way it turns.
        val corners = m.projection.visibleRegion.let { v -> listOfNotNull(v.farLeft, v.farRight, v.nearLeft, v.nearRight) }.map { shapes.spot(it.latitude, it.longitude) }
        val reach = STEP + 1.1 * corners.maxOf { away(it) }
        // At least what is in view below the middle, where the camera stands.
        val around = min(reach, max(AROUND, SPARE_M + corners.takeLast(2).maxOf { away(it) }))
        // The camera stands behind the middle of the map.
        val far = size.height / density * 1.5 * metresPerDp(target.latitude, camera.zoom)
        val toward = Math.toRadians(camera.bearing); val slant = Math.toRadians(camera.tilt)
        val wide = SPARE + corners.take(2).maxOf { abs(shapes.turn(middle, it, toward)) }
        // A dense town has thousands of houses: they come in parts, and of each part only what is drawn is kept.
        val all = ArrayList<CityShapes.House>()
        var count = 0
        for (some in HEIGHTS) {
            val part = find("building", some)
            count += part.size
            all += withContext(Dispatchers.Default) { shapes.ahead(shapes.houses(part), middle, around, reach, toward, wide) }
        }
        val green = if (camera.zoom >= TREE_ZOOM) find("landcover", GREEN) + find("park") else emptyList()
        // Nothing has been loaded yet: the plain map stays.
        if (count == 0 && loads == 0) return@collectLatest
        val now = camera to count + green.size
        if (made == now) { swap(style); return@collectLatest }
        // Only trees have to keep away from these.
        val woods = green.isNotEmpty() && withContext(Dispatchers.Default) { shapes.grows(green, middle) }
        val water = if (woods) find("water") + find("waterway") else emptyList()
        val roads = ArrayList<CityShapes.Reach>()
        if (woods) for (some in ROADS) {
            val part = find("transportation", some)
            roads += withContext(Dispatchers.Default) { shapes.roads(part, middle) }
        }
        val eye = CityShapes.Spot(middle.x - sin(toward) * sin(slant) * far, middle.y - cos(toward) * sin(slant) * far)
        val from = System.nanoTime()
        val drawn = withContext(Dispatchers.Default) {
            val route = way.map { shapes.spot(it.lat, it.lon) }.zipWithNext().filter { (a, b) -> min(away(a), away(b)) < ROUTE }.flatMap { it.toList() }
            shapes.hide(all, route, eye, far * cos(slant))
            ensureActive()
            val walls = shapes.walls(all, middle)
            ensureActive()
            val windows = if (close) shapes.windows(all, middle, eye) else NOTHING
            ensureActive()
            val (trees, shade) = if (woods) shapes.trees(green, water, all, roads, route, middle) else NOTHING to NOTHING
            Town(walls, windows, trees, shade)
        }
        made = now
        pace.work(from)
        style.set("city_walls", drawn.walls); style.set("city_windows", drawn.windows); style.set("city_trees", drawn.trees); style.set("city_tree_shade", drawn.shade)
        style.show(style.own(), true)
        style.light?.setIntensity(light)
        swap(style, drawn.walls.features().isNullOrEmpty())
    }
}

/** Keeps [HouseGuard] told whether the own houses are on the map in front of the user. */
private class HousesUp(private val ctx: Context) {
    var front = false
        set(v) { field = v; follow() }
    var drawn = false
        set(v) { field = v; follow() }
    private var marked = false

    private fun follow() {
        val now = front && drawn
        if (now == marked) return
        marked = now
        if (now) HouseGuard.mark(ctx) else HouseGuard.clear(ctx)
    }
}

/** How long the own houses take, for the app log: only numbers, no places. */
private class Pace {
    private var times = 0
    private var query = 0L
    private var work = 0L

    fun query(from: Long) { query = max(query, (System.nanoTime() - from) / 1_000_000) }
    fun work(from: Long) { work = max(work, (System.nanoTime() - from) / 1_000_000); if (++times == PACE) log() }
    fun log() {
        if (times > 0) AppLog.add(LogEvent.MAP_HOUSES, "$times", "$query", "$work")
        times = 0; query = 0; work = 0
    }
}

private fun classes(vararg names: String) =
    Expression.match(Expression.get("class"), Expression.literal(false), *names.map { Expression.stop(it, true) }.toTypedArray())
/** In parts, as there are thousands of them. */
private val ROADS = listOf(classes("motorway", "trunk", "primary", "secondary"), classes("tertiary", "busway", "rail"), classes("minor"), classes("service"))
/** Where trees may stand, next to parks. */
private val GREEN = classes("grass", "wood")

/** The houses of a town in parts, by their height in metres. */
private val HEIGHTS = listOf(0, 6, 10, 14, 18, 22, 10_000).zipWithNext { from, to ->
    val height = Expression.coalesce(Expression.get("render_height"), Expression.literal(0))
    Expression.all(Expression.gte(height, Expression.literal(from)), Expression.lt(height, Expression.literal(to)))
}

/** Takes the plain houses and roads away once the own houses are on the screen, or at once where there are [none]. */
private suspend fun MapState.swap(style: Style, none: Boolean = false) {
    val m = map ?: return
    val all = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
    repeat(TRIES) {
        if (!style.shows("city_wall") || !style.shows("building_3d")) return
        if (!none) delay(FRAME)
        if (none || m.queryRenderedFeatures(all, "city_wall").isNotEmpty()) style.show(PLAIN, false)
    }
}

private fun metresPerDp(lat: Double, zoom: Double) = 40_075_016.7 * cos(Math.toRadians(lat)) / MapFree.WORLD / 2.0.pow(zoom)

private val NOTHING = FeatureCollection.fromFeatures(emptyList<Feature>())
private const val SETTLE = 120L
private const val SETTLE_MOVING = 600L
private const val FRAME = 100L
private const val TRIES = 30
/** After so many times the app log gets a line, even if the map stays open. */
private const val PACE = 30
/** So many metres the map can be pushed before the houses are worked out again. */
private const val STEP = 300.0
/** So far around the middle of the map all houses are drawn, or a little farther than its near edge. */
private const val AROUND = 420.0
private const val SPARE_M = 80.0
/** Far houses are drawn a little beyond what is in view (about 20 degrees). */
private const val SPARE = 0.35
/** Houses let the route shine through so many metres around the middle of the map. */
private const val ROUTE = 420.0
/** From here on the tilted map shows houses, windows, and trees. */
private const val TOWN_ZOOM = 15.0
private const val WINDOW_ZOOM = 16.0
private const val TREE_ZOOM = 16.5

/** The camera of a [VectorMap] and what is known about it. */
@Stable
internal class MapState(internal val density: Float) {
    internal var map by mutableStateOf<MapLibreMap?>(null)
    internal var style by mutableStateOf<Style?>(null)

    /** The size of the map in pixels. */
    var size by mutableStateOf(IntSize.Zero)
        internal set

    /** Counts up each time the map comes to rest. */
    var rests by mutableIntStateOf(0)
        internal set

    /** Counts up each time all parts of the map in view are there. */
    internal var loads by mutableIntStateOf(0)
        private set

    /** The direction at the top of the map (0 is north) and how far it is tilted (0 is from above), in degrees. */
    var bearing by mutableDoubleStateOf(0.0)
        internal set
    var tilt by mutableDoubleStateOf(0.0)
        internal set

    /** The camera is on its way. */
    var moving by mutableStateOf(false)
        internal set

    /** The part of the map the camera looks at, in steps of a few hundred metres. */
    internal var ground by mutableStateOf(0 to 0)
        private set

    /** Turned away from north so far that it can be seen. */
    val turned by derivedStateOf { abs(bearing.IEEErem(360.0)) >= 1 }

    /** Buildings rise from the ground. */
    internal val raised by derivedStateOf { tilt >= 1 }

    /** The tilted view; already true while the camera is still on its way there. */
    var deep by mutableStateOf(false)
        internal set

    /** The zoom from before the tilted view, to go back to. */
    private var flatZoom: Double? = null

    /** Where the camera looks at, as a fraction of the height. */
    private var focus = 0.5f

    /** True once the camera can be moved. */
    val ready get() = map != null && size.width > 0 && size.height > 0

    val center: MapPoint? get() = map?.cameraPosition?.target?.let { MapPoint(it.latitude, it.longitude) }

    fun show(at: MapPoint, zoom: Double? = null, animate: Boolean = false) {
        val position = CameraPosition.Builder().target(LatLng(at.lat, at.lon))
        if (zoom != null) position.zoom(zoom)
        go(position.build(), animate)
    }

    /** From above at a slant, looking to [toward] degrees (null: as it is), with [at] at [y], a fraction of the height. */
    fun look(at: MapPoint, toward: Double?, y: Float, zoom: Double = NEAR, animate: Boolean = false) {
        if (!deep) flatZoom = map?.cameraPosition?.zoom
        deep = true
        focus = y
        // What is kept free on one side moves the place to the other.
        val free = size.height * (2.0 * y - 1)
        val position = CameraPosition.Builder().target(LatLng(at.lat, at.lon)).zoom(zoom).tilt(SLANT).padding(0.0, free.coerceAtLeast(0.0), 0.0, (-free).coerceAtLeast(0.0))
        go(position.bearing(toward ?: bearing).build(), animate, GLIDE)
    }

    /** Back to the view from above with north at the top. */
    fun flat(animate: Boolean = false) {
        deep = false
        focus = 0.5f
        val position = CameraPosition.Builder().bearing(0.0).tilt(0.0).padding(0.0, 0.0, 0.0, 0.0)
        flatZoom?.let { position.zoom(it) }
        center?.let { position.target(LatLng(it.lat, it.lon)) }
        go(position.build(), animate, GLIDE)
    }

    fun north(animate: Boolean = false) {
        center?.let { go(CameraPosition.Builder().target(LatLng(it.lat, it.lon)).bearing(0.0).build(), animate) }
    }

    val zoom: Double get() = map?.cameraPosition?.zoom ?: 0.0

    /** Whether [at] can be seen now. */
    fun shows(at: MapPoint): Boolean = pixel(at)?.let { it.x in 0f..size.width.toFloat() && it.y in 0f..size.height.toFloat() } == true

    /** The view is the one [fit] made: nobody has moved it since, neither by hand nor with a button. */
    var fitted = false
        private set

    /** All [points] in view from above, in the part of the map that [free] leaves. */
    fun fit(points: List<MapPoint>, free: MapFree, animate: Boolean = false) {
        if (points.size < 2 || !ready) return
        val (middle, zoom) = free.view(points, size, density)
        deep = false
        focus = 0.5f
        go(CameraPosition.Builder().target(LatLng(middle.lat, middle.lon)).zoom(zoom.coerceAtMost(CLOSE)).bearing(0.0).tilt(0.0).padding(0.0, 0.0, 0.0, 0.0).build(), animate)
        fitted = true
    }

    private fun go(position: CameraPosition, animate: Boolean, ms: Int = 500) {
        fitted = false
        val update = CameraUpdateFactory.newCameraPosition(position)
        if (animate) map?.easeCamera(update, ms) else map?.moveCamera(update)
    }

    /** Moves the map so that [at] lies at [y], a fraction of its height, in the middle from left to right. */
    fun bring(at: MapPoint, y: Float, animate: Boolean = false) {
        val m = map ?: return
        val p = pixel(at) ?: return
        val target = m.projection.fromScreenLocation(PointF(p.x, p.y + size.height * (focus - y)))
        go(CameraPosition.Builder().target(target).build(), animate)
    }

    /** Where a place is on the map, in pixels. */
    fun pixel(at: MapPoint): PointF? = map?.projection?.toScreenLocation(LatLng(at.lat, at.lon))

    /** Follows the camera, also when the user moves it. */
    internal fun follow(position: CameraPosition) { moving = true; bearing = position.bearing; tilt = position.tilt; position.target?.let { ground = floor(MapFree.eastward(it.longitude) * GROUND).toInt() to floor(MapFree.southward(it.latitude) * GROUND).toInt() } }

    internal fun loaded() { loads++ }

    /** Somebody moves the map by hand. */
    internal fun touched() { fitted = false }

    /** At rest: the view may have been tilted by hand. */
    internal fun rest() { map?.cameraPosition?.let(::follow); (tilt >= SLANT / 2).let { if (it && !deep) flatZoom = null; deep = it }; moving = false; rests++ }

    private companion object {
        const val CLOSE = 16.0
        /** Close enough for buildings. */
        const val NEAR = 17.3
        const val SLANT = 55.0
        const val GLIDE = 900
        /** So many steps of [ground] around the world. */
        const val GROUND = 65_536
    }
}

@Composable
internal fun rememberMapState(): MapState {
    val density = LocalContext.current.resources.displayMetrics.density
    return remember { MapState(density) }
}

/** How much of the map stays empty on each side, in pixels. */
internal data class MapFree(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    /**
     * The middle of a map of [size] and its zoom, with which all [points] lie inside the free part, as large as they fit.
     * The middle of the points is not the middle of the map: more may be covered on one side than on the other.
     */
    fun view(points: List<MapPoint>, size: IntSize, density: Float): Pair<MapPoint, Double> {
        val xs = points.map { eastward(it.lon) }; val ys = points.map { southward(it.lat) }
        val wide = maxOf(xs.max() - xs.min(), 1e-9); val high = maxOf(ys.max() - ys.min(), 1e-9)
        // So many pixels the whole world is wide.
        val world = minOf((size.width - left - right).coerceAtLeast(1) / wide, (size.height - top - bottom).coerceAtLeast(1) / high)
        val x = (xs.max() + xs.min()) / 2 + (right - left) / 2.0 / world
        val y = (ys.max() + ys.min()) / 2 + (bottom - top) / 2.0 / world
        return MapPoint(Math.toDegrees(atan(sinh(PI * (1 - 2 * y)))), x * 360 - 180) to log2(world / (WORLD * density))
    }

    companion object {
        /** Half a pin and a little air, so that no pin is cut off (dp). */
        private const val PIN = 24
        /** Half of the car, which is longer, and a little air (dp). */
        private const val CAR = 34
        /** Between the panel and the credit (dp). */
        private const val GAP = 10
        /** The round buttons at the right with their distance to the edge (dp). */
        private const val BUTTONS = 60
        /** So much of the height is always left for the route (dp), or half of a very low map. */
        private const val LEAST = 96
        /** The whole world at zoom 0 (dp). */
        internal const val WORLD = 512

        /** Where a place lies on the flat map, from 0 to 1. */
        internal fun eastward(lon: Double) = (lon + 180) / 360
        internal fun southward(lat: Double) = 0.5 - asinh(tan(Math.toRadians(lat))) / (2 * PI)

        /**
         * For a map of [size] with [top] and [bottom] pixels covered by the search field and the panel; [credit] is the height of the line above the panel that names the makers of the map. When they leave
         * too little, both give way in proportion: without any room there would be no view at all.
         */
        fun of(size: IntSize, density: Float, top: Int, bottom: Int, credit: Int = 0): MapFree {
            val pin = PIN * density
            val up = top + pin; val down = bottom + (if (credit > 0) credit + GAP * density else 0f) + CAR * density
            val most = size.height - minOf(LEAST * density, size.height / 2f)
            val share = minOf(1f, most / (up + down))
            return MapFree(minOf(pin, size.width / 4f).toInt(), (up * share).toInt(), minOf(BUTTONS * density + pin, size.width / 4f).toInt(), (down * share).toInt())
        }
    }
}

/**
 * The map in the app's own colours, drawn from map data and so sharp at any size, with [lines] below
 * and [pins] above its names. [onTap]: a tap beside every pin. Not [interactive]: it does not move at all.
 * With [places], the pictures by their name in the style, it shows shops, museums and so on; a tap on one gives it to [onPlace].
 * It can be turned and tilted only when it is [deep]. [houses]: with the app's own houses, trees and roads when it is tilted.
 */
@Composable
internal fun VectorMap(state: MapState, lines: List<MapLine>, pins: List<MapPin>, modifier: Modifier = Modifier, interactive: Boolean = true, deep: Boolean = false, houses: Boolean = false, places: Map<String, Bitmap> = emptyMap(), onPlace: (MapPlace) -> Unit = {}, onLongPress: ((MapPoint) -> Unit)? = null, onTap: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val dark = P.c.dark
    val press = rememberUpdatedState(onLongPress)
    val miss = rememberUpdatedState(onTap)
    val place = rememberUpdatedState(onPlace)
    val shown = rememberUpdatedState(pins)
    val view = remember {
        setUp(ctx)
        // As a texture, so that it is clipped and moved with the page around it.
        MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true).foregroundLoadColor(mapGround(dark))
            .logoEnabled(false).attributionEnabled(false).compassEnabled(false)
            .rotateGesturesEnabled(interactive && deep).tiltGesturesEnabled(interactive && deep).maxPitchPreference(60.0)
            .scrollGesturesEnabled(interactive).zoomGesturesEnabled(interactive).doubleTapGesturesEnabled(interactive).quickZoomGesturesEnabled(interactive)
            .minZoomPreference(2.0).maxZoomPreference(19.0)).apply { onCreate(null); addOnDidBecomeIdleListener { state.loaded() } }
    }
    DisposableEffect(view) {
        var gone = false
        view.getMapAsync { m ->
            if (gone) return@getMapAsync
            m.addOnCameraIdleListener { state.rest() }
            m.addOnCameraMoveStartedListener { why -> if (why == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) state.touched() }
            m.addOnCameraMoveListener { state.follow(m.cameraPosition) }
            m.addOnMapLongClickListener { at -> press.value?.invoke(MapPoint(at.latitude, at.longitude)); press.value != null }
            m.addOnMapClickListener { at ->
                val tap = m.projection.toScreenLocation(at)
                val hit = shown.value.filter { it.onClick != null }.map { pin ->
                    val p = m.projection.toScreenLocation(LatLng(pin.at.lat, pin.at.lon))
                    val (x, y) = offset(pin, state.density)
                    pin to hypot(p.x + x * pin.size * state.density - tap.x, p.y + y * pin.size * state.density - tap.y)
                }.filter { it.second <= 22 * state.density }.minByOrNull { it.second }
                // A pin goes first, also where a place is nearer.
                val near = if (hit == null) m.placeAt(tap, 24 * state.density) else null
                if (hit != null) hit.first.onClick?.invoke() else if (near != null) place.value(near) else miss.value?.invoke()
                hit != null || near != null
            }
            state.map = m
        }
        // A map holds much memory: it gives some back when the phone runs short.
        val memory = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java") override fun onLowMemory() = view.onLowMemory()
        }
        ctx.registerComponentCallbacks(memory)
        onDispose { ctx.unregisterComponentCallbacks(memory); gone = true; state.map = null; state.style = null; view.onDestroy() }
    }
    val up = remember { HousesUp(ctx) }
    // Leaving ends this one first: the map is stopped, then destroyed.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        var started = false
        var resumed = false
        fun follow(to: Lifecycle.State) {
            if (to.isAtLeast(Lifecycle.State.STARTED) && !started) { view.onStart(); started = true }
            if (to.isAtLeast(Lifecycle.State.RESUMED) != resumed) { if (resumed) view.onPause() else view.onResume(); resumed = !resumed }
            if (!to.isAtLeast(Lifecycle.State.STARTED) && started) { view.onStop(); started = false }
            up.front = started
        }
        val watch = LifecycleEventObserver { _, e -> follow(e.targetState) }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch); follow(Lifecycle.State.CREATED) }
    }
    val map = state.map
    val small = remember { ctx.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true }
    // In the car the phone has enough to do: there the own houses stay away. Null: not known yet.
    var inCar by remember { mutableStateOf<Boolean?>(null) }
    val ask = houses && !small
    DisposableEffect(ask) {
        if (!ask) return@DisposableEffect onDispose { }
        val type = CarConnection(ctx).type
        val watch = Observer<Int> { inCar = it != CarConnection.CONNECTION_TYPE_NOT_CONNECTED }
        type.observeForever(watch)
        onDispose { type.removeObserver(watch); inCar = null }
    }
    val city = ask && inCar == false
    LaunchedEffect(map, dark, city, places) {
        state.style = null
        // The answer comes at once: not one map first and the other one after it.
        if (ask && inCar == null) delay(500)
        val more = if (city) asset(ctx, "map_city.json") else null
        val style = asset(ctx, "map_style.json").let { if (more == null) it else cityStyle(it, more) }.let { if (places.isEmpty()) it else cityStyle(it, asset(ctx, "map_places.json")) }
        val colors = asset(ctx, "map_colors.json").let { if (more == null) it else cityColors(it, more) }
        map?.setStyle(Style.Builder().fromJson(mapStyle(style, colors, dark))) { s -> places.forEach { (name, picture) -> s.addImage(name, picture) }; state.style = s }
    }
    // A style that is being replaced can not be changed any more.
    val style = state.style
    LaunchedEffect(style, lines) {
        style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>("lines")?.setGeoJson(linesJson(lines))
    }
    val raised = state.raised
    val way = remember(lines) { lines.maxByOrNull { it.points.size }?.points.orEmpty() }
    LaunchedEffect(style, raised, city, way) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val own = raised && city && s.getLayer("city_wall") != null
        // Tiles out of view are thrown away: with the own houses there is no room for them. They are still on the disk.
        map?.tileCacheEnabled = !own
        // A new route: the own houses stay until those for it are there.
        if (!own || !s.shows("city_wall")) s.plain(raised)
        if (!own) { up.drawn = false; return@LaunchedEffect }
        val pace = Pace()
        try { state.town(s, way, if (dark) 0.34f else 0.36f, pace) { up.drawn = it } } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // The map goes on with its plain houses.
            AppLog.add(LogEvent.ACTION_FAILED, AppLog.place(e))
            s.takeIf { it.isFullyLoaded }?.plain(raised)
            up.drawn = false
        } finally { pace.log() }
    }
    // The pictures the style has, the longest unused one first.
    val known = remember(style) { linkedSetOf<String>() }
    LaunchedEffect(style, pins) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        pins.forEach { if (!known.remove(it.icon)) s.addImage(it.icon, it.bitmap); known += it.icon }
        // A turning car needs a new picture for each step.
        while (known.size > MAX_PICTURES) known.first().let { known -= it; s.removeImage(it) }
        s.getSourceAs<GeoJsonSource>("pins")?.setGeoJson(pinsJson(pins, state.density))
    }
    AndroidView({ view }, modifier.onSizeChanged { state.size = it })
}
