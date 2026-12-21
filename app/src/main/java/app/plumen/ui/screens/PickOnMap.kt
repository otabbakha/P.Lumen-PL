package app.plumen.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.plumen.R
import app.plumen.ui.Card
import app.plumen.ui.DARK_TILES
import app.plumen.ui.Fmt
import app.plumen.ui.Found
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Places
import app.plumen.ui.Txt
import app.plumen.ui.setUpOsm
import kotlinx.coroutines.delay
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView

/**
 * Full-screen map to choose a point: the pin stays in the middle and the map moves under it.
 * Shows the place name (street and town) and the coordinates; "Use this point" hands it back.
 */
@Composable
internal fun PickOnMapDialog(title: String, startLat: Double, startLon: Double, startZoom: Double = 17.0, onDismiss: () -> Unit, onPick: (Found) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    var center by remember { mutableStateOf(GeoPoint(startLat, startLon)) }
    var place by remember { mutableStateOf<String?>(null) }
    val map = remember {
        setUpOsm(ctx)
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0; maxZoomLevel = 19.0
            controller.setZoom(startZoom)
            controller.setCenter(GeoPoint(startLat, startLon))
            addMapListener(DelayedMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean { center = GeoPoint(mapCenter.latitude, mapCenter.longitude); return false }
                override fun onZoom(event: ZoomEvent?): Boolean { center = GeoPoint(mapCenter.latitude, mapCenter.longitude); return false }
            }, 300))
        }
    }
    DisposableEffect(map) { onDispose { map.onDetach() } }
    // Street and town under the pin, once the map rests (OpenStreetMap allows one lookup per second).
    LaunchedEffect(center) {
        place = null
        delay(700)
        place = Places.name(ctx, center.latitude, center.longitude)
    }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(p.background)) {
            AndroidView({ map }, Modifier.fillMaxSize()) { m -> m.overlayManager.tilesOverlay.setColorFilter(if (p.dark) DARK_TILES else null) }
            CenterPin(Modifier.align(Alignment.Center))
            Row(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp)).background(p.card).border(1.5.dp, p.border, RoundedCornerShape(24.dp))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Icon(Ic.back, stringResource(R.string.back), tint = p.text, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Txt(title, size = 15, weight = FontWeight.Medium, maxLines = 1)
                    Txt(stringResource(R.string.pick_move_map), size = 12, color = p.muted, maxLines = 1)
                }
            }
            Txt(
                "© OpenStreetMap", size = 9, color = Color(0xFF5D636D),
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 76.dp, end = 12.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 4.dp, vertical = 1.dp),
            )
            Card(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).fillMaxWidth(), padding = 14.dp) {
                val coords = Fmt.coords(center.latitude, center.longitude)
                Txt(place?.let { stringResource(R.string.map_near, it) } ?: coords, size = 16, weight = FontWeight.Medium, maxLines = 2)
                Txt(coords, size = 13, color = p.muted)
                Spacer(Modifier.height(12.dp))
                PButton(stringResource(R.string.pick_use_point), Modifier.fillMaxWidth(), icon = Ic.check, selected = true) {
                    onPick(Found(place ?: coords, "", center.latitude, center.longitude))
                }
            }
        }
    }
}

/** The gold drop pin whose tip marks the middle of the map. */
@Composable
private fun CenterPin(modifier: Modifier) {
    val p = P.c
    val pin = remember { PathParser().parsePathString(Ic.DROP_PIN).toPath() }
    // Tip at y 14.5 of 24: lift the 44 dp box so the tip sits on the centre.
    Canvas(modifier.size(44.dp).offset(y = (-(14.5f / 24f - 0.5f) * 44f).dp)) {
        val u = size.width / 24f
        scale(u, u, pivot = Offset.Zero) {
            drawPath(pin, p.gold)
            drawCircle(Color(0xFF121418), 1.6f, Offset(12f, 7.6f))
        }
    }
}
