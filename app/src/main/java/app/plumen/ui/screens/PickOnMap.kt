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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.plumen.R
import app.plumen.ui.Card
import app.plumen.ui.Fmt
import app.plumen.ui.Found
import app.plumen.ui.Ic
import app.plumen.ui.MapPoint
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Places
import app.plumen.ui.Txt
import app.plumen.ui.VectorMap
import app.plumen.ui.rememberMapState
import kotlinx.coroutines.delay

/**
 * Full-screen map to choose a point: the pin stays in the middle and the map moves under it.
 * Shows the place name (street and town) and the coordinates; "Use this point" hands it back.
 */
@Composable
internal fun PickOnMapDialog(title: String, startLat: Double, startLon: Double, startZoom: Double = 16.0, onDismiss: () -> Unit, onPick: (Found) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    var center by remember { mutableStateOf(MapPoint(startLat, startLon)) }
    var place by remember { mutableStateOf<String?>(null) }
    val map = rememberMapState()
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(map.ready) { if (map.ready && !placed) { map.show(center, startZoom); placed = true } }
    LaunchedEffect(map.rests) { if (placed) map.center?.let { center = it } }
    // Street and town under the pin, once the map rests (OpenStreetMap allows one lookup per second).
    LaunchedEffect(center) {
        place = null
        delay(700)
        place = Places.name(ctx, center.lat, center.lon)
    }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(p.background)) {
            VectorMap(map, emptyList(), emptyList(), Modifier.fillMaxSize())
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
            app.plumen.ui.MapCredit(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 76.dp, end = 12.dp))
            Card(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).fillMaxWidth(), padding = 14.dp) {
                val coords = Fmt.coords(center.lat, center.lon)
                Txt(place?.let { stringResource(R.string.map_near, it) } ?: coords, size = 16, weight = FontWeight.Medium, maxLines = 2)
                Txt(coords, size = 13, color = p.muted)
                Spacer(Modifier.height(12.dp))
                PButton(stringResource(R.string.pick_use_point), Modifier.fillMaxWidth(), icon = Ic.check, selected = true) {
                    onPick(Found(place ?: coords, "", center.lat, center.lon))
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
