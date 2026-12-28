package app.plumen.ui

import androidx.compose.ui.graphics.toArgb
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.plumen.api.Http
import app.plumen.domain.DayPlan
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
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
import org.maplibre.android.style.sources.GeoJsonSource
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.log2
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
private fun setUp(ctx: Context) {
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

private fun asset(ctx: Context, name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }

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

private fun pinsJson(pins: List<MapPin>, density: Float) = collection(pins.mapIndexed { i, p ->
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

    /** The direction at the top of the map (0 is north) and how far it is tilted (0 is from above), in degrees. */
    var bearing by mutableDoubleStateOf(0.0)
        internal set
    var tilt by mutableDoubleStateOf(0.0)
        internal set

    /** The camera is on its way. */
    var moving by mutableStateOf(false)
        internal set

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
    internal fun follow(position: CameraPosition) { moving = true; bearing = position.bearing; tilt = position.tilt }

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
         * For a map of [size] with [top] and [bottom] pixels covered by the search field and the panel. When they leave
         * too little, both give way in proportion: without any room there would be no view at all.
         */
        fun of(size: IntSize, density: Float, top: Int, bottom: Int): MapFree {
            val pin = PIN * density
            val up = top + pin; val down = bottom + pin
            val most = size.height - minOf(LEAST * density, size.height / 2f)
            val share = minOf(1f, most / (up + down))
            return MapFree(minOf(pin, size.width / 4f).toInt(), (up * share).toInt(), minOf(BUTTONS * density + pin, size.width / 4f).toInt(), (down * share).toInt())
        }
    }
}

/**
 * The map in the app's own colours, drawn from map data and so sharp at any size, with [lines] below
 * and [pins] above its names. [onTap]: a tap beside every pin. Not [interactive]: it does not move at all.
 * It can be turned and tilted only when it is [deep].
 */
@Composable
internal fun VectorMap(state: MapState, lines: List<MapLine>, pins: List<MapPin>, modifier: Modifier = Modifier, interactive: Boolean = true, deep: Boolean = false, onLongPress: ((MapPoint) -> Unit)? = null, onTap: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val dark = P.c.dark
    val press = rememberUpdatedState(onLongPress)
    val miss = rememberUpdatedState(onTap)
    val shown = rememberUpdatedState(pins)
    val view = remember {
        setUp(ctx)
        // As a texture, so that it is clipped and moved with the page around it.
        MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true).foregroundLoadColor(mapGround(dark))
            .logoEnabled(false).attributionEnabled(false).compassEnabled(false)
            .rotateGesturesEnabled(interactive && deep).tiltGesturesEnabled(interactive && deep).maxPitchPreference(60.0)
            .scrollGesturesEnabled(interactive).zoomGesturesEnabled(interactive).doubleTapGesturesEnabled(interactive).quickZoomGesturesEnabled(interactive)
            .minZoomPreference(2.0).maxZoomPreference(19.0)).apply { onCreate(null) }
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
                if (hit != null) hit.first.onClick?.invoke() else miss.value?.invoke()
                hit != null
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
    // Leaving ends this one first: the map is stopped, then destroyed.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        var started = false
        var resumed = false
        fun follow(to: Lifecycle.State) {
            if (to.isAtLeast(Lifecycle.State.STARTED) && !started) { view.onStart(); started = true }
            if (to.isAtLeast(Lifecycle.State.RESUMED) != resumed) { if (resumed) view.onPause() else view.onResume(); resumed = !resumed }
            if (!to.isAtLeast(Lifecycle.State.STARTED) && started) { view.onStop(); started = false }
        }
        val watch = LifecycleEventObserver { _, e -> follow(e.targetState) }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch); follow(Lifecycle.State.CREATED) }
    }
    val map = state.map
    var kind by remember { mutableStateOf("0") }
    var way by remember { mutableStateOf("") }
    LaunchedEffect(map) {
        var last = ""
        fun prop(n: String) = Runtime.getRuntime().exec(arrayOf("getprop", n)).inputStream.bufferedReader().readText().trim()
        while (true) {
            val (n, cam, r) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Triple(prop("debug.kind"), prop("debug.cam"), prop("debug.way")) }
            kind = n; way = r
            if (cam != last && cam.isNotEmpty() && map != null) { last = cam; val v = cam.split("_").map { it.toDouble() }
                map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(v[0], v[1])).zoom(v[2]).tilt(v[3]).bearing(v[4]).apply { if (v.size > 6) padding((-v[5]).coerceAtLeast(0.0) * view.width, v[6] * view.height, v[5].coerceAtLeast(0.0) * view.width, 0.0) }.build())) }
            kotlinx.coroutines.delay(700)
        }
    }
    val gold = P.c.gold.toArgb(); val ground = P.c.background.toArgb()
    val lines = if (way == "1") wayLines(TMP_WAY.chunked(2).map { MapPoint(it[1], it[0]) }, gold, ground) else lines
    LaunchedEffect(map, dark, kind) {
        state.style = null
        map?.setStyle(Style.Builder().fromJson(mapStyle(asset(ctx, if (kind in "abnc" && kind != "") "style_${kind}_${if (dark) "dark" else "light"}.json" else "map_style.json"), asset(ctx, if (kind in "abnc" && kind != "") "colors_${kind}_${if (dark) "dark" else "light"}.json" else "map_colors.json"), dark))) { it.addImage("windows", tmpWindows(dark)); state.style = it }
    }
    // A style that is being replaced can not be changed any more.
    val style = state.style
    LaunchedEffect(style, lines) {
        style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>("lines")?.setGeoJson(linesJson(lines))
    }
    val raised = state.raised
    LaunchedEffect(style, raised) {
        for (id in listOf("building_3d", "shadow_low", "shadow_high", "building_foot", "building_win", "building_roof")) style?.takeIf { it.isFullyLoaded }?.getLayer(id)?.setProperties(PropertyFactory.visibility(if (raised) Property.VISIBLE else Property.NONE))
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

private val TMP_WAY = listOf(9.975721, 53.578535, 9.976062, 53.57828, 9.976447, 53.578077, 9.976934, 53.577812, 9.977256, 53.577541, 9.977557, 53.577284, 9.977786, 53.577059, 9.977896, 53.576906, 9.977945, 53.576628, 9.977893, 53.576421, 9.977768, 53.576103, 9.977623, 53.57573, 9.977486, 53.575382, 9.977368, 53.575012, 9.9773, 53.574502, 9.97734, 53.574281, 9.977479, 53.573891, 9.977644, 53.573549, 9.977928, 53.573096, 9.978128, 53.572721)

private fun tmpWindows(dark: Boolean): android.graphics.Bitmap {
    val d = android.content.res.Resources.getSystem().displayMetrics.density.let { if (it == 2.625f) it else Math.round(it).toFloat() }
    val b = android.graphics.Bitmap.createBitmap((64 * d).toInt(), (32 * d).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b); val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val glass = if (dark) 0xA0282C32.toInt() else 0x90292D33.toInt(); val soft = if (dark) 0x88282C32.toInt() else 0x78292D33; val lit = if (dark) 0xD8E0B347.toInt() else 0xD84A88EE.toInt()
    for (row in 0..3) for (col in 0..7) {
        q.color = when ((row * 5 + col * 3) % 11) { 0 -> lit; 3, 7 -> soft; else -> glass }
        val x = (col * 8 + 2.3f) * d; val y = (row * 8 + 1.8f) * d; c.drawRect(x, y, x + 3.4f * d, y + 4.2f * d, q)
    }
    return b
}
