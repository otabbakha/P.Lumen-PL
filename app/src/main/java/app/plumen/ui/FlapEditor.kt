package app.plumen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import kotlin.math.roundToInt

private enum class FlapMode { EDIT, CHECK, SAVED }

/**
 * Marks the charging flap on the charging picture. Step 1: tap the picture or hold and drag the gold
 * frame to the flap; the area under the frame is shown enlarged. Step 2: tap 4 to 8 points on the
 * flap's edge (4 for a square flap, more for round or bevelled ones) and drag them into place.
 * "Apply" shows recess and plug; "Save" keeps the points ([onSave], "x,y;…" as fractions), "Back"
 * returns to the points. A saved flap can be edited again.
 */
@Composable
fun FlapEditor(url: String, saved: String, onSave: (String) -> Unit) {
    val p = P.c
    val savedPts = remember(saved) { parseFlap(saved) }
    var pts by remember(url) { mutableStateOf(savedPts) }
    var mode by remember(url) { mutableStateOf(if (savedPts.size >= 4) FlapMode.SAVED else FlapMode.EDIT) }
    var centre by remember(url) { mutableStateOf(if (savedPts.isNotEmpty()) flapCentre(savedPts) else Offset(0.62f, 0.5f)) }
    var ratio by remember(url) { mutableFloatStateOf(2.2f) }
    val frameW = 0.16f
    val frameH = (frameW * ratio / 1.5f).coerceAtMost(0.9f)
    fun clamp(o: Offset) = Offset(o.x.coerceIn(frameW / 2, 1 - frameW / 2), o.y.coerceIn(frameH / 2, 1 - frameH / 2))
    val shown = mode != FlapMode.EDIT && pts.size >= 4

    Column {
        Txt(stringResource(R.string.flap_step1), size = 13, color = p.muted)
        Spacer(Modifier.height(8.dp))
        // ---- overview with the frame (tap, or hold and drag)
        Box {
            VehicleImage(url, null, plugged = shown, charging = true, rate = 40.0, flap = if (shown) pts else emptyList(), onRatio = { ratio = it })
            PlaceFrame(clamp(centre), frameW, frameH, Modifier.matchParentSize()) { centre = it }
        }
        Spacer(Modifier.height(12.dp))
        // ---- hint and buttons
        val hint = when {
            mode == FlapMode.CHECK -> stringResource(R.string.flap_check)
            mode == FlapMode.SAVED -> stringResource(R.string.flap_saved, pts.size)
            pts.size < 4 -> stringResource(R.string.flap_point_n, pts.size + 1)
            pts.size < 8 -> stringResource(R.string.flap_more, pts.size)
            else -> stringResource(R.string.flap_full)
        }
        Txt(hint, size = 14, color = if (mode == FlapMode.EDIT && pts.size < 4) p.gold else p.text)
        Spacer(Modifier.height(8.dp))
        // ---- enlarged area: points are set and moved here
        PointBox(
            clamp(centre), frameW, ratio, pts, max = 8, edit = mode == FlapMode.EDIT, onPoints = { pts = it },
            outline = { at ->
                val order = if (pts.size >= 3) orderedAround(pts) else pts
                Path().apply {
                    order.forEachIndexed { i, f -> val b = at(f); if (i == 0) moveTo(b.x, b.y) else lineTo(b.x, b.y) }
                    if (order.size >= 3) close()
                }
            },
        ) { VehicleImage(url, null, plugged = shown, charging = true, rate = 40.0, flap = if (shown) pts else emptyList()) }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (mode) {
                FlapMode.EDIT -> {
                    PButton(stringResource(R.string.flap_reset), Modifier.weight(1f), enabled = pts.isNotEmpty()) { pts = emptyList() }
                    PButton(stringResource(R.string.flap_apply), Modifier.weight(1f), selected = pts.size >= 4, enabled = pts.size >= 4) { mode = FlapMode.CHECK }
                }
                FlapMode.CHECK -> {
                    PButton(stringResource(R.string.back), Modifier.weight(1f)) { mode = FlapMode.EDIT }
                    PButton(stringResource(R.string.save), Modifier.weight(1f), selected = true) { onSave(flapString(pts)); mode = FlapMode.SAVED }
                }
                FlapMode.SAVED -> PButton(stringResource(R.string.flap_edit), Modifier.weight(1f)) { mode = FlapMode.EDIT }
            }
        }
    }
}

/** The gold frame around the part of a picture that [PointBox] shows enlarged: tap, or hold and drag. */
@Composable
internal fun PlaceFrame(centre: Offset, frameW: Float, frameH: Float, modifier: Modifier, onStart: (Offset) -> Unit = {}, onMove: (Offset) -> Unit) {
    val p = P.c
    val fw by rememberUpdatedState(frameW); val fh by rememberUpdatedState(frameH)
    val start by rememberUpdatedState(onStart); val move by rememberUpdatedState(onMove)
    Canvas(
        modifier
            .pointerInput(Unit) { detectTapGestures { o -> val at = Offset(o.x / size.width, o.y / size.height); start(at); move(clampTo(at, fw, fh)) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { o -> val at = Offset(o.x / size.width, o.y / size.height); start(at); move(clampTo(at, fw, fh)) }) { ch, _ ->
                    move(clampTo(Offset(ch.position.x / size.width, ch.position.y / size.height), fw, fh))
                }
            },
    ) {
        drawRoundRect(
            p.gold, Offset((centre.x - frameW / 2) * size.width, (centre.y - frameH / 2) * size.height),
            Size(frameW * size.width, frameH * size.height), CornerRadius(4.dp.toPx()), style = Stroke(2.dp.toPx()),
        )
    }
}

/**
 * The part of a [picture] around [centre], [frameW] of its width, enlarged: up to [max] points are
 * tapped and dragged into place here while [edit]. [outline] is the line they make, dashed.
 */
@Composable
internal fun PointBox(
    centre: Offset, frameW: Float, ratio: Float, pts: List<Offset>, max: Int, edit: Boolean, onPoints: (List<Offset>) -> Unit,
    outline: ((Offset) -> Offset) -> Path?, picture: @Composable () -> Unit,
) {
    val p = P.c
    // Many points need room beside each other.
    val dot = if (max > 8) 9.dp else 13.dp
    val measurer = rememberTextMeasurer()
    var dragging by remember { mutableIntStateOf(-1) }
    BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(16.dp)).background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(16.dp)),
    ) {
        val bw = constraints.maxWidth.toFloat(); val bh = constraints.maxHeight.toFloat()
        val iw = bw / frameW; val ih = iw / ratio
        val ox = bw / 2 - centre.x * iw; val oy = bh / 2 - centre.y * ih
        val toBox = { f: Offset -> Offset(ox + f.x * iw, oy + f.y * ih) }
        val toPic = { b: Offset -> Offset(((b.x - ox) / iw).coerceIn(0f, 1f), ((b.y - oy) / ih).coerceIn(0f, 1f)) }
        Box(
            Modifier.fillMaxSize().layout { m, _ ->
                val pl = m.measure(Constraints.fixedWidth(iw.roundToInt()))
                layout(bw.roundToInt(), bh.roundToInt()) { pl.place(ox.roundToInt(), oy.roundToInt()) }
            },
        ) { picture() }
        val on by rememberUpdatedState(edit); val now by rememberUpdatedState(pts); val change by rememberUpdatedState(onPoints)
        val map by rememberUpdatedState(toBox); val unmap by rememberUpdatedState(toPic)
        Canvas(
            Modifier.matchParentSize()
                .pointerInput(max) {
                    detectTapGestures { o ->
                        if (on && now.size < max && now.none { (map(it) - o).getDistance() < dot.toPx() * 2.15f }) change(now + unmap(o))
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { o ->
                            dragging = if (!on) -1 else now.indices.minByOrNull { (map(now[it]) - o).getDistance() }
                                ?.takeIf { (map(now[it]) - o).getDistance() < 32.dp.toPx() } ?: -1
                        },
                        onDragEnd = { dragging = -1 }, onDragCancel = { dragging = -1 },
                    ) { ch, _ ->
                        val i = dragging
                        if (i in now.indices) change(now.toMutableList().also { it[i] = unmap(ch.position) })
                    }
                },
        ) {
            if (!edit || pts.isEmpty()) return@Canvas
            outline(toBox)?.let { drawPath(it, p.gold, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))) }
            pts.forEachIndexed { i, f ->
                val b = toBox(f); val r = dot.toPx()
                drawCircle(Color.Black.copy(alpha = 0.35f), r, b)
                drawCircle(p.gold, r, b, style = Stroke(2.dp.toPx()))
                val t = measurer.measure((i + 1).toString(), TextStyle(color = Color.White, fontSize = if (max > 8) 9.sp else 12.sp, fontWeight = FontWeight.SemiBold))
                drawText(t, topLeft = Offset(b.x - t.size.width / 2f, b.y - t.size.height / 2f))
            }
        }
    }
}

internal fun clampTo(o: Offset, fw: Float, fh: Float) = Offset(o.x.coerceIn(fw / 2, 1 - fw / 2), o.y.coerceIn(fh / 2, 1 - fh / 2))
