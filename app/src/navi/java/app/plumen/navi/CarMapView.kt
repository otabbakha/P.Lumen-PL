package app.plumen.navi

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.PowerManager
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.ui.graphics.toArgb
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.car.CarPicture
import app.plumen.data.Units
import app.plumen.domain.CarColors
import app.plumen.ui.CarPaint
import app.plumen.ui.DarkPalette
import app.plumen.ui.Fmt
import app.plumen.ui.LightPalette
import app.plumen.ui.MapPin
import app.plumen.ui.MapPoint
import app.plumen.ui.asset
import app.plumen.ui.carTilted
import app.plumen.ui.linesJson
import app.plumen.ui.mapGround
import app.plumen.ui.mapStyle
import app.plumen.ui.pinsJson
import app.plumen.ui.plain
import app.plumen.ui.setUp
import app.plumen.ui.wayLines
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log2

/**
 * The map of the navigation, in the car and on the phone. It looks ahead from behind the car and moves with it in every frame: between two
 * positions, one each second, the car goes on along the road at its speed. While the map follows, the car is a picture that stands still
 * on top of it, so that nothing on the map itself has to change.
 */
@SuppressLint("ViewConstructor")
internal class CarMapView(ctx: Context, private val dark: Boolean) : FrameLayout(ctx) {
    private val density = resources.displayMetrics.density
    private val hud = Hud(ctx, dark)
    private val car = ImageView(ctx)
    private val view: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var state = NaviState()
    private var drawn: NaviRoute? = null
    /** From here on (km) the way is drawn: what is behind the car is only confusing. */
    private var drawnKm = 0.0
    private var running = false

    /** The part of the view nothing else covers (px). */
    private var free: Rect? = null

    /** The map follows the car; false once somebody has moved it. */
    var follows = true
        private set
    private var closer = 0.0

    // Where the picture is right now.
    private var km: Double? = null
    private var lat = 0.0
    private var lon = 0.0
    private var toward = 0.0
    private var zoom = 17.0
    private var placed = false
    private var before = 0L

    init {
        setUp(ctx)
        setBackgroundColor(mapGround(dark))
        view = MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true).foregroundLoadColor(mapGround(dark))
            .logoEnabled(false).attributionEnabled(false).compassEnabled(false).maxPitchPreference(60.0).minZoomPreference(3.0).maxZoomPreference(19.0))
        view.onCreate(null)
        view.setMaximumFps(FPS)
        view.addOnDidFinishRenderingFrameListener(MapView.OnDidFinishRenderingFrameListener { _, _, _ -> hud.frame() })
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val s = (ctx.applicationContext as PLumenApp).repository.settings.value
        val grey = CarPaint.GREY.argb
        car.setImageBitmap(carTilted(ctx, CarColors(CarPaint.of(s.carBody)?.argb ?: grey, CarPaint.of(s.carRoof)?.argb ?: grey), (if (dark) DarkPalette else LightPalette).gold.toArgb(), 0, TILT.toInt(), false))
        car.visibility = View.GONE
        addView(car, LayoutParams(dp(CAR_DP), dp(CAR_DP), Gravity.TOP or Gravity.START))
        addView(hud, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        view.getMapAsync { m ->
            map = m
            m.uiSettings.setAllGesturesEnabled(false)
            m.setStyle(Style.Builder().fromJson(mapStyle(asset(ctx, "map_style.json"), asset(ctx, "map_colors.json"), dark))) { s ->
                style = s
                s.plain(raised = true)
                draw()
            }
        }
    }

    private fun dp(v: Int) = (v * density).toInt()

    private val frames = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            if (!running) return
            val sec = if (before == 0L) 0.0 else ((nanos - before) / 1e9).coerceIn(0.0, 0.5)
            before = nanos
            move(sec)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start() {
        if (running) return
        running = true; before = 0
        view.onStart(); view.onResume()
        Choreographer.getInstance().postFrameCallback(frames)
    }

    fun stop() {
        if (!running) return
        running = false
        view.onPause(); view.onStop()
    }

    fun destroy() { stop(); map = null; style = null; view.onDestroy() }

    fun lowMemory() = view.onLowMemory()

    fun show(s: NaviState) { state = s; hud.state = s; hud.invalidate(); draw() }

    fun room(r: Rect?) { free = r?.takeIf { it.width() > 0 && it.height() > 0 }; hud.room = free; hud.invalidate() }

    private fun draw() {
        val s = style?.takeIf { it.isFullyLoaded } ?: return
        val r = state.route
        val at = state.spot?.km ?: 0.0
        val new = r !== drawn
        // Now and then is enough, and for a long way more seldom.
        if (!new && (r == null || at - drawnKm < maxOf(0.15, r.km / 300))) return
        drawn = r
        drawnKm = at
        val p = if (dark) DarkPalette else LightPalette
        val way = if (r == null) emptyList() else (listOf(r.points.at((at - 0.03).coerceAtLeast(0.0))) + r.points.filter { it.km > at - 0.03 }).map { MapPoint(it.lat, it.lon) }
        s.getSourceAs<GeoJsonSource>("lines")?.setGeoJson(linesJson(if (way.size < 2) emptyList() else wayLines(way, p.gold.toArgb(), mapGround(dark))))
        if (!new) return
        km = null
        val pins = if (r == null) emptyList() else r.stops.mapIndexed { i, x -> MapPin(MapPoint(x.lat, x.lon), "stop$i", CarPicture.pin(context, "${i + 1}", i == 0, dark)) } +
            MapPin(MapPoint(r.lat, r.lon), "goal", CarPicture.pin(context, null, r.stops.isEmpty(), dark))
        pins.forEach { s.addImage(it.icon, it.bitmap) }
        s.getSourceAs<GeoJsonSource>("pins")?.setGeoJson(pinsJson(pins, density))
    }

    /** Moves the picture by [sec] seconds. */
    private fun move(sec: Double) {
        val spot = state.spot ?: return
        val fix = state.fix ?: return
        val road = state.route?.points
        val age = (android.os.SystemClock.elapsedRealtime() - fix.at) / 1000.0
        // Without a new position the car stops after a moment: where it is then, nobody knows.
        val v = if (age < GUESS_SEC) fix.speed ?: 0.0 else 0.0
        val at = spot.km
        if (road != null && at != null) {
            val goal = at + v * age.coerceIn(0.0, GUESS_SEC) / 1000
            val now = km
            val next = if (now == null || abs(goal - now) > JUMP_KM) goal else maxOf(now, now + (v / 1000 + (goal - now) * CATCH_UP) * sec)
            km = next
            val p = road.at(next); val q = road.at(next + AHEAD_KM)
            lat = p.lat; lon = p.lon
            val way = if (q.km - p.km < 0.002) spot.toward else (atan2((q.lon - p.lon) * cos(p.lat * PI / 180), q.lat - p.lat) * 180 / PI + 360) % 360
            turn(way, sec)
        } else {
            km = null
            val f = if (!placed) 1.0 else 1 - exp(-3 * sec)
            lat += (spot.lat - lat) * f; lon += (spot.lon - lon) * f
            turn(spot.toward, sec)
        }
        val want = zoomFor(fix.speed ?: 0.0) + closer
        zoom += (want - zoom) * if (placed) 1 - exp(-0.8 * sec) else 1.0
        placed = true
        if (follows) camera() else car.visibility = View.GONE
    }

    private fun turn(to: Double, sec: Double) { toward = if (!placed) to else (toward + (to - toward).IEEErem(360.0) * (1 - exp(-3 * sec)) + 360) % 360 }

    /** The faster, the more of the road ahead. */
    private fun zoomFor(speed: Double) = when {
        speed < 8 -> 17.7
        speed > 30 -> 15.7
        else -> 17.7 - (speed - 8) / 22 * 2
    }

    private fun camera() {
        val m = map ?: return
        if (width == 0 || height == 0) return
        val r = free ?: Rect(0, 0, width, height)
        // Under the cards at the left nobody sees the map: the car stands in the middle of what is left.
        val x = r.exactCenterX(); val y = r.top + r.height() * CAR_Y
        val left = (2 * x - width).toDouble(); val top = (2 * y - height).toDouble()
        m.moveCamera(CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).tilt(TILT).bearing(toward)
                .padding(left.coerceAtLeast(0.0), top.coerceAtLeast(0.0), (-left).coerceAtLeast(0.0), (-top).coerceAtLeast(0.0)).build(),
        ))
        val size = dp(CAR_DP)
        car.translationX = x - size / 2f; car.translationY = y - size / 2f
        car.alpha = if (state.noGps) 0.45f else 1f
        car.visibility = View.VISIBLE
    }

    fun nearer(by: Double) { if (follows) closer = (closer + by).coerceIn(-3.0, 2.0) else map?.moveCamera(CameraUpdateFactory.zoomBy(by)) }

    /** Somebody moves the map by hand (px). */
    fun push(x: Float, y: Float) { follows = false; map?.scrollBy(-x, -y) }

    fun pinch(factor: Float) { if (factor > 0) nearer(log2(factor.toDouble())) }

    /** Back to the car. */
    fun center() { follows = true; closer = 0.0 }

    /** The whole way from above. */
    fun overview() {
        val r = state.route ?: return
        follows = false
        car.visibility = View.GONE
        val b = LatLngBounds.Builder().apply { r.points.forEachIndexed { i, p -> if (i % 20 == 0 || i == r.points.lastIndex) include(LatLng(p.lat, p.lon)) } }.build()
        val f = free ?: Rect(0, 0, width, height)
        val air = dp(32)
        map?.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().bearing(0.0).tilt(0.0).padding(0.0, 0.0, 0.0, 0.0).build()))
        map?.moveCamera(CameraUpdateFactory.newLatLngBounds(b, f.left + air, f.top + air, width - f.right + air, height - f.bottom + air))
    }

    private companion object {
        const val FPS = 30
        const val TILT = 54.0
        const val CAR_DP = 84
        /** Where the car stands, a part of the height. */
        const val CAR_Y = 0.72f
        const val GUESS_SEC = 1.6
        const val JUMP_KM = 0.15
        const val CATCH_UP = 0.9
        const val AHEAD_KM = 0.025
    }
}

/** What lies over the map at the right: level, range and speed; and, while this is a test, how well the map runs. */
@SuppressLint("ViewConstructor")
internal class Hud(ctx: Context, dark: Boolean) : View(ctx) {
    var state = NaviState()
    var room: Rect? = null
    private val p = if (dark) DarkPalette else LightPalette
    private val card = if (dark) 0xEB1E2126.toInt() else 0xEBFFFFFF.toInt()
    private val green = if (dark) p.green.toArgb() else 0xFF2A8F52.toInt()
    private val d = resources.displayMetrics.density
    private val q = Paint(Paint.ANTI_ALIAS_FLAG)
    private val power = ctx.getSystemService(PowerManager::class.java)
    private var since = 0L
    private var count = 0
    private var fps = 0
    private var heat = ""
    /** Kept for a look after the drive. */
    private var least = Int.MAX_VALUE

    /** The map has drawn one more frame. Called on the thread that draws. */
    fun frame() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (since == 0L) since = now
        count++
        if (now - since < 2000) return
        fps = (count * 1000 / (now - since)).toInt(); least = minOf(least, fps); count = 0; since = now
        val warm = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        heat = (if (warm > 0) " · ${warm / 10} °C" else "") + if (android.os.Build.VERSION.SDK_INT >= 29 && (power?.currentThermalStatus ?: 0) > 1) " !" else ""
        postInvalidate()
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) {
        q.reset(); q.isAntiAlias = true; q.color = color; q.textSize = size * d; q.textAlign = align
        q.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(s, x, y, q)
    }

    private fun box(c: Canvas, r: RectF, round: Float, color: Int) { q.reset(); q.isAntiAlias = true; q.color = color; c.drawRoundRect(r, round * d, round * d, q) }

    /** As on the road: a red ring with the number, or the sign that lifts all limits. */
    private fun limit(c: Canvas, x: Float, y: Float, r: Float, kmh: Int) {
        q.reset(); q.isAntiAlias = true; q.color = 0xFFFFFFFF.toInt(); c.drawCircle(x, y, r, q)
        q.style = Paint.Style.STROKE
        if (kmh == Limits.NONE) {
            q.color = 0xFF55585C.toInt(); q.strokeWidth = 1.5f * d; c.drawCircle(x, y, r - d, q)
            q.strokeWidth = 2 * d
            for (i in -2..2) { val o = i * 3.2f * d; c.drawLine(x - r * 0.55f + o, y + r * 0.55f + o * 0.6f, x + r * 0.55f + o, y - r * 0.55f + o * 0.6f, q) }
            return
        }
        q.color = 0xFFC8102E.toInt(); q.strokeWidth = 5 * d; c.drawCircle(x, y, r - 2.5f * d, q)
        text(c, Fmt.n(Units.dist(kmh.toDouble())), x, y + 7 * d, if (kmh > 99 && !Units.miles) 17f else 20f, 0xFF111111.toInt(), bold = true)
    }

    override fun onDraw(c: Canvas) {
        val r = room?.let { RectF(it) } ?: RectF(0f, 0f, width.toFloat(), height.toFloat())
        val ink = p.text.toArgb(); val muted = p.muted.toArgb()
        val edge = 10 * d
        var low = r.bottom - edge
        // The speed, only while the position is fresh.
        val speed = state.fix?.speed?.takeIf { !state.noGps }
        if (speed != null) {
            val b = RectF(r.right - edge - 62 * d, low - 50 * d, r.right - edge, low)
            box(c, b, 12f, card)
            val fast = state.limit?.let { it != Limits.NONE && speed * 3.6 > it + 3 } == true
            text(c, Fmt.n(Units.dist(speed * 3.6)), b.centerX(), b.top + 27 * d, 24f, if (fast) p.red.toArgb() else ink, bold = true)
            text(c, Units.distance.speed, b.centerX(), b.top + 42 * d, 11f, muted)
            state.limit?.let { limit(c, b.left - 8 * d - 25 * d, b.centerY(), 25 * d, it) }
            low = b.top - 8 * d
        }
        val level = state.level
        if (level != null) {
            val b = RectF(r.right - edge - 108 * d, low - 82 * d, r.right - edge, low)
            box(c, b, 12f, card)
            val bar = RectF(b.left + 14 * d, b.top + 9 * d, b.right - 14 * d, b.top + 24 * d)
            box(c, bar, 8f, if (p.dark) 0xFF3A3F47.toInt() else 0xFFD5D9DF.toInt())
            val fill = RectF(bar.left, bar.top, bar.left + maxOf(bar.height(), bar.width() * (level / 100).toFloat().coerceIn(0f, 1f)), bar.bottom)
            box(c, fill, 8f, green)
            q.reset(); q.isAntiAlias = true; q.color = card or 0xFF000000.toInt(); c.drawCircle(fill.right - bar.height() / 2, bar.centerY(), 3 * d, q)
            text(c, Fmt.pct(level), b.centerX(), b.top + 52 * d, 25f, green, bold = true)
            text(c, Fmt.approx(true, Fmt.km(state.rangeKm)), b.centerX(), b.top + 71 * d, 13f, muted)
        }
        // Small things along the lower and the upper edge.
        text(c, "© OpenMapTiles  © OpenStreetMap", 5 * d, height - 5 * d, 9f, muted, align = Paint.Align.LEFT)
        val note = listOfNotNull(
            context.getString(R.string.navi_test), if (state.noGps) context.getString(R.string.navi_no_gps) else null,
            if (fps > 0) "$fps/s (≥ $least)$heat" else null,
        ).joinToString(" · ")
        q.reset(); q.textSize = 11 * d
        val wide = q.measureText(note) + 16 * d
        val mid = (r.left + r.right) / 2
        val b = RectF(mid - wide / 2, r.top + 4 * d, mid + wide / 2, r.top + 22 * d)
        box(c, b, 9f, card)
        text(c, note, mid, b.bottom - 5.5f * d, 11f, if (state.noGps) p.red.toArgb() else muted)
    }
}
