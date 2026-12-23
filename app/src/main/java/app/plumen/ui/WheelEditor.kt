package app.plumen.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.CarSide
import app.plumen.domain.Wheel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Marks both rims on a side view. They are looked for once; the circles can be tapped or dragged into
 * place and have one size. The wheels already turn, so a circle that does not fit is seen at once.
 */
@Composable
internal fun WheelEditor(url: String, saved: List<Wheel>, savedTurned: Boolean, onCancel: () -> Unit, onSave: (List<Wheel>, Boolean) -> Unit) {
    val p = P.c
    var wheels by remember(url) { mutableStateOf(saved) }
    var turned by remember(url) { mutableStateOf(savedTurned) }
    var picture by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(picture) {
        val b = picture ?: return@LaunchedEffect
        if (wheels.isNotEmpty()) return@LaunchedEffect
        val found = withContext(Dispatchers.Default) { b.pixels(MEASURE_PX) { px, w, h -> CarSide.wheels(px, w, h) } } ?: CarSide.USUAL
        if (wheels.isEmpty()) wheels = found
    }
    fun move(i: Int, to: Offset, size: IntSize) {
        if (i !in wheels.indices) return
        wheels = wheels.toMutableList().also { it[i] = it[i].copy(x = (to.x / size.width).coerceIn(0f, 1f), y = (to.y / size.height).coerceIn(0f, 1f)) }
    }
    fun nearest(o: Offset, size: IntSize) = wheels.indices.minByOrNull { (Offset(wheels[it].x * size.width, wheels[it].y * size.height) - o).getDistance() } ?: -1

    Column {
        Txt(stringResource(R.string.wheels_hint), size = 13, color = p.muted)
        Spacer(Modifier.height(14.dp))
        Box {
            VehicleImage(url, null, driving = true, wheels = wheels, turned = turned, onBitmap = { picture = it })
            var held by remember { mutableIntStateOf(-1) }
            Canvas(
                Modifier.matchParentSize()
                    .pointerInput(url) { detectTapGestures { o -> move(nearest(o, size), o, size) } }
                    .pointerInput(url) {
                        detectDragGestures(onDragStart = { o -> held = nearest(o, size) }, onDragEnd = { held = -1 }, onDragCancel = { held = -1 }) { ch, by ->
                            // By as much as the finger moves, so the circle is not hidden under it.
                            wheels.getOrNull(held)?.let { move(held, Offset(it.x * size.width, it.y * size.height) + by, size) }
                            ch.consume()
                        }
                    },
            ) {
                wheels.forEach { drawCircle(p.gold, it.r * size.width, Offset(it.x * size.width, it.y * size.height), style = Stroke(2.dp.toPx())) }
            }
        }
        wheels.firstOrNull()?.let { first ->
            Spacer(Modifier.height(12.dp))
            StepSlider(stringResource(R.string.wheels_size), (first.r * 1000).roundToInt(), SIZES, { "" }, onMove = { v -> wheels = wheels.map { it.copy(r = v / 1000f) } }) { v -> wheels = wheels.map { it.copy(r = v / 1000f) } }
        }
        Spacer(Modifier.height(6.dp))
        ToggleRow(stringResource(R.string.wheels_turned), checked = turned) { turned = it }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f)) { onCancel() }
            PButton(stringResource(R.string.save), Modifier.weight(1f), selected = true, enabled = wheels.isNotEmpty()) { onSave(wheels, turned) }
        }
    }
}

/** Radius of a rim in thousandths of the picture's width. */
private val SIZES = (35..100).toList()
