package app.plumen.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.plumen.domain.CarSide
import app.plumen.domain.Spot
import app.plumen.domain.Wheel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** All pixels of a picture that is at most [width] wide. */
internal fun <T> Bitmap.pixels(width: Int, read: (IntArray, Int, Int) -> T): T {
    val b = if (this.width > width) Bitmap.createScaledBitmap(this, width, (width.toFloat() * height / this.width).roundToInt().coerceAtLeast(1), true) else this
    val px = IntArray(b.width * b.height)
    b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    return read(px, b.width, b.height)
}

internal const val MEASURE_PX = 360

/** The upper edge of a car from left to right (empty when there is none) and where its front is. */
internal class DriveShape(val top: List<Float>, val frontLeft: Boolean)

/** Read from the [picture] once; null until then. */
@Composable
internal fun rememberDriveShape(picture: Bitmap?): DriveShape? {
    val shape by produceState<DriveShape?>(null, picture) {
        value = picture?.let { b ->
            withContext(Dispatchers.Default) {
                b.pixels(MEASURE_PX) { px, w, h -> CarSide.outline(px, w, h).let { DriveShape(it, it.isNotEmpty() && CarSide.frontLeft(px, w, h, it)) } }
            }
        }
    }
    return shape
}

/** How fast the car seems to drive, 0 to 1, and the seconds it has been doing so. */
@Stable
internal class Motion {
    var speed by mutableFloatStateOf(0f)
    var way by mutableFloatStateOf(0f)
    /** Starts and ends softly. */
    val pull get() = speed * speed * (3 - 2 * speed)
}

/** Speeds up when it appears and slows down when no longer [driving]. Not [visible], or animations turned off: it rests. */
@Composable
internal fun rememberMotion(driving: Boolean, visible: Boolean, still: Boolean): Motion {
    val m = remember { Motion() }
    LaunchedEffect(driving, visible, still) {
        if (still || !visible) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (driving || m.speed > 0f) {
            val now = withFrameNanos { it }
            // After a pause the car goes on from where it was.
            val step = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            m.speed = (m.speed + if (driving) step else -step).coerceIn(0f, 1f)
            m.way += step * m.speed
        }
    }
    return m
}

/** Turning wheels, laid over the [picture] they belong to; [rims]: points on the edge of each rim. */
@Composable
internal fun DriveWheels(picture: Bitmap, rims: List<List<Spot>>, frontLeft: Boolean, motion: Motion, modifier: Modifier) {
    val image = remember(picture) { picture.asImageBitmap() }
    val ovals = remember(picture, rims) { rims.mapNotNull { Wheel.through(it, picture.width.toFloat() / picture.height) } }
    Canvas(modifier) {
        if (motion.speed <= 0f) return@Canvas
        val way = if (frontLeft) -1f else 1f
        ovals.forEach { rim ->
            val c = Offset(rim.x * size.width, rim.y * size.height)
            val tilt = Math.toDegrees(rim.tilt.toDouble()).toFloat()
            // Only the rim turns, never the tyre.
            clipPath(rim.path(size, 1f)) {
                // Several positions in one, so that it looks fast.
                for (i in 0 until BLUR) withTransform({
                    // Seen at an angle: made round, turned, made oval again.
                    rotate(tilt, c); scale(rim.slim, 1f, c)
                    rotate(way * (motion.way * TURNS * 360f - i * 6f * motion.pull), c)
                    scale(1f / rim.slim, 1f, c); rotate(-tilt, c)
                }) {
                    drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = 1f / (i + 1))
                }
            }
        }
    }
}

/** The outline of a rim on a picture that is shown in [size]; [grow] makes it larger. */
internal fun Wheel.path(size: Size, grow: Float): Path = Path().apply {
    edge(48, size.width / size.height, grow).forEachIndexed { i, s -> if (i == 0) moveTo(s.x * size.width, s.y * size.height) else lineTo(s.x * size.width, s.y * size.height) }
    close()
}

/** Turns of a wheel per second at full speed. */
private const val TURNS = 1.3f
private const val BLUR = 5

// ---------------- air ----------------

/** Beside the air the car is this much smaller than its frame; it stands on the lower edge. */
internal const val CAR_SCALE = 0.74f
/** The free part of the width before the car; the rest is behind it. */
private const val AHEAD = 0.09f
/** For scaling the car within its frame: where it stays in place. */
internal fun carPivot(frontLeft: Boolean) = (AHEAD / (1 - CAR_SCALE)).let { if (frontLeft) it else 1 - it }

private const val LANES = 6
/** Seconds a light needs along each lane. */
private val PACE = floatArrayOf(1.9f, 2.1f, 2.3f, 2f, 2.5f, 2.2f)
private val SWAY = floatArrayOf(2.5f, 2.7f, 3f, 2.6f, 3.25f, 2.9f)

/** What of the air never changes, drawn once with its blur. All for a car with its front on the left. */
private class Air(
    val lanes: List<Path>, val lengths: List<Float>, val calm: ImageBitmap,
    /** The torn ends behind the roof, half as large as shown, from [tailX] on. */
    val tails: List<ImageBitmap>, val tailX: Float, val tailY: List<Float>, val fade: Array<Pair<Float, Color>>,
    val car: Offset, val carSize: Size,
)

/**
 * Air as in a wind tunnel, drawn behind the car: six thin lanes close over bonnet and roof with light
 * running along them, haze on the roof, and behind it torn, swaying ends and drifting clouds. The lanes
 * follow the upper edge of the picture ([shape]). With animations turned off ([still]) they are calm and faint.
 */
@Composable
internal fun DriveAir(shape: DriveShape, frontLeft: Boolean, motion: Motion, still: Boolean, modifier: Modifier) {
    val dark = P.c.dark
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val air by produceState<Air?>(null, shape, frontLeft, size, dark) {
        value = if (size.width < 40 || size.height < 20 || shape.top.isEmpty()) null
        else withContext(Dispatchers.Default) { air(if (frontLeft) shape.top else shape.top.reversed(), size.width, size.height, dark, density) }
    }
    val tone = if (dark) Color(0xFFD7E0EA) else Color(0xFF465262)
    Canvas(modifier.onSizeChanged { size = it }) {
        val a = air ?: return@Canvas
        val seen = if (still) 0.6f else motion.pull
        if (seen <= 0f) return@Canvas
        val way = motion.way
        val dp = lineScale(this.size.width, density)
        withTransform({ if (!frontLeft) scale(-1f, 1f, center) }) {
            // Clouds that drift back, grow and fade.
            val u = a.carSize.width / 166f
            for (j in CLOUDS.indices) {
                val k = if (still) 0.4f else (way / 3.2f + j * 0.1f) % 1f
                val alpha = if (still) 0.05f else (if (dark) 0.33f else 0.25f) * if (k < 0.15f) k / 0.15f else (1 - k) / 0.85f
                val r = (6 + j % 3 * 2) * u * (0.5f + 1.9f * k) * 1.4f
                val c = a.car + Offset(a.carSize.width * (0.97f + 0.17f * k) + j % 3 * 6 * u, a.carSize.height * (0.36f + CLOUDS[j] + 0.1f * k))
                drawCircle(Brush.radialGradient(0f to tone.copy(alpha = alpha * seen), 0.5f to tone.copy(alpha = alpha * seen * 0.4f), 1f to tone.copy(alpha = 0f), center = c, radius = r), r, c)
            }
            a.tails.forEachIndexed { i, t ->
                val swing = if (still) 0f else sin((way / SWAY[i] + i * 0.17f) * PI.toFloat())
                withTransform({ translate(top = swing * 1.5f * u); scale(1f, 1f + 0.15f * swing, Offset(0f, a.tailY[i])) }) {
                    drawImage(t, dstOffset = IntOffset(a.tailX.roundToInt(), 0), dstSize = IntSize(t.width * 2, t.height * 2), alpha = seen)
                }
            }
            drawImage(a.calm, alpha = seen)
            if (still) return@withTransform
            val light = Brush.horizontalGradient(*a.fade)
            a.lanes.forEachIndexed { i, lane ->
                val n = a.lengths[i]
                val at = (way / PACE[i] + i * 0.18f) % 1f
                // One bright piece per round: it comes in before the lane begins and leaves at its end.
                val dash = PathEffect.dashPathEffect(floatArrayOf(0.15f * n, 1.15f * n), (0.15f - at * 1.3f) * n)
                drawPath(lane, light, 0.25f * seen, Stroke(3.6f * dp, pathEffect = dash))
                drawPath(lane, light, 0.9f * seen, Stroke(1.5f * dp, pathEffect = dash))
            }
        }
    }
}

/** Heights of the clouds behind the car, as fractions of its height. */
private val CLOUDS = floatArrayOf(0f, 0.19f, 0.27f, 0.12f, 0.2f, 0.05f, 0.14f, 0.32f, 0.07f, 0.25f)

/** Pixels per dp, less where the picture is small, so that the lines stay thin there. */
private fun lineScale(width: Float, density: Float) = density * (width / density / 330f).coerceIn(0.4f, 1f)

private fun air(top: List<Float>, w: Int, h: Int, dark: Boolean, density: Float): Air {
    val car = Offset(w * AHEAD, h * (1 - CAR_SCALE)); val cw = w * CAR_SCALE; val ch = h * CAR_SCALE
    val dp = lineScale(w.toFloat(), density)
    val n = top.size
    // The highest around each place, then evened out: antennas and rails make no bumps.
    val high = top.indices.map { i -> top.subList(maxOf(0, i - 2), minOf(n, i + 3)).min() }
    val even = high.indices.map { i -> high.subList(maxOf(0, i - 3), minOf(n, i + 4)).average().toFloat() }
    fun roof(t: Float): Float {
        val at = t * (n - 1); val i = at.toInt().coerceIn(0, n - 2)
        return car.y + ch * (even[i] + (even[i + 1] - even[i]) * (at - i))
    }
    fun x(t: Float) = car.x + cw * t
    val steps = (0..29).map { FRONT + (END - FRONT) * it / 29 }
    val points = (0 until LANES).map { i ->
        val bonnet = roof(FRONT) - 0.017f * ch
        listOf(
            Offset(-0.02f * w, bonnet + (0.17f - 0.035f * i) * ch), Offset(x(-0.03f), bonnet + (0.06f - 0.044f * i) * ch),
        ) + steps.map { t -> Offset(x(t), roof(t) - (0.017f + i * (0.05f + 0.012f * ((t - FRONT) / 0.25f).coerceIn(0f, 1f))) * ch) }
    }
    val lanes = points.map { smooth(it) }

    val tone = if (dark) 0xFFD7E0EA.toInt() else 0xFF465262.toInt()
    fun with(alpha: Float) = (alpha * 255).roundToInt() shl 24 or (tone and 0xFFFFFF)
    fun pen(width: Float, blur: Float, alpha: Float, vararg stops: Pair<Float, Float>) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = width
        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        shader = LinearGradient(0f, 0f, w.toFloat(), 0f, stops.map { with(alpha * it.second) }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
    }
    val end = x(END) / w
    val less = if (dark) 1f else 0.8f
    val calm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(calm).apply {
        val haze = pen(8 * dp, 5 * dp, 0.25f * less, x(FRONT) / w to 0f, x(0.2f) / w to 1f, x(0.85f) / w to 1f, end to 0.3f)
        drawPath(smooth(steps.map { Offset(x(it), roof(it)) }).asAndroidPath(), haze)
        val line = pen(1.3f * dp, 0.8f * dp, 0.4f * less, 0f to 0f, 0.14f to 1f, end - 0.1f to 1f, end to 0.3f)
        lanes.forEach { drawPath(it.asAndroidPath(), line) }
    }
    // The torn ends begin on the last piece of their lane, so that nothing breaks off.
    val tailX = x(0.82f)
    val tails = points.mapIndexed { i, lane ->
        val from = lane.last()
        val torn = lane.filter { it.x >= tailX } + (1..20).map {
            val k = it / 20f
            val wave = (0.015f + 0.05f * k) * (sin(i * 1.3f + k * 7) - sin(i * 1.3f))
            Offset(from.x + k * (w - from.x), from.y + (0.36f * k.pow(1.2f) + wave) * ch)
        }
        Bitmap.createBitmap(((w - tailX) / 2).roundToInt().coerceAtLeast(1), (h / 2).coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b ->
            android.graphics.Canvas(b).apply {
                scale(0.5f, 0.5f); translate(-tailX, 0f)
                drawPath(smooth(torn).asAndroidPath(), pen((2.6f + 0.6f * i) * dp, 4 * dp, 0.36f * less, tailX / w to 0f, end + 0.04f to 0.9f, 0.99f to 0f))
            }
        }.asImageBitmap()
    }
    val light = if (dark) Color(0xFFF0F5FA) else Color(0xFF283240)
    fun shine(part: Float) = light.copy(alpha = part * if (dark) 0.95f else 0.75f)
    return Air(
        lanes, lanes.map { PathMeasure().apply { setPath(it, false) }.length }, calm.asImageBitmap(), tails, tailX, points.map { it.last().y },
        arrayOf(0f to shine(0f), 0.14f to shine(1f), end - 0.1f to shine(1f), end to shine(0.15f)), car, Size(cw, ch),
    )
}

/** Where the lanes meet the bonnet and where they end, from front to back of the car. */
private const val FRONT = 0.06f
private const val END = 0.93f

/** A soft line along [points]. */
private fun smooth(points: List<Offset>) = Path().apply {
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size - 1) {
        val mid = (points[i] + points[i + 1]) / 2f
        quadraticTo(points[i].x, points[i].y, mid.x, mid.y)
    }
    lineTo(points.last().x, points.last().y)
}
