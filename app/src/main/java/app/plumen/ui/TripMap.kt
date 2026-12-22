package app.plumen.ui

import android.content.Context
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
import app.plumen.domain.TripGroup
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

/** Start, every stop and the end of a (merged) trip; empty when the car sent no positions. */
fun tripPoints(g: TripGroup): List<GeoPoint> = buildList {
    val f = g.first
    if (f.startLat != null && f.startLon != null) add(GeoPoint(f.startLat, f.startLon))
    g.trips.forEach { t -> if (t.endLat != null && t.endLon != null) add(GeoPoint(t.endLat, t.endLon)) }
}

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

/**
 * OpenStreetMap of a trip: start (open circle), stops (small circles), end (filled dot) and a line
 * between them. The car only reports where a trip starts and ends, so the line connects the
 * points and is not the road. Not [interactive]: the whole map is one tap target.
 */
@Composable
fun TripMap(points: List<GeoPoint>, modifier: Modifier = Modifier, interactive: Boolean = false, onClick: (() -> Unit)? = null) {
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
    Box(modifier) {
        AndroidView({ map }, Modifier.fillMaxSize()) { m ->
            m.overlayManager.tilesOverlay.setColorFilter(if (dark) DARK_TILES else null)
            m.overlays.clear()
            if (points.size > 1) {
                m.overlays.add(Polyline(m).apply {
                    setPoints(points)
                    outlinePaint.color = Color(0xFF3D8FE0).toArgb()
                    outlinePaint.strokeWidth = 5f * ctx.resources.displayMetrics.density
                    outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                    isGeodesic = true
                    setOnClickListener { _, _, _ -> false }
                })
            }
            val ink = (if (dark) Color(0xFFE6E8EB) else Color(0xFF1A1D22)).toArgb()
            val paper = (if (dark) Color(0xFF1A1D22) else Color.White).toArgb()
            points.forEachIndexed { i, pt ->
                val icon = when (i) {
                    0 -> dot(ctx, 16, paper, ink, 3f)
                    points.lastIndex -> dot(ctx, 16, ink, paper, 3.5f)
                    else -> dot(ctx, 11, paper, Color(0xFF8A919C).toArgb(), 2.5f)
                }
                m.overlays.add(Marker(m).apply {
                    position = pt; this.icon = icon
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setInfoWindow(null)
                    setOnMarkerClickListener { _, _ -> onClick?.invoke(); true }
                })
            }
            val distinct = points.distinct()
            m.addOnFirstLayoutListener { v, _, _, _, _ ->
                val mv = v as MapView
                if (distinct.size == 1) { mv.controller.setZoom(15.0); mv.controller.setCenter(distinct[0]) }
                else if (distinct.size > 1) mv.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(distinct).increaseByScale(1.35f), false)
            }
            m.invalidate()
        }
        if (!interactive) {
            // Catches every tap so the small map does not move inside the sheet.
            val none = remember { MutableInteractionSource() }
            Box(Modifier.fillMaxSize().clickable(interactionSource = none, indication = null) { onClick?.invoke() })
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
fun TripMapDialog(points: List<GeoPoint>, onDismiss: () -> Unit) {
    val p = P.c
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(p.background)) {
            TripMap(points, Modifier.fillMaxSize().navigationBarsPadding(), interactive = true)
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(44.dp).clip(CircleShape)
                    .background(p.card).border(1.5.dp, p.border, CircleShape).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.close, null, tint = p.text, modifier = Modifier.size(20.dp)) }
        }
    }
}
