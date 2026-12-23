package app.plumen.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.car.Charger
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.ListRow
import app.plumen.ui.P
import app.plumen.ui.SectionLabel
import app.plumen.ui.Txt
import app.plumen.ui.mapGround
import app.plumen.ui.rememberAnimationsOff
import kotlin.math.roundToInt

private val BUTTON = 48.dp
private val INK = Color(0xFF15181C)

/** The number on the button. */
internal fun chargerCount(n: Int) = if (n > 99) "99+" else "$n"

/**
 * Round button with the number of chargers nearby. It grows into their list and back; its lower
 * right corner stays where it is. [list] null: still searching. A tap in the list calls [onPick].
 */
@Composable
internal fun ChargerButton(
    list: List<Charger>?, failed: Boolean, picked: Charger?, open: Boolean, maxList: Dp,
    onOpen: (Boolean) -> Unit, onRetry: () -> Unit, onPick: (Charger) -> Unit,
) {
    val p = P.c
    val grown by animateFloatAsState(if (open) 1f else 0f, tween(if (rememberAnimationsOff()) 0 else 450, easing = FastOutSlowInEasing), label = "chargers")
    Box(contentAlignment = Alignment.BottomEnd) {
        val shape = RoundedCornerShape(24.dp - 4.dp * grown)
        Layout(
            content = {
                Box(Modifier.graphicsLayer { alpha = ((grown - 0.3f) / 0.7f).coerceIn(0f, 1f) }) {
                    if (open || grown > 0f) ChargerList(list, failed, picked, maxList, { onOpen(false) }, onRetry, onPick)
                }
                Box(Modifier.graphicsLayer { alpha = (1 - grown * 3).coerceAtLeast(0f) }) { if (grown < 0.4f) Count(list, failed) { onOpen(true) } }
            },
            modifier = Modifier.clip(shape).background(p.card).border(1.5.dp, lerp(p.active, p.border, grown), shape),
        ) { parts, limits ->
            val small = BUTTON.roundToPx()
            val wide = minOf(362.dp.roundToPx(), limits.maxWidth)
            val panel = parts[0].measure(Constraints(minWidth = wide, maxWidth = wide))
            val count = parts[1].measure(Constraints.fixed(small, small))
            val w = small + ((wide - small) * grown).roundToInt()
            val h = small + ((panel.height - small) * grown).roundToInt().coerceAtLeast(0)
            layout(w, h) {
                panel.place(w - panel.width, h - panel.height)
                count.place(w - small, h - small)
            }
        }
        // Half outside the ring, so it is not part of what is clipped.
        if (grown < 1f) Bolt(Modifier.offset(3.dp, -(BUTTON - 19.dp)).size(22.dp).graphicsLayer { alpha = 1 - grown; scaleX = 1 - 0.4f * grown; scaleY = scaleX })
    }
}

/** Grey while searching and for none, red with "!" when the search failed, else green. */
@Composable
private fun Count(list: List<Charger>?, failed: Boolean, onClick: () -> Unit) {
    val p = P.c
    val searching = list == null && !failed
    val none = list?.isEmpty() == true
    val green = if (p.dark) p.green else Color(0xFF3FBF6F)
    val fill by animateColorAsState(if (failed) (if (p.dark) p.red else Color(0xFFD93F36)) else if (searching || none) p.border else green, tween(300), label = "fill")
    val name = stringResource(R.string.map_nearby)
    val says = when { failed -> stringResource(R.string.map_nearby_failed); searching -> name; else -> "$name: ${list.orEmpty().size}" }
    Box(Modifier.fillMaxSize().clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = says }, contentAlignment = Alignment.Center) {
        // Edge 1.5 dp, then 2 dp free.
        Canvas(Modifier.fillMaxSize()) { drawCircle(fill, size.minDimension / 2 - 3.5.dp.toPx()) }
        if (searching) Turning(green)
        else {
            val text = if (failed) "!" else chargerCount(list.orEmpty().size)
            // Has to fit into the circle, whatever the text size of the phone.
            val size = with(LocalDensity.current) { (if (text.length > 2) 13.dp else 15.5.dp).toSp() }
            Text(text, fontSize = size, fontWeight = FontWeight.Bold, color = if (failed) Color.White else if (none) p.muted else INK, maxLines = 1, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

/** An arc that runs around in the gap between edge and circle. */
@Composable
private fun Turning(color: Color) {
    val turn by rememberInfiniteTransition(label = "search").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "turn")
    Canvas(Modifier.fillMaxSize().padding(2.5.dp)) { rotate(turn) { drawArc(color, 0f, 180f, false, style = Stroke(2.dp.toPx())) } }
}

@Composable
private fun Bolt(modifier: Modifier) {
    val p = P.c
    val bolt = remember { PathParser().parsePathString("M2.2 -10 L-7 2 L-0.8 2 L-2.2 10 L7 -2 L0.8 -2Z").toPath() }
    Canvas(modifier) { drawBolt(bolt, p.active, Color(mapGround(p.dark))) }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBolt(bolt: Path, color: Color, edge: Color) {
    translate(size.width / 2, size.height / 2) {
        scale(size.width / 24f, androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(bolt, edge, style = Stroke(4f, join = StrokeJoin.Round))
            drawPath(bolt, color)
        }
    }
}

@Composable
private fun ChargerList(list: List<Charger>?, failed: Boolean, picked: Charger?, maxList: Dp, onClose: () -> Unit, onRetry: () -> Unit, onPick: (Charger) -> Unit) {
    val p = P.c
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionLabel(stringResource(R.string.map_nearby)) }
            Box(
                Modifier.size(32.dp).clip(CircleShape).border(1.5.dp, p.border, CircleShape).clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.close, stringResource(R.string.close), tint = p.muted, modifier = Modifier.size(16.dp)) }
        }
        when {
            failed -> ListRow(Ic.refresh, stringResource(R.string.map_nearby_failed), sub = stringResource(R.string.map_nearby_retry), chevron = false, onClick = onRetry)
            list == null -> Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { app.plumen.ui.DotSpinner(22.dp, p.gold) }
            list.isEmpty() -> Txt(stringResource(R.string.map_nearby_none), size = 14, color = p.muted, modifier = Modifier.padding(vertical = 12.dp))
            else -> {
                val at = rememberLazyListState()
                // One picked on the map is in view.
                LaunchedEffect(picked) {
                    val i = list.indexOf(picked)
                    val seen = at.layoutInfo.visibleItemsInfo
                    if (i >= 0 && (seen.isEmpty() || i !in seen.first().index..seen.last().index)) at.scrollToItem(i)
                }
                LazyColumn(Modifier.heightIn(max = maxList), at) {
                    itemsIndexed(list) { i, c ->
                        if (i > 0) Divider()
                        val on = c == picked
                        val shape = RoundedCornerShape(12.dp)
                        val frame by animateColorAsState(p.active.copy(alpha = if (on) 1f else 0f), tween(250), label = "frame")
                        val fill by animateColorAsState(p.active.copy(alpha = if (on) 0.1f else 0f), tween(250), label = "fill")
                        Box(Modifier.padding(vertical = 2.dp).clip(shape).background(fill).border(1.5.dp, frame, shape).padding(horizontal = 6.dp)) {
                            ListRow(
                                if (c.preferred) Ic.star else Ic.bolt, c.name, sub = Fmt.km(c.distanceKm, 1),
                                value = c.maxKw?.let { Fmt.n(it) + " kW" },
                            ) { onPick(c) }
                        }
                    }
                }
            }
        }
    }
}
