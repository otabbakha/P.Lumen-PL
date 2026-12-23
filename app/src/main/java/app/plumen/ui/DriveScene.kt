package app.plumen.ui

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import app.plumen.domain.AirFlow
import app.plumen.domain.CarSide
import app.plumen.domain.Smoke
import app.plumen.domain.Spot
import app.plumen.domain.Wheel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.roundToInt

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

/** Rounds of the smoke per second, and how many patterns lie beside each other in the frame. */
private const val PACE = 0.5f
private const val TILES = 0.9f
/** The smoke is bent over the car at this many places per pattern. */
private const val MESH_X = 32
private const val MESH_Y = 6

/**
 * Smoke as in a wind tunnel, drawn behind the car: in front it closes over the bonnet in soft streams, over
 * the roof it breaks up and behind the car it is torn clouds. It follows the upper edge of the picture
 * ([shape]). Only the bending is done for each frame, the smoke itself is made once. With animations
 * turned off ([still]) it is calm and faint.
 */
@Composable
internal fun DriveAir(shape: DriveShape, frontLeft: Boolean, motion: Motion, still: Boolean, modifier: Modifier) {
    val dark = P.c.dark
    val flow = remember(shape, frontLeft) { AirFlow(if (frontLeft) shape.top else shape.top.reversed()) }
    val smoke by produceState<List<Bitmap>?>(null, dark) {
        value = withContext(Dispatchers.Default) {
            val tone = if (dark) 0xD7E0EA else 0x546070
            listOf(Smoke.streams, Smoke.clouds).map { d ->
                Bitmap.createBitmap(IntArray(d.size) { ((d[it] * 255).roundToInt() shl 24) or tone }, Smoke.WIDTH, Smoke.HEIGHT, Bitmap.Config.ARGB_8888)
            }
        }
    }
    val verts = remember { FloatArray((MESH_X + 1) * (MESH_Y + 1) * 2) }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val fades = remember { listOf(STREAMS, CLOUDS).map { stops -> Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) } to stops } }
    var width by remember { mutableFloatStateOf(0f) }
    remember(width) {
        if (width > 0) fades.forEach { (fade, stops) ->
            fade.shader = LinearGradient(0f, 0f, width, 0f, stops.map { (it.second * 255).roundToInt() shl 24 }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        }
    }
    Canvas(modifier.clipToBounds().onSizeChanged { width = it.width.toFloat() }) {
        val seen = if (still) 0.6f else motion.pull
        val layers = smoke ?: return@Canvas
        if (seen <= 0f || width <= 0f) return@Canvas
        val round = if (still) 0.2f else motion.way * PACE
        val w = size.width; val h = size.height
        val carX = w * AHEAD; val carY = h * (1 - CAR_SCALE); val carW = w * CAR_SCALE; val carH = h * CAR_SCALE
        paint.alpha = (seen * (if (dark) 0.82f else 0.66f) * 255).roundToInt()
        withTransform({ if (!frontLeft) scale(-1f, 1f, center) }) {
            drawIntoCanvas { canvas ->
                val c = canvas.nativeCanvas
                layers.forEachIndexed { layer, picture ->
                    val shift = (round + layer * 0.7f) % 1f
                    // The fade in and out stays in place while the smoke moves through it.
                    c.saveLayer(0f, 0f, w, h, null)
                    var tile = floor(-shift).toInt()
                    while ((tile + shift) / TILES < 1f) {
                        var i = 0
                        for (j in 0..MESH_Y) for (k in 0..MESH_X) {
                            val x = (tile + shift + k / MESH_X.toFloat()) / TILES * w
                            val t = (x - carX) / carW
                            val low = flow.inner(t) + flow.swing(t, round)
                            verts[i++] = x
                            verts[i++] = carY + carH * (low - (flow.inner(t) - flow.outer(t)) * j / MESH_Y)
                        }
                        c.drawBitmapMesh(picture, MESH_X, MESH_Y, verts, 0, null, 0, paint)
                        tile++
                    }
                    c.drawRect(0f, 0f, w, h, fades[layer].first)
                    c.restore()
                }
            }
        }
    }
}

/** How much of each kind of smoke there is from front to back of the frame. */
private val STREAMS = listOf(0f to 0f, 0.12f to 0.46f, 0.55f to 0.41f, 0.81f to 0.16f, 0.97f to 0f)
private val CLOUDS = listOf(0f to 0f, 0.15f to 0.23f, 0.45f to 0.36f, 0.78f to 0.59f, 0.89f to 0.63f, 1f to 0f)
