package app.plumen.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.plumen.BuildConfig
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

/** The way of one shown trip over its stops; [id] is that of its first part. */
data class DayRoute(val id: Long, val points: List<DayPlan.Point>)

/** A place of the day with its name, once it is known. */
data class DayStop(val at: DayPlan.Point, val name: String?)

private fun DayPlan.Point.geo() = GeoPoint(lat, lon)

/** Dots with their names. A name goes to the side with more room, and is left out where it would cover another one. */
private class StopsOverlay(private val stops: List<DayStop>, private val dot: Int, private val ink: Int, private val paper: Int, private val dp: Float, sp: Float) : Overlay() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f * sp }
    private val halo = Paint(text).apply { style = Paint.Style.STROKE; strokeWidth = 3f * dp; strokeJoin = Paint.Join.ROUND; color = paper }

    override fun draw(c: Canvas, projection: Projection) {
        val at = stops.map { projection.toPixels(it.at.geo(), null) }
        val taken = at.mapTo(mutableListOf()) { RectF(it.x - 7f * dp, it.y - 7f * dp, it.x + 7f * dp, it.y + 7f * dp) }
        at.forEach {
            fill.color = paper; c.drawCircle(it.x.toFloat(), it.y.toFloat(), 8f * dp, fill)
            fill.color = dot; c.drawCircle(it.x.toFloat(), it.y.toFloat(), 6f * dp, fill)
        }
        text.color = ink
        val half = (text.descent() - text.ascent()) / 2
        stops.forEachIndexed { i, s ->
            val name = s.name?.let { if (it.length > 28) it.take(27) + "…" else it } ?: return@forEachIndexed
            val (x, y) = at[i].x.toFloat() to at[i].y.toFloat()
            val w = text.measureText(name)
            val right = RectF(x + 11f * dp, y - half, x + 11f * dp + w, y + half)
            val left = RectF(x - 11f * dp - w, y - half, x - 11f * dp, y + half)
            val sides = if (x > projection.screenRect.width() / 2f) listOf(left, right) else listOf(right, left)
            val r = sides.firstOrNull { side -> taken.none { RectF.intersects(it, side) } } ?: return@forEachIndexed
            taken += r
            val base = y - (text.ascent() + text.descent()) / 2
            c.drawText(name, r.left, base, halo)
            c.drawText(name, r.left, base, text)
        }
    }
}

/**
 * OpenStreetMap of a day: its places, and a grey line for each trip; the [selected] one in the
 * active colour and the others paler. The car only reports where a trip starts and ends, so a
 * line connects the points and is not the road. Not [interactive]: the whole map is one tap target.
 */
@Composable
fun DayMap(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, modifier: Modifier = Modifier, interactive: Boolean = false, onClick: () -> Unit = {}) {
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
    val points = remember(stops.map { it.at }) { stops.map { it.at.geo() } }
    // The whole day in view, also when a further place comes in.
    LaunchedEffect(points) {
        fun show() {
            if (points.size == 1) { map.controller.setZoom(15.0); map.controller.setCenter(points[0]) }
            else if (points.size > 1) map.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(points).increaseByScale(1.5f), false)
        }
        if (map.isLayoutOccurred) show() else map.addOnFirstLayoutListener { _, _, _, _, _ -> show() }
    }
    val active = p.active
    val paper = p.card
    val ink = p.text
    Box(modifier) {
        AndroidView({ map }, Modifier.fillMaxSize()) { m ->
            val metrics = ctx.resources.displayMetrics
            m.overlayManager.tilesOverlay.setColorFilter(if (dark) DARK_TILES else null)
            m.overlays.clear()
            routes.filter { it.points.size > 1 }.sortedBy { it.id == selected }.forEach { r ->
                val on = r.id == selected
                m.overlays.add(Polyline(m).apply {
                    setPoints(r.points.map { it.geo() })
                    outlinePaint.color = (if (on) active else Color(0xFF8A9099).copy(alpha = if (selected != null) 0.45f else 1f)).toArgb()
                    outlinePaint.strokeWidth = (if (on) 5f else 3.5f) * metrics.density
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    isGeodesic = true
                    setOnClickListener { _, _, _ -> false }
                })
            }
            m.overlays.add(StopsOverlay(stops, Color(0xFF8A919C).toArgb(), ink.toArgb(), paper.toArgb(), metrics.density, metrics.density * ctx.resources.configuration.fontScale))
            m.invalidate()
        }
        if (!interactive) {
            // Catches every tap so the small map does not move inside the page.
            val none = remember { MutableInteractionSource() }
            Box(Modifier.fillMaxSize().clickable(interactionSource = none, indication = null, onClick = onClick))
        }
        // Required credit for the map data.
        androidx.compose.material3.Text(
            "© OpenStreetMap contributors", fontSize = androidx.compose.ui.unit.TextUnit(9f, androidx.compose.ui.unit.TextUnitType.Sp),
            color = Color(0xFF5D636D),
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

/** The same map over the whole screen, movable and zoomable. */
@Composable
fun DayMapDialog(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, onDismiss: () -> Unit) {
    val p = P.c
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(p.background)) {
            DayMap(routes, stops, selected, Modifier.fillMaxSize().navigationBarsPadding(), interactive = true)
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(44.dp).clip(CircleShape)
                    .background(p.card).border(1.5.dp, p.border, CircleShape).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.close, null, tint = p.text, modifier = Modifier.size(20.dp)) }
        }
    }
}
