package app.plumen.ui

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
import androidx.compose.runtime.getValue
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
import app.plumen.BuildConfig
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
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.sources.GeoJsonSource
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.hypot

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
            c.proceed(c.request().newBuilder().header("User-Agent", "P.Lumen/${BuildConfig.VERSION_NAME} (Android app)").build())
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

    /** True once the camera can be moved. */
    val ready get() = map != null && size.width > 0 && size.height > 0

    val center: MapPoint? get() = map?.cameraPosition?.target?.let { MapPoint(it.latitude, it.longitude) }

    fun show(at: MapPoint, zoom: Double? = null, animate: Boolean = false) {
        val position = CameraPosition.Builder().target(LatLng(at.lat, at.lon))
        if (zoom != null) position.zoom(zoom)
        go(position.build(), animate)
    }

    /** All [points] in view, with [side] and [top] pixels free around them. */
    fun fit(points: List<MapPoint>, side: Int, top: Int, animate: Boolean = false) {
        if (points.size < 2) return
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lon) }).build()
        val position = map?.getCameraForLatLngBounds(bounds, intArrayOf(side, top, side, top)) ?: return
        go(if (position.zoom > CLOSE) CameraPosition.Builder(position).zoom(CLOSE).build() else position, animate)
    }

    private fun go(position: CameraPosition, animate: Boolean) {
        val update = CameraUpdateFactory.newCameraPosition(position)
        if (animate) map?.easeCamera(update, 500) else map?.moveCamera(update)
    }

    /** Moves the map so that [at] lies at [y], a fraction of its height, in the middle from left to right. */
    fun bring(at: MapPoint, y: Float, animate: Boolean = false) {
        val m = map ?: return
        val p = pixel(at) ?: return
        val target = m.projection.fromScreenLocation(PointF(p.x, p.y + size.height * (0.5f - y)))
        go(CameraPosition.Builder().target(target).build(), animate)
    }

    /** Where a place is on the map, in pixels. */
    fun pixel(at: MapPoint): PointF? = map?.projection?.toScreenLocation(LatLng(at.lat, at.lon))

    private companion object { const val CLOSE = 16.0 }
}

@Composable
internal fun rememberMapState(): MapState {
    val density = LocalContext.current.resources.displayMetrics.density
    return remember { MapState(density) }
}

/**
 * The map in the app's own colours, drawn from map data and so sharp at any size, with [lines] below
 * and [pins] above its names. Turning and tilting are off. [onTap]: a tap beside every pin. Not [interactive]: it does not move at all.
 */
@Composable
internal fun VectorMap(state: MapState, lines: List<MapLine>, pins: List<MapPin>, modifier: Modifier = Modifier, interactive: Boolean = true, onLongPress: ((MapPoint) -> Unit)? = null, onTap: (() -> Unit)? = null) {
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
            .rotateGesturesEnabled(false).tiltGesturesEnabled(false)
            .scrollGesturesEnabled(interactive).zoomGesturesEnabled(interactive).doubleTapGesturesEnabled(interactive).quickZoomGesturesEnabled(interactive)
            .minZoomPreference(2.0).maxZoomPreference(19.0)).apply { onCreate(null) }
    }
    DisposableEffect(view) {
        var gone = false
        view.getMapAsync { m ->
            if (gone) return@getMapAsync
            m.addOnCameraIdleListener { state.rests++ }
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
    LaunchedEffect(map, dark) {
        state.style = null
        map?.setStyle(Style.Builder().fromJson(mapStyle(asset(ctx, "map_style.json"), asset(ctx, "map_colors.json"), dark))) { state.style = it }
    }
    // A style that is being replaced can not be changed any more.
    val style = state.style
    LaunchedEffect(style, lines) {
        style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>("lines")?.setGeoJson(linesJson(lines))
    }
    val known = remember(style) { mutableSetOf<String>() }
    LaunchedEffect(style, pins) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        pins.forEach { if (known.add(it.icon)) s.addImage(it.icon, it.bitmap) }
        s.getSourceAs<GeoJsonSource>("pins")?.setGeoJson(pinsJson(pins, state.density))
    }
    AndroidView({ view }, modifier.onSizeChanged { state.size = it })
}
