package app.plumen.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.plumen.domain.CarSide
import app.plumen.domain.Spot
import app.plumen.domain.Wheel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** All pixels of a picture that is at most [width] wide. */
internal fun <T> Bitmap.pixels(width: Int, read: (IntArray, Int, Int) -> T): T {
    val b = if (this.width > width) Bitmap.createScaledBitmap(this, width, (width.toFloat() * height / this.width).roundToInt().coerceAtLeast(1), true) else this
    val px = IntArray(b.width * b.height)
    b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    return read(px, b.width, b.height)
}

internal const val MEASURE_PX = 360

private class Shape(val top: List<Float>, val frontLeft: Boolean)

/**
 * The car on the road, laid over its [picture]: turning wheels ([wheels]: points on the edge of each rim) and thin lines of air from front to
 * back; [turned]: the front is on the other side than it seems. It speeds up when it appears and slows down when no longer [driving]. Not [visible]: it rests.
 */
@Composable
internal fun DriveScene(picture: Bitmap, wheels: List<List<Spot>>, driving: Boolean, turned: Boolean, visible: Boolean, modifier: Modifier) {
    val p = P.c
    val still = rememberAnimationsOff()
    val shape by produceState<Shape?>(null, picture) {
        value = withContext(Dispatchers.Default) {
            picture.pixels(MEASURE_PX) { px, w, h -> CarSide.outline(px, w, h).takeIf { it.isNotEmpty() }?.let { Shape(it, CarSide.frontLeft(px, w, h, it)) } }
        }
    }
    val rims = remember(picture, wheels) { wheels.mapNotNull { Wheel.through(it, picture.width.toFloat() / picture.height) } }
    val image = remember(picture) { picture.asImageBitmap() }
    var speed by remember { mutableFloatStateOf(0f) }
    var way by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(driving, visible, still) {
        if (still || !visible) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (driving || speed > 0f) {
            val now = withFrameNanos { it }
            // After a pause the car goes on from where it was.
            val step = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            speed = (speed + if (driving) step else -step).coerceIn(0f, 1f)
            way += step * speed
        }
    }
    Canvas(modifier) {
        val s = shape?.let { if (turned) Shape(it.top, !it.frontLeft) else it } ?: return@Canvas
        val pull = speed * speed * (3 - 2 * speed)
        if (!still && speed > 0f) rims.forEach { rim ->
            val c = Offset(rim.x * size.width, rim.y * size.height)
            val tilt = Math.toDegrees(rim.tilt.toDouble()).toFloat()
            val turn = way * TURNS * 360f * if (s.frontLeft) -1f else 1f
            // Only the rim turns, never the tyre.
            clipPath(rim.path(size, 1f)) {
                // Several positions in one, so that it looks fast.
                for (i in 0 until BLUR) withTransform({
                    // Seen at an angle: made round, turned, made oval again.
                    rotate(tilt, c); scale(rim.slim, 1f, c)
                    rotate(turn - i * 6f * pull * (if (s.frontLeft) -1f else 1f), c)
                    scale(1f / rim.slim, 1f, c); rotate(-tilt, c)
                }) {
                    drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = 1f / (i + 1))
                }
            }
        }
        val seen = if (still) 0.6f else pull
        if (seen <= 0f) return@Canvas
        val air = if (p.dark) p.silver else p.muted
        val w = size.width
        fun flow(line: Path, width: Float, alpha: Float, on: Float, off: Float, pace: Float) {
            val dash = if (still) null else PathEffect.dashPathEffect(floatArrayOf(on * w, off * w), -(way * pace % (on + off)) * w)
            drawPath(line, air, alpha * seen, Stroke(width.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
        }
        flow(along(s, 0.05f, 0f, 1f), 1.3f, 0.55f, 0.13f, 0.5f, 0.9f)
        flow(along(s, 0.1f, 0.03f, 1f), 1f, 0.35f, 0.08f, 0.62f, 0.75f)
        flow(along(s, 0.02f, 0.86f, 1f), 1f, 0.45f, 0.05f, 0.12f, 0.7f)
        if (still) return@Canvas
        // The road, not across the tyres.
        val tyres = Path().apply { rims.forEach { addPath(it.path(size, 1.6f)) } }
        clipPath(tyres, ClipOp.Difference) {
            val road = Path().apply { if (s.frontLeft) { moveTo(0f, 0f); lineTo(w, 0f) } else { moveTo(w, 0f); lineTo(0f, 0f) }; translate(Offset(0f, size.height * 0.975f)) }
            flow(road, 1.4f, 0.35f, 0.05f, 0.09f, 1.3f)
        }
    }
}

/** The outline of a rim on a picture that is shown in [size]; [grow] makes it larger. */
internal fun Wheel.path(size: Size, grow: Float): Path = Path().apply {
    edge(48, size.width / size.height, grow).forEachIndexed { i, s -> if (i == 0) moveTo(s.x * size.width, s.y * size.height) else lineTo(s.x * size.width, s.y * size.height) }
    close()
}

/** A soft line [gap] above the car, from [from] to [to] counted from its front. */
private fun DrawScope.along(s: Shape, gap: Float, from: Float, to: Float): Path {
    val n = s.top.size
    val top = if (s.frontLeft) s.top else s.top.reversed()
    // The highest around each place, then evened out: antennas and rails make no bumps.
    val high = top.indices.map { i -> top.subList(maxOf(0, i - 2), minOf(n, i + 3)).min() }
    val even = high.indices.map { i -> high.subList(maxOf(0, i - 3), minOf(n, i + 4)).average().toFloat() }
    val points = ((from * (n - 1)).roundToInt()..(to * (n - 1)).roundToInt() step 2).map { i ->
        val x = i / (n - 1f)
        Offset((if (s.frontLeft) x else 1 - x) * size.width, (even[i] - gap) * size.height)
    }
    return Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size - 1) {
            val mid = (points[i] + points[i + 1]) / 2f
            quadraticTo(points[i].x, points[i].y, mid.x, mid.y)
        }
        lineTo(points.last().x, points.last().y)
    }
}

/** Turns of a wheel per second at full speed. */
private const val TURNS = 1.3f
private const val BLUR = 5
