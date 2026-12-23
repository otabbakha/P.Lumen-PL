package app.plumen.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.plumen.BuildConfig
import app.plumen.R
import app.plumen.domain.DayPlan
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import java.io.File

private var osmReady = false

/**
 * Dark mode: tiles inverted and dimmed so the map sits calmly on the dark sheet. The hue is turned
 * by 180° as well, so woods stay green and water blue; the last column adds a slight blue tint.
 */
internal val DARK_MATRIX = floatArrayOf(
    0.4305f, -1.0725f, -0.108f, 0f, 215f,
    -0.3195f, -0.3225f, -0.108f, 0f, 220f,
    -0.3195f, -1.0725f, 0.642f, 0f, 228f,
    0f, 0f, 0f, 1f, 0f,
)
internal val DARK_TILES = android.graphics.ColorMatrixColorFilter(DARK_MATRIX)

/** OpenStreetMap needs a user agent and a place for its tile cache; no account, no key. */
internal fun setUpOsm(ctx: Context) {
    if (osmReady) return
    val c = Configuration.getInstance()
    c.load(ctx, ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    c.userAgentValue = "P.Lumen/" + BuildConfig.VERSION_NAME
    c.osmdroidBasePath = File(ctx.cacheDir, "osm")
    c.osmdroidTileCache = File(ctx.cacheDir, "osm/tiles")
    osmReady = true
}

internal fun dot(ctx: Context, sizeDp: Int, fill: Int, stroke: Int, strokeDp: Float) = GradientDrawable().apply {
    val d = ctx.resources.displayMetrics.density
    shape = GradientDrawable.OVAL
    setColor(fill)
    setStroke((strokeDp * d).toInt(), stroke)
    setSize((sizeDp * d).toInt(), (sizeDp * d).toInt())
}

/** One part of a trip on the map: along the [road], or a straight line between two places. */
data class DayLine(val points: List<DayPlan.Point>, val road: Boolean)

/** The way of one shown trip over its stops; [id] is that of its first part. */
data class DayRoute(val id: Long, val lines: List<DayLine>)

/** A place of the day with its name, once it is known. */
data class DayStop(val at: DayPlan.Point, val name: String?)

private fun DayPlan.Point.geo() = GeoPoint(lat, lon)

/**
 * Dots with their names in small fields. A name goes to the side with more room and is shortened
 * there when it does not fit; it is left out where it would cover another one or [keep].
 */
private class StopsOverlay(
    private val stops: List<DayStop>, private val dot: Int, private val ink: Int, private val paper: Int, private val dp: Float, sp: Float,
    /** Places of the map with something on top of them, from its width and height. */
    private val keep: (Float, Float) -> List<RectF>,
) : Overlay() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * sp; color = ink }
    private val field = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; alpha = 217 }

    override fun draw(c: Canvas, projection: Projection) {
        val at = stops.map { projection.toPixels(it.at.geo(), null) }
        val width = projection.width.toFloat()
        val taken = at.mapTo(mutableListOf()) { RectF(it.x - 7f * dp, it.y - 7f * dp, it.x + 7f * dp, it.y + 7f * dp) }
        taken += keep(width, projection.height.toFloat())
        at.forEach {
            fill.color = paper; c.drawCircle(it.x.toFloat(), it.y.toFloat(), 8f * dp, fill)
            fill.color = dot; c.drawCircle(it.x.toFloat(), it.y.toFloat(), 6f * dp, fill)
        }
        val high = text.descent() - text.ascent() + 6f * dp
        val pad = 7f * dp
        stops.forEachIndexed { i, s ->
            val name = s.name ?: return@forEachIndexed
            val (x, y) = at[i].x.toFloat() to at[i].y.toFloat()
            if (x < 0 || x > width) return@forEachIndexed
            val full = minOf(text.measureText(name) + 2 * pad, width * 0.45f)
            val gap = 10f * dp; val edge = 4f * dp
            val roomRight = width - edge - (x + gap); val roomLeft = x - gap - edge
            // The room of a side, at least enough for a few letters.
            fun right() = minOf(full, roomRight).takeIf { it >= minOf(full, 48f * dp) }?.let { RectF(x + gap, y - high / 2, x + gap + it, y + high / 2) }
            fun left() = minOf(full, roomLeft).takeIf { it >= minOf(full, 48f * dp) }?.let { RectF(x - gap - it, y - high / 2, x - gap, y + high / 2) }
            val sides = if (roomRight >= full || roomRight >= roomLeft) listOf(right(), left()) else listOf(left(), right())
            val r = sides.filterNotNull().firstOrNull { side -> taken.none { RectF.intersects(it, side) } } ?: return@forEachIndexed
            taken += r
            c.drawRoundRect(r, high / 2, high / 2, field)
            val shown = TextUtils.ellipsize(name, text, r.width() - 2 * pad + 1f, TextUtils.TruncateAt.END).toString()
            c.drawText(shown, r.left + pad, y - (text.ascent() + text.descent()) / 2, text)
        }
    }
}

/** The lines of the picked trip while they draw themselves: how much is there, and what to draw. */
private class Drawing {
    var key: Any? = null
    var part = 1f
    var lines: List<Pair<Polyline, List<GeoPoint>>> = emptyList()

    fun show() = lines.forEach { (line, points) ->
        line.setPoints(if (part >= 1f) points else points.subList(0, (points.size * part).toInt().coerceIn(2, points.size)))
    }
}

/**
 * OpenStreetMap of a day: its places, and a grey line for each trip; the [selected] one in the
 * active colour and the others paler. The car only reports where a trip starts and ends: the lines
 * follow calculated roads, and are straight and dotted where none is known. Not [interactive]: the
 * whole map is one tap target. [hint] stands in a small field at the bottom left.
 */
@Composable
fun DayMap(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, modifier: Modifier = Modifier, hint: String? = null, interactive: Boolean = false, onClick: () -> Unit = {}) {
    val p = P.c
    val ctx = LocalContext.current
    val dark = p.dark
    val map = remember {
        setUpOsm(ctx)
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(interactive)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0; maxZoomLevel = 19.0
        }
    }
    DisposableEffect(map) { onDispose { map.onDetach() } }
    val places = stops.map { it.at }
    val box = remember(places, routes) {
        val all = places + routes.flatMap { r -> r.lines.flatMap { it.points } }
        if (places.size < 2) null else BoundingBox(all.maxOf { it.lat }, all.maxOf { it.lon }, all.minOf { it.lat }, all.minOf { it.lon })
    }
    // The whole day in view, also when a further place or a road that leads further out comes in.
    LaunchedEffect(places, box?.toString()) {
        fun show() {
            if (box != null) map.zoomToBoundingBox(box.increaseByScale(1.5f), false)
            else places.firstOrNull()?.let { map.controller.setZoom(15.0); map.controller.setCenter(it.geo()) }
        }
        if (map.isLayoutOccurred) show() else map.addOnFirstLayoutListener { _, _, _, _, _ -> show() }
    }
    // A picked trip draws itself along its roads, also when they come in later.
    val drawing = remember { Drawing() }
    val drawn = routes.firstOrNull { it.id == selected }?.let { r -> r.id to r.lines.count { it.road } }
    LaunchedEffect(drawn) {
        if (drawn == null || drawn.second == 0) return@LaunchedEffect
        animate(0f, 1f, animationSpec = tween(700, easing = FastOutSlowInEasing)) { v, _ -> drawing.part = v; drawing.show(); map.invalidate() }
    }
    var foot by remember { mutableStateOf(0) }
    val bottom = foot.toFloat()
    val active = p.active
    val paper = p.card
    val ink = p.text
    Box(modifier) {
        AndroidView({ map }, Modifier.fillMaxSize()) { m ->
            val metrics = ctx.resources.displayMetrics
            val d = metrics.density
            m.overlayManager.tilesOverlay.setColorFilter(if (dark) DARK_TILES else null)
            m.overlays.clear()
            if (drawing.key != drawn) { drawing.key = drawn; drawing.part = if (drawn != null && drawn.second > 0) 0f else 1f }
            val moving = mutableListOf<Pair<Polyline, List<GeoPoint>>>()
            routes.sortedBy { it.id == selected }.forEach { r ->
                val on = r.id == selected
                r.lines.filter { it.points.size > 1 }.forEach { part ->
                    // As a path, so that dots and pale lines come out even.
                    val line = Polyline(m, true).apply {
                        outlinePaint.color = (if (on) active else Color(0xFF8A9099).copy(alpha = if (selected != null) 0.4f else 1f)).toArgb()
                        outlinePaint.strokeWidth = (if (on) 5f else if (part.road) 3.5f else 3f) * d
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                        if (!part.road) outlinePaint.pathEffect = DashPathEffect(floatArrayOf(1f * d, (if (on) 9f else 7f) * d), 0f)
                        setOnClickListener { _, _, _ -> false }
                    }
                    val points = part.points.map { it.geo() }
                    if (on && part.road) moving += line to points else line.setPoints(points)
                    m.overlays.add(line)
                }
            }
            drawing.lines = moving
            drawing.show()
            m.overlays.add(StopsOverlay(stops, Color(0xFF8A919C).toArgb(), ink.toArgb(), paper.toArgb(), d, d * ctx.resources.configuration.fontScale) { w, h ->
                // The button at the top right and the line at the bottom.
                listOfNotNull(RectF(w - 46f * d, 0f, w, 46f * d).takeIf { !interactive }, RectF(0f, h - bottom, w, h))
            })
            m.invalidate()
        }
        if (!interactive) {
            // Catches every tap so the small map does not move inside the page.
            val none = remember { MutableInteractionSource() }
            Box(Modifier.fillMaxSize().clickable(interactionSource = none, indication = null, onClick = onClick))
        }
        // Both in one row, whose place the names keep free.
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().onSizeChanged { foot = it.height }.padding(start = 8.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) {
                if (hint != null) Txt(
                    hint, size = 11, color = p.muted,
                    modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(8.dp)).background(p.card.copy(alpha = 0.88f)).padding(horizontal = 8.dp, vertical = 1.dp),
                )
            }
            MapCredit(links = interactive)
        }
    }
}

/**
 * Required credit for the map data. With [links] it opens the licence page, and "Fix the map" the
 * page to report a mistake; both are asked for by the OpenStreetMap services. No position is sent.
 */
@Composable
internal fun MapCredit(modifier: Modifier = Modifier, links: Boolean = true) {
    val ctx = LocalContext.current
    val ink = Color(0xFF4A505A)
    fun open(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    Row(modifier.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.75f))) {
        val space = if (links) Modifier.padding(horizontal = 6.dp, vertical = 6.dp) else Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        Txt("© OpenStreetMap", size = 9, color = ink, maxLines = 1, modifier = (if (links) Modifier.clickable(role = Role.Button) { open("https://www.openstreetmap.org/copyright") } else Modifier).then(space))
        if (links) Txt(stringResource(R.string.fix_map), size = 9, color = ink, maxLines = 1, modifier = Modifier.clickable(role = Role.Button) { open("https://www.openstreetmap.org/fixthemap") }.then(space))
    }
}

/** The same map over the whole screen, movable and zoomable. */
@Composable
fun DayMapDialog(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, hint: String?, onDismiss: () -> Unit) {
    val p = P.c
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(p.background)) {
            DayMap(routes, stops, selected, Modifier.fillMaxSize().navigationBarsPadding(), hint, interactive = true)
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(44.dp).clip(CircleShape)
                    .background(p.card).border(1.5.dp, p.border, CircleShape).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.close, null, tint = p.text, modifier = Modifier.size(20.dp)) }
        }
    }
}
