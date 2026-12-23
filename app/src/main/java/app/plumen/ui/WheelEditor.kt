package app.plumen.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.CarSide
import app.plumen.domain.Spot
import app.plumen.domain.Wheel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Marks both rims on the driving picture, the same way as the charging flap: tap a wheel in the picture,
 * then 4 to 16 points on the edge of its rim. They make an oval, so wheels seen at an angle turn right too.
 * The rims are looked for once, so mostly the points are there already. [savedStill]: the wheels do not turn.
 */
@Composable
internal fun WheelEditor(url: String, saved: List<List<Spot>>, savedStill: Boolean, savedTurned: Boolean, onCancel: () -> Unit, onSave: (List<List<Spot>>, Boolean) -> Unit) {
    val p = P.c
    var rims by remember(url) { mutableStateOf<List<List<Offset>>>(if (saved.size == 2) saved.map { rim -> rim.map { Offset(it.x, it.y) } } else listOf(emptyList(), emptyList())) }
    var centres by remember(url) { mutableStateOf<List<Offset>>(rims.mapIndexed { i, r -> if (r.isEmpty()) CarSide.USUAL[i].let { Offset(it.x, it.y) } else flapCentre(r) }) }
    var sel by remember(url) { mutableIntStateOf(1) }
    var check by remember(url) { mutableStateOf(false) }
    var turning by remember(url) { mutableStateOf(!savedStill) }
    var turned by remember(url) { mutableStateOf(savedTurned) }
    var ratio by remember(url) { mutableFloatStateOf(2.2f) }
    var picture by remember(url) { mutableStateOf<Bitmap?>(null) }
    var searching by remember(url) { mutableStateOf(false) }
    LaunchedEffect(picture) {
        val b = picture ?: return@LaunchedEffect
        if (rims.any { it.isNotEmpty() }) return@LaunchedEffect
        searching = true
        val found = try { withContext(Dispatchers.Default) { b.pixels(MEASURE_PX) { px, w, h -> CarSide.wheels(px, w, h) } } } finally { searching = false }
        if (rims.any { it.isNotEmpty() }) return@LaunchedEffect
        // Rather no turning wheels than wrong ones; they can still be marked by hand.
        if (found == null) { turning = false; return@LaunchedEffect }
        rims = found.map { rim -> rim.edge(6, b.width.toFloat() / b.height).map { Offset(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) } }
        centres = found.map { Offset(it.x, it.y) }
    }
    val spots = remember(rims) { rims.map { rim -> rim.map { Spot(it.x, it.y) } } }
    val ovals = remember(spots, ratio) { spots.map { Wheel.through(it, ratio) } }
    val shown = if (turning) spots.filterIndexed { i, _ -> ovals[i] != null } else emptyList()
    val frameH = (FRAME * ratio / 1.5f).coerceAtMost(0.9f)
    val pts = rims[sel]

    Column {
        ToggleRow(stringResource(R.string.drive_wheels_turn), checked = turning) { turning = it }
        Spacer(Modifier.height(8.dp))
        if (turning) Txt(stringResource(R.string.wheels_hint), size = 13, color = p.muted)
        Spacer(Modifier.height(14.dp))
        // ---- overview; the wheels already turn, so an oval that does not fit is seen at once
        Box {
            VehicleImage(url, null, driving = true, air = false, wheels = shown, turned = turned, onRatio = { ratio = it }, onBitmap = { picture = it })
            if (turning) {
                Canvas(Modifier.matchParentSize()) {
                    ovals.forEach { o -> if (o != null) drawPath(o.path(size, 1f), p.gold, style = Stroke(1.dp.toPx())) }
                }
                PlaceFrame(
                    clampTo(centres[sel], FRAME, frameH), FRAME, frameH, Modifier.matchParentSize(),
                    onStart = { at -> sel = centres.indices.minBy { (centres[it] - at).getDistance() } },
                ) { to -> centres = centres.toMutableList().also { it[sel] = to } }
            }
        }
        if (turning) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.wheels_left), sel == 0) { sel = 0 }
                Chip(stringResource(R.string.wheels_right), sel == 1) { sel = 1 }
            }
            Spacer(Modifier.height(10.dp))
            val hint = when {
                check -> stringResource(R.string.flap_check)
                searching && pts.isEmpty() -> stringResource(R.string.wheels_search)
                pts.size < Wheel.MIN_SPOTS -> stringResource(R.string.wheels_point_n, pts.size + 1)
                ovals[sel] == null -> stringResource(R.string.wheels_no_oval)
                pts.size < Wheel.MAX_SPOTS -> stringResource(R.string.wheels_more, pts.size)
                else -> stringResource(R.string.wheels_full)
            }
            Txt(hint, size = 14, color = if (!check && ovals[sel] == null) p.gold else p.text)
            Spacer(Modifier.height(8.dp))
            PointBox(
                clampTo(centres[sel], FRAME, frameH), FRAME, ratio, pts, max = Wheel.MAX_SPOTS, edit = !check,
                onPoints = { new -> rims = rims.toMutableList().also { it[sel] = new } },
                outline = { at ->
                    ovals[sel]?.edge(48, ratio)?.let { edge ->
                        Path().apply {
                            edge.forEachIndexed { i, s -> val b = at(Offset(s.x, s.y)); if (i == 0) moveTo(b.x, b.y) else lineTo(b.x, b.y) }
                            close()
                        }
                    }
                },
            ) { VehicleImage(url, null, driving = if (check) true else null, air = false, wheels = shown, turned = turned) }
        }
        Spacer(Modifier.height(6.dp))
        ToggleRow(stringResource(R.string.wheels_turned), checked = turned) { turned = it }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                !turning -> PButton(stringResource(R.string.save), Modifier.weight(1f), selected = true) { onSave(emptyList(), turned) }
                check -> {
                    PButton(stringResource(R.string.back), Modifier.weight(1f)) { check = false }
                    PButton(stringResource(R.string.save), Modifier.weight(1f), selected = true) { onSave(spots, turned) }
                }
                else -> {
                    PButton(stringResource(R.string.flap_reset), Modifier.weight(1f), enabled = pts.isNotEmpty()) { rims = rims.toMutableList().also { it[sel] = emptyList() } }
                    val ok = ovals[sel] != null
                    // One wheel after the other, then the look at both.
                    PButton(stringResource(R.string.flap_apply), Modifier.weight(1f), selected = ok, enabled = ok) { if (ovals[1 - sel] == null) sel = 1 - sel else check = true }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.cancel), Modifier.fillMaxWidth()) { onCancel() }
    }
}

/** Width of the enlarged part, as a fraction of the picture's. */
private const val FRAME = 0.24f
