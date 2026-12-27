package app.plumen.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.transform.Transformation

/**
 * Frees the car from a plain light studio background (the official pictures are not transparent):
 * starting at the picture's edges, every connected pixel that is neutral grey and not much darker
 * than the background becomes transparent; the floor shadow keeps its darkness as a soft
 * semi-transparent black, so it blends with the app background (light or dark). Pictures that
 * already have transparency, or no plain light background, are left as they are.
 */
class CutOutBackground : Transformation {
    override val cacheKey: String = "cutout-bg-1"

    override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
        val w = input.width; val h = input.height
        if (w < 8 || h < 8) return input
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        // background = average of the four corners; must be light, neutral and opaque
        val corners = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
        if (corners.any { (it ushr 24) < 250 }) return input
        val bg = corners.map { lum(it) }.average()
        if (bg < 170 || corners.any { kotlin.math.abs(lum(it) - bg) > 14 || sat(it) > 14 }) return input
        val inRegion = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var qh = 0; var qt = 0
        fun push(i: Int) {
            if (inRegion[i]) return
            val c = px[i]
            val l = lum(c)
            // neutral and not darker than a mid shadow; car paint, glass and tyres stop the fill
            if (sat(c) <= 18 && l >= bg * 0.22 && l <= bg + 12) { inRegion[i] = true; queue[qt++] = i }
        }
        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        while (qh < qt) {
            val i = queue[qh++]
            val x = i % w; val y = i / w
            if (x > 0) push(i - 1)
            if (x < w - 1) push(i + 1)
            if (y > 0) push(i - w)
            if (y < h - 1) push(i + w)
        }
        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            if (!inRegion[i]) { out[i] = px[i]; continue }
            // remaining darkness against the background becomes the shadow's opacity
            val d = ((bg - lum(px[i])) / bg).coerceIn(0.0, 1.0)
            val a = (d * 255).toInt().let { if (it < 6) 0 else it }
            out[i] = a shl 24 // black with alpha
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun lum(c: Int): Double = 0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255)
    private fun sat(c: Int): Int {
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        return maxOf(r, g, b) - minOf(r, g, b)
    }
}

/**
 * The official picture server (V3DImage) delivers the same picture as a PNG with a real transparent
 * background and a soft floor shadow; asking for it avoids cutting the car out of a white studio.
 */
fun carPictureUrl(url: String): String {
    val u = url.trim()
    val official = u.contains("V3DImage", ignoreCase = true) || u.contains("visuel3d", ignoreCase = true) ||
        u.contains("visual3d", ignoreCase = true) || u.contains(".ashx", ignoreCase = true)
    if (!official || '?' !in u) return u
    // Drop every format/type parameter (any spelling, also URL-encoded "&amp;"), then ask for a PNG.
    val base = u.substringBefore('?')
    val params = u.substringAfter('?').replace("&amp;", "&").split('&')
        .filter { it.isNotBlank() && !it.substringBefore('=').equals("format", ignoreCase = true) }
    // Stored pictures are found by this address: a change here loses them for everybody.
    return base + "?" + (params + "format=png").joinToString("&")
}

/**
 * Asks for the picture as large as it comes, up to [px]. Without that it is made as small as the view
 * first, then loses its wide empty border, and what is left of the car is stretched and looks blurred.
 */
fun carRequest(ctx: android.content.Context, url: String, px: Int = CAR_PX): ImageRequest.Builder =
    ImageRequest.Builder(ctx).data(carPictureUrl(url)).allowHardware(false).size(px).precision(coil.size.Precision.INEXACT)
        .transformations(CutOutBackground(), NeutralShadow(), TrimTransparent())

/** Enough for the widest phone after the border is gone, yet no danger for the memory. */
private const val CAR_PX = 2400
/** For small pictures (tiles, choices). */
const val CAR_PX_SMALL = 1000

/** Counts up when the pictures were downloaded again, so the shown ones are replaced. */
object CarPictures { val version = androidx.compose.runtime.mutableIntStateOf(0) }

/**
 * Makes the soft floor shadow of the official pictures neutral (it has a slight blue tint), so it
 * blends with the light and the dark background. Only see-through pixels around the car change:
 * its windows keep their colour, and its outline blends in without a step.
 */
class NeutralShadow : Transformation {
    override val cacheKey: String = "neutral-shadow-2"

    override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
        val w = input.width; val h = input.height
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        if (!apply(px, w, h)) return input
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    companion object {
        /** From here on a pixel belongs to the car. */
        private const val SOLID = 230
        /** Up to here a pixel is shadow only; in between it fades into the car's own colour. */
        private const val SHADOW = 120

        /** Changes [px] in place; false when there was nothing to change. */
        internal fun apply(px: IntArray, w: Int, h: Int): Boolean {
            val seen = BooleanArray(px.size)
            val queue = IntArray(px.size)
            var head = 0; var tail = 0
            fun push(i: Int) { if (!seen[i] && (px[i] ushr 24) < SOLID) { seen[i] = true; queue[tail++] = i } }
            for (x in 0 until w) { push(x); push((h - 1) * w + x) }
            for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
            var changed = false
            while (head < tail) {
                val i = queue[head++]
                val x = i % w; val y = i / w
                if (x > 0) push(i - 1)
                if (x < w - 1) push(i + 1)
                if (y > 0) push(i - w)
                if (y < h - 1) push(i + w)
                val c = px[i]
                val a = c ushr 24
                if (a == 0) continue
                val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                val dark = (r + g + b) / 3 * 0.35f
                val own = ((a - SHADOW) / (SOLID - SHADOW).toFloat()).coerceIn(0f, 1f)
                fun mix(v: Int) = (dark + (v - dark) * own).toInt().coerceIn(0, 255)
                px[i] = (a shl 24) or (mix(r) shl 16) or (mix(g) shl 8) or mix(b)
                changed = true
            }
            return changed
        }
    }
}

/**
 * Cuts away the empty (transparent) border of the official pictures, so the car fills the width
 * and its tyres sit on the bottom edge.
 */
class TrimTransparent : Transformation {
    override val cacheKey: String = "trim-transparent-1"

    override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
        val w = input.width
        val h = input.height
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        var left = w; var right = -1; var top = h; var bottom = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((px[row + x] ushr 24) > ALPHA_MIN) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        if (right < left || bottom < top) return input // fully transparent or no alpha: keep as is
        if (left == 0 && top == 0 && right == w - 1 && bottom == h - 1) return input
        return Bitmap.createBitmap(input, left, top, right - left + 1, bottom - top + 1)
    }

    private companion object { const val ALPHA_MIN = 24 }
}

/**
 * The vehicle picture, trimmed and as wide as the screen. While [plugged], a cable leaves the
 * charging flap at ([portX], [portY]) (fractions of the picture); while [charging], light runs
 * along it into the car, faster with a higher [rate]. [onTap] receives the tapped point as fractions
 * (used to mark the flap once).
 */
@Composable
fun VehicleImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    plugged: Boolean = false,
    charging: Boolean = false,
    /** DC fast charging (CCS plug, red, faster light); otherwise AC. */
    dc: Boolean = false,
    rate: Double? = null,
    portX: Float = -1f,
    portY: Float = -1f,
    marker: Boolean = false,
    /** Charging flap outline (4 to 8 points, fractions of the picture); when set it replaces the flap search. */
    flap: List<Offset> = emptyList(),
    onRatio: ((Float) -> Unit)? = null,
    onTap: ((Float, Float) -> Unit)? = null,
    /** Shown small (tile, choice): a smaller picture does. */
    small: Boolean = false,
    /** On the road: the [wheels] turn; null = no picture for that. */
    driving: Boolean? = null,
    /** While [driving], the car gets smaller within its frame and air flows over it. */
    air: Boolean = true,
    /** Points on the edge of both rims. */
    wheels: List<List<app.plumen.domain.Spot>> = emptyList(),
    /** The front is on the other side than it seems. */
    turned: Boolean = false,
    /** Animations rest while the page is not in view. */
    visible: Boolean = true,
    onBitmap: ((Bitmap) -> Unit)? = null,
    /** Turning dots until the picture is there; off where something else says so. */
    spinner: Boolean = true,
    /** Large on the screen: a sharper picture softly replaces this one once it is there. */
    sharp: Boolean = false,
) {
    val p = P.c
    val ctx = LocalContext.current
    var ratio by remember(url) { mutableFloatStateOf(2.2f) }
    val version = CarPictures.version.intValue
    // The server refuses at random; while the picture is in view and missing, it is asked for again.
    var failures by remember(url, version) { androidx.compose.runtime.mutableIntStateOf(0) }
    var round by remember(url, version) { androidx.compose.runtime.mutableIntStateOf(0) }
    val request = remember(url, version, small, round) {
        // The version is no part of the cache key; it only makes this a new request.
        carRequest(ctx, url, if (small) CAR_PX_SMALL else CAR_PX).crossfade(true).setParameter("version", version, memoryCacheKey = null)
            .setParameter("round", round, memoryCacheKey = null).build()
    }
    val outline = flap.takeIf { it.size >= 4 }
    val centre = outline?.let { flapCentre(it) }
    val portX = centre?.x ?: portX
    val portY = centre?.y ?: portY
    val hasPort = portX in 0f..1f && portY in 0f..1f
    val cable = plugged && hasPort
    var bitmap by remember(url) { androidx.compose.runtime.mutableStateOf<Bitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(url, version, failures) {
        if (failures > 0) { kotlinx.coroutines.delay(10_000L shl (failures - 1).coerceAtMost(4)); round = failures }
    }
    var waiting by remember(url, version) { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(url, version, bitmap == null) {
        waiting = false
        if (bitmap == null) { kotlinx.coroutines.delay(400); waiting = true }
    }
    var large by remember(url) { androidx.compose.runtime.mutableStateOf<Bitmap?>(null) }
    if (sharp) androidx.compose.runtime.LaunchedEffect(url, version, bitmap != null) { bitmap?.let { b -> SharpPictures.load(ctx, url, b)?.let { large = it } } }
    // The small picture is measured once (car outline, ground, flap outline; the search counts in its pixels), then the cable is laid out from it.
    val geo by androidx.compose.runtime.produceState<CarGeometry?>(null, bitmap, portX, portY, cable, outline) {
        val b = bitmap
        value = if (cable && b != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { measureCar(b, portX, portY, outline) }.getOrNull()
        } else null
    }
    // Small ones also keep to the height they get: seen from the front, a car is nearly as high as wide.
    Box(if (small) modifier else modifier.fillMaxWidth()) {
        Box((if (small) Modifier else Modifier.fillMaxWidth()).aspectRatio(ratio)) {
            val still = rememberAnimationsOff()
            val shape = if (driving != null) rememberDriveShape(bitmap) else null
            val motion = if (driving != null) rememberMotion(driving, visible, still) else null
            val frontLeft = shape != null && shape.frontLeft != turned
            val windy = air && shape != null && shape.top.isNotEmpty()
            if (windy && motion != null) DriveAir(shape, frontLeft, motion, still, Modifier.matchParentSize())
            // Where the car stands is known once its front is; until then it is not shown, so it never jumps.
            val seen by androidx.compose.animation.core.animateFloatAsState(if (driving != null && air && shape == null) 0f else 1f, tween(200), label = "car")
            val swap by androidx.compose.animation.core.animateFloatAsState(if (large != null) 1f else 0f, tween(if (still) 0 else 400), label = "sharp")
            Box(Modifier.fillMaxSize().graphicsLayer {
                alpha = seen
                // Both pictures add up to one while they change, so neither the car nor its shadow flickers.
                if (swap > 0f && swap < 1f) compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                if (windy) { scaleX = CAR_SCALE; scaleY = CAR_SCALE; transformOrigin = TransformOrigin(carPivot(frontLeft), 1f) }
            }) {
                AsyncImage(
                    request, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = 1f - swap,
                    onSuccess = { st ->
                        val s = st.painter.intrinsicSize
                        if (s.width > 0 && s.height > 0) { ratio = (s.width / s.height).coerceIn(1.1f, 4f); onRatio?.invoke(ratio) }
                        bitmap = (st.result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                        bitmap?.let { onBitmap?.invoke(it) }
                    },
                    onError = { failures++ },
                )
                large?.let { b ->
                    val image = remember(b) { b.asImageBitmap() }
                    Canvas(Modifier.fillMaxSize()) {
                        drawImage(
                            image, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), alpha = swap,
                            blendMode = if (swap < 1f) androidx.compose.ui.graphics.BlendMode.Plus else androidx.compose.ui.graphics.BlendMode.SrcOver,
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                        )
                    }
                }
                val shown = large?.takeIf { swap == 1f } ?: bitmap
                if (shown != null && motion != null && shape != null) DriveWheels(shown, wheels, frontLeft, motion, Modifier.matchParentSize())
            }
            if (spinner && waiting && bitmap == null) DotSpinner(if (small) 18.dp else 24.dp, p.muted, Modifier.align(androidx.compose.ui.Alignment.Center))
            if (marker && hasPort && outline == null) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(portX * size.width, portY * size.height)
                    drawCircle(p.gold, 11.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                    drawCircle(p.gold.copy(alpha = 0.25f), 9.dp.toPx(), c)
                }
            }
            if (onTap != null) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures { o -> onTap((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f)) }
                    },
                )
            }
        }
        geo?.let { g -> if (cable) ChargeCable(g, charging, dc, Modifier.matchParentSize()) }
    }
}


/** What the cable needs to know about the picture, in picture pixels. */
class CarGeometry(
    val w: Int, val h: Int, val len: Float, val dir: Float, val front: Float,
    val port: Offset, val wheelX: Float, val floor: Float, val flapW: Float, val flapH: Float,
    /** The flap outline the user set (picture pixels, ordered around its centre), or null. */
    val flap: List<Offset>? = null,
)

/** "x,y;x,y;…" (fractions) to points; fewer than 4 valid points = none. */
fun parseFlap(s: String): List<Offset> = s.split(';').mapNotNull { p ->
    val v = p.split(',').mapNotNull { it.trim().toFloatOrNull() }
    if (v.size == 2 && v[0] in 0f..1f && v[1] in 0f..1f) Offset(v[0], v[1]) else null
}.takeIf { it.size in 4..8 } ?: emptyList()

fun flapString(points: List<Offset>): String = points.joinToString(";") { "%.4f,%.4f".format(java.util.Locale.US, it.x, it.y) }

/** Middle of the points' bounding box. */
fun flapCentre(points: List<Offset>): Offset =
    Offset((points.minOf { it.x } + points.maxOf { it.x }) / 2f, (points.minOf { it.y } + points.maxOf { it.y }) / 2f)

/** The points in order around their centre, so any tapping order gives a clean outline. */
fun orderedAround(points: List<Offset>): List<Offset> {
    val cx = points.sumOf { it.x.toDouble() } / points.size; val cy = points.sumOf { it.y.toDouble() } / points.size
    return points.sortedBy { kotlin.math.atan2(it.y - cy, it.x - cx) }
}

/**
 * Measures the trimmed picture: the car's length (opaque pixels), the ground under the wheel next to
 * the flap, and the flap's outline around the tapped point (rays from the point to the first clear
 * edge, i.e. the gap around the flap; median per direction, then the size from the rays near
 * horizontal and vertical).
 */
fun measureCar(b: Bitmap, portX: Float, portY: Float, flap: List<Offset>? = null): CarGeometry? {
    val w = b.width; val h = b.height
    if (w < 50 || h < 30) return null
    val px = IntArray(w * h)
    b.getPixels(px, 0, w, 0, 0, w, h)
    val bottom = IntArray(w) { -1 }
    var left = w; var right = 0
    for (x in 0 until w) {
        for (y in h - 1 downTo 0) {
            if ((px[y * w + x] ushr 24) > 235) { bottom[x] = y; if (x < left) left = x; if (x > right) right = x; break }
        }
    }
    if (right <= left) return null
    val len = (right - left).toFloat()
    val port = Offset(portX * w, portY * h)
    val dir = if (port.x > (left + right) / 2f) -1f else 1f
    val front = if (dir < 0) left.toFloat() else right.toFloat()
    // lowest opaque pixel near the flap = where the wheel next to it stands
    var wx = port.x; var wy = -1
    val x0 = (port.x - dir * len * 0.12f).toInt(); val x1 = (port.x + dir * len * 0.06f).toInt()
    for (x in maxOf(0, minOf(x0, x1))..minOf(w - 1, maxOf(x0, x1))) if (bottom[x] > wy) { wy = bottom[x]; wx = x.toFloat() }
    if (wy < 0) return null
    val floor = minOf(wy - h * 0.035f, h * 0.96f)
    if (flap != null && flap.size >= 4) {
        // The user marked the flap: its size comes straight from the points.
        val pts = orderedAround(flap.map { Offset(it.x * w, it.y * h) })
        val fw = (pts.maxOf { it.x } - pts.minOf { it.x }) / 2f; val fh = (pts.maxOf { it.y } - pts.minOf { it.y }) / 2f
        return CarGeometry(w, h, len, dir, front, port, wx, floor, fw, fh, pts)
    }
    fun lum(x: Float, y: Float): Float {
        val xi = x.toInt(); val yi = y.toInt()
        if (xi < 0 || yi < 0 || xi >= w || yi >= h) return 0f
        val c = px[yi * w + xi]
        return 0.3f * ((c shr 16) and 255) + 0.59f * ((c shr 8) and 255) + 0.11f * (c and 255)
    }
    val n = 36; val maxR = len * 0.075f
    val rays = FloatArray(n) { i ->
        val a = i * 2 * Math.PI / n; val cx = kotlin.math.cos(a).toFloat(); val sy = kotlin.math.sin(a).toFloat()
        var best = 0f; var br = maxR * 0.6f; var r = len * 0.012f
        while (r < maxR) {
            val g = kotlin.math.abs(lum(port.x + cx * (r + 1.5f), port.y + sy * (r + 1.5f)) - lum(port.x + cx * (r - 1.5f), port.y + sy * (r - 1.5f)))
            if (g > best * 1.15f + 4f) { best = g; br = r }
            r += 0.5f
        }
        br
    }
    val med = FloatArray(n) { i -> (-2..2).map { k -> rays[(i + k + n) % n] }.sorted()[2] }
    fun pick(f: (Double) -> Boolean): Float {
        val v = med.filterIndexed { i, _ -> f(i * 2 * Math.PI / n) }.sorted()
        return if (v.isEmpty()) maxR * 0.5f else v[v.size / 2]
    }
    val hw = pick { kotlin.math.abs(kotlin.math.cos(it)) > 0.87 }
    val hh = pick { kotlin.math.abs(kotlin.math.sin(it)) > 0.87 }
    return CarGeometry(w, h, len, dir, front, port, wx, floor, minOf(hw, hh * 1.6f), minOf(hh, hw * 1.6f))
}

/**
 * Charging cable after Omar's sketch, laid out from the measured picture: the flap is shown open
 * (dark recess with the Type 2 socket), a Type 2 gun sits in the socket and points down, the cable bends
 * softly to the ground in front of the wheel, runs forward with one loop and fades out well before the
 * screen edge (never into the level bar). While charging, light runs along the one cable path from
 * the far end through the loop into the plug and the gun's LED breathes: AC in green with short, slow
 * dashes and a Type 2 gun; DC in red with long, fast dashes, a slightly thicker cable and a CCS gun
 * (Type 2 on top, two thick DC pins below). Plugged in without charging, the LED glows steady gold.
 * With animations turned off in the system, the dashes stand still.
 */
@Composable
internal fun ChargeCable(g: CarGeometry, charging: Boolean, dc: Boolean, modifier: Modifier) {
    val p = P.c
    val still = rememberAnimationsOff()
    val flow = rememberInfiniteTransition(label = "cable")
    val t by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(if (dc) 800 else 2600, easing = LinearEasing), RepeatMode.Restart), label = "flow")
    val led by flow.animateFloat(0.35f, 1f, infiniteRepeatable(tween(if (dc) 400 else 800), RepeatMode.Reverse), label = "led")
    val light = if (dc) p.red else p.green
    val shape = remember(g) { cablePoints(g) }
    Canvas(modifier) {
        val k = size.width / g.w
        fun o(x: Float, y: Float) = Offset(x * k, y * k)
        val dir = g.dir; val len = g.len
        // ---- open flap: recess as a rounded square (superellipse), dark with an inner shadow, and the socket
        val recess = if (g.flap != null) roundedOutline(g.flap.map { o(it.x, it.y) }) else Path().apply {
            for (i in 0 until 64) {
                val a = i * 2 * Math.PI / 64; val ct = kotlin.math.cos(a); val st = kotlin.math.sin(a)
                val pt = o(
                    g.port.x + g.flapW * (kotlin.math.sign(ct) * kotlin.math.sqrt(kotlin.math.abs(ct))).toFloat(),
                    g.port.y + g.flapH * (kotlin.math.sign(st) * kotlin.math.sqrt(kotlin.math.abs(st))).toFloat(),
                )
                if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
            }
            close()
        }
        val top = (g.port.y - g.flapH) * k; val bot = (g.port.y + g.flapH) * k
        drawPath(recess, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF030304), Color(0xFF16181C)), top, bot))
        clipPath(recess) { translate(0f, -2f) { drawPath(recess, Color.Black.copy(alpha = 0.6f), style = Stroke(6f)) } }
        val srx = g.flapW * 0.6f * k; val sry = g.flapH * 0.66f * k
        // the socket (and the plug in it) sits a little above the middle of the recess
        val c = o(g.port.x, g.port.y).let { Offset(it.x, it.y - sry * 0.3f) }
        // with a marked square flap the socket leans a little with the flap's top edge
        val tilt = g.flap?.takeIf { it.size == 4 }?.let { f ->
            val i = (0 until 4).minBy { (f[it].y + f[(it + 1) % 4].y) }
            val a = f[i]; val b = f[(i + 1) % 4]
            val (l, r) = if (a.x <= b.x) a to b else b to a
            Math.toDegrees(kotlin.math.atan2((r.y - l.y).toDouble(), (r.x - l.x).toDouble())).toFloat() * 0.6f
        } ?: 0f
        rotate(tilt, pivot = c) {
            drawOval(Color(0xFF2B2E33), Offset(c.x - srx, c.y - sry), Size(srx * 2, sry * 2))
            drawOval(Color.White.copy(alpha = 0.2f), Offset(c.x - srx, c.y - sry), Size(srx * 2, sry * 2), style = Stroke(1.dp.toPx()))
        }

        // ---- cable
        val path = Path().apply {
            val first = o(shape[0].x, shape[0].y); moveTo(first.x, first.y)
            for (i in 1 until shape.size) { val q = o(shape[i].x, shape[i].y); lineTo(q.x, q.y) }
        }
        val end = shape.last(); val fadeFrom = shape[shape.size * 62 / 100]
        fun fade(col: Color) = androidx.compose.ui.graphics.Brush.horizontalGradient(
            0f to col.copy(alpha = 0f), 1f to col, startX = end.x * k, endX = fadeFrom.x * k,
        )
        val thick = maxOf(5f, g.w / 120f) * k * (if (dc) 1.25f else 1f)
        val round = Stroke(thick, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        translate(-dir * 2f * k, 4f * k) {
            drawPath(path, fade(Color.Black.copy(alpha = if (p.dark) 0.30f else 0.16f)), style = Stroke(thick + 5f * k, cap = StrokeCap.Round, join = round.join))
        }
        drawPath(path, fade(Color(0xFF0D0E10)), style = Stroke(thick + 2f * k, cap = StrokeCap.Round, join = round.join))
        drawPath(path, fade(Color(0xFF1B1E22)), style = round)
        translate(-0.8f * k, -thick * 0.28f) { drawPath(path, fade(Color.White.copy(alpha = 0.2f)), style = Stroke(thick * 0.28f, cap = StrokeCap.Round, join = round.join)) }
        if (charging) {
            // Dashes run toward the path start (the plug): a growing phase moves the pattern backwards.
            val dash = (if (dc) 36f else 8f).dp.toPx(); val gap = (if (dc) 40f else 60f).dp.toPx()
            val phase = if (still) 0f else t * (dash + gap)
            val dashes = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(dash, gap), phase)
            drawPath(path, fade(light.copy(alpha = if (dc) 0.35f else 0.20f)),
                style = Stroke(thick + (if (dc) 6f else 4f).dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes))
            drawPath(path, fade(light.copy(alpha = 0.9f)),
                style = Stroke((if (dc) 2.4f else 1.8f).dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes))
        }

        // ---- plug head in the socket: metal collar and dark face
        drawOval(
            androidx.compose.ui.graphics.Brush.linearGradient(
                0f to Color(0xFF9AA0A8), 0.45f to Color(0xFF3C4046), 1f to Color(0xFF141619),
                start = Offset(c.x - srx, c.y - sry), end = Offset(c.x + srx, c.y + sry),
            ),
            Offset(c.x - srx * 0.84f, c.y - sry * 0.84f), Size(srx * 1.68f, sry * 1.68f),
        )
        drawOval(
            androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFF454A52), Color(0xFF16181B)), Offset(c.x - srx * 0.2f, c.y - sry * 0.25f), srx * 0.66f),
            Offset(c.x - srx * 0.66f, c.y - sry * 0.66f), Size(srx * 1.32f, sry * 1.32f),
        )
        drawArc(Color.White.copy(alpha = 0.35f), 189f, 99f, false, Offset(c.x - srx * 0.66f, c.y - sry * 0.66f), Size(srx * 1.32f, sry * 1.32f), style = Stroke(0.8f * k))

        // ---- Type 2 charging gun, seen from the side: its nose covers the socket ring, flat back,
        // grip with a finger hollow, ribbed rubber boot that tapers into the cable
        val p1 = o(shape[0].x, shape[0].y)
        val angle = Math.toDegrees(kotlin.math.atan2((p1.y - c.y).toDouble(), (p1.x - c.x).toDouble())).toFloat()
        val w = maxOf(thick * 2.6f, srx * 1.8f); val off = sry * 0.62f
        val hl = (p1 - c).getDistance() + off
        val gun = Path().apply {
            moveTo(hl * .06f, -w * .56f)
            cubicTo(hl * .18f, -w * .62f, hl * .34f, -w * .6f, hl * .46f, -w * .5f)
            cubicTo(hl * .58f, -w * .42f, hl * .66f, -w * .34f, hl * .74f, -w * .3f)
            lineTo(hl * .74f, w * .3f)
            cubicTo(hl * .62f, w * .36f, hl * .56f, w * .5f, hl * .46f, w * .52f)
            cubicTo(hl * .36f, w * .54f, hl * .32f, w * .4f, hl * .24f, w * .42f)
            cubicTo(hl * .14f, w * .46f, hl * .1f, w * .58f, hl * .06f, w * .56f)
            quadraticTo(-w * .22f, w * .5f, -w * .22f, 0f)
            quadraticTo(-w * .22f, -w * .5f, hl * .06f, -w * .56f)
            close()
        }
        val boot = Path().apply {
            moveTo(hl * .72f, -w * .3f)
            cubicTo(hl * .84f, -w * .26f, hl * .94f, -thick * .55f, hl * 1.02f, -thick * .5f)
            lineTo(hl * 1.02f, thick * .5f)
            cubicTo(hl * .94f, thick * .55f, hl * .84f, w * .26f, hl * .72f, w * .3f)
            close()
        }
        withTransform({ translate(c.x, c.y); rotate(angle, Offset.Zero); translate(-off, 0f) }) {
            // soft shadow on the car
            translate(2f * k, 4f * k) { blurred(gun, Color.Black.copy(alpha = 0.5f), 3f * k); blurred(boot, Color.Black.copy(alpha = 0.5f), 3f * k) }
            drawPath(boot, androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to Color(0xFF3A3E45), 0.35f to Color(0xFF1C1F23), 1f to Color(0xFF0A0B0C), startY = -w * .3f, endY = w * .3f))
            clipPath(boot) {
                for (i in 0 until 4) {
                    val x = hl * (.78f + i * .06f)
                    drawLine(Color.Black.copy(alpha = 0.6f), Offset(x, -w), Offset(x, w), 0.9f * k)
                    drawLine(Color.White.copy(alpha = 0.1f), Offset(x + 0.9f * k, -w), Offset(x + 0.9f * k, w), 0.6f * k)
                }
            }
            // light from above: bright back, dark underside
            drawPath(gun, androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to Color(0xFF737A85), 0.2f to Color(0xFF40454D), 0.55f to Color(0xFF202328), 1f to Color(0xFF0B0C0E), startY = -w * .6f, endY = w * .6f))
            clipPath(gun) {
                drawOval(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(
                        0f to Color.White.copy(alpha = 0f), 0.35f to Color.White.copy(alpha = 0.6f), 1f to Color.White.copy(alpha = 0f), startX = 0f, endX = hl * .7f),
                    Offset(hl * .04f, -w * .49f), Size(hl * .6f, w * .12f),
                )
                drawLine(Color.Black.copy(alpha = 0.5f), Offset(hl * .2f, -w), Offset(hl * .2f, w), 0.8f * k) // seam between head and grip
            }
            if (dc && tmpPins) {
                // CCS: below the Type 2 part the gun carries two thick DC pins, side by side
                val pr = w * .17f
                for (sy in listOf(-1f, 1f)) {
                    val pc = Offset(hl * .02f, sy * w * .24f)
                    drawCircle(Color(0xFF0B0C0E), pr, pc)
                    drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFFB9BEC6), Color(0xFF4A4F57)), pc, pr * .6f), pr * .55f, pc)
                    drawCircle(Color.White.copy(alpha = 0.25f), pr, pc, style = Stroke(0.7f * k))
                }
            }
            // LED light bar on the back of the gun: green (DC: red) and breathing while charging, gold (light: blue) and steady when only plugged in
            val on = if (charging && !still) led else 1f
            val lc = if (charging) light else p.gold
            val lx = hl * .3f; val ly = -w * .5f
            drawRoundRect(Color(0xFF0D0E10), Offset(lx - hl * .07f, ly - 1.3f * k), Size(hl * .14f, 2.6f * k), CornerRadius(1.3f * k))
            val bar = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(lx - hl * .06f, ly - .8f * k, lx + hl * .06f, ly + .8f * k, CornerRadius(.8f * k))) }
            blurred(bar, lc.copy(alpha = 0.8f * on), (2f + 3f * on) * k)
            drawPath(bar, lc.copy(alpha = on))
            drawRoundRect(Color.White.copy(alpha = 0.9f * on), Offset(lx - hl * .03f, ly - .4f * k), Size(hl * .06f, .8f * k), CornerRadius(.4f * k))
        }
    }
}

/** Closed outline through [pts] (ordered) with every corner rounded; rounder with more points. */
private fun roundedOutline(pts: List<Offset>): Path = Path().apply {
    val n = pts.size
    val share = if (n == 4) 0.28f else 0.42f
    for (i in 0 until n) {
        val p = pts[i]; val a = pts[(i + n - 1) % n]; val b = pts[(i + 1) % n]
        val la = (a - p).getDistance(); val lb = (b - p).getDistance()
        if (la < 0.01f || lb < 0.01f) continue
        val r = minOf(la, lb) * share
        val s = p + (a - p) * (r / la); val e = p + (b - p) * (r / lb)
        if (i == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y)
        quadraticTo(p.x, p.y, e.x, e.y)
    }
    close()
}

/** Fills [path] with a soft (blurred) edge, for shadows and glow. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.blurred(path: Path, color: Color, radius: Float) {
    if (radius <= 0f) { drawPath(path, color); return }
    drawIntoCanvas {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            maskFilter = android.graphics.BlurMaskFilter(radius, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        it.nativeCanvas.drawPath(path.asAndroidPath(), paint)
    }
}

/** The cable's centre line in picture pixels, from the end of the plug handle to the faded end. */
private fun cablePoints(g: CarGeometry): List<Offset> {
    val dir = g.dir; val len = g.len; val fl = g.floor; val cap = g.h * 0.96f
    val p1 = Offset(g.port.x + dir * len * 0.03f, g.port.y + g.h * 0.075f)
    val d = Offset(g.wheelX + dir * len * 0.17f, fl)
    val c1 = Offset(p1.x + dir * len * 0.02f, p1.y + (d.y - p1.y) * 0.75f)
    val c2 = Offset(d.x - dir * len * 0.075f, d.y)
    val out = ArrayList<Offset>(280)
    for (i in 0..30) {
        val u = i / 30f; val v = 1 - u
        out += Offset(
            v * v * v * p1.x + 3 * v * v * u * c1.x + 3 * v * u * u * c2.x + u * u * u * d.x,
            v * v * v * p1.y + 3 * v * v * u * c1.y + 3 * v * u * u * c2.y + u * u * u * d.y,
        )
    }
    // along the ground to the end, with one loop in the middle (prolate cycloid, smooth at both ends)
    val e = g.front - dir * len * 0.19f
    val cx = d.x + (e - d.x) * 0.5f; val r = len * 0.024f; val dd = r * 2.6f
    val lw = (2 * Math.PI * r).toFloat(); val xs = cx - dir * lw / 2
    val n = 240
    for (i in 1..n) {
        val u = i / n.toFloat(); val x = d.x + (e - d.x) * u
        var px = x; var py = fl
        val q = (x - xs) * dir
        if (q in 0f..lw) {
            val tt = q / r - Math.PI.toFloat()
            px = xs + dir * (r * (tt + Math.PI.toFloat()) - dd * kotlin.math.sin(tt))
            py = fl - dd * (1 + kotlin.math.cos(tt)) * 0.55f
        }
        out += Offset(px, minOf(py, cap))
    }
    return out
}

/** Battery or tank icon whose inside fills with the level, in the bar's colour. */
@Composable
fun LevelIcon(fuel: Boolean, fraction: Float, color: Color, size: Dp = 22.dp) {
    val p = P.c
    val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    Box(Modifier.size(size)) {
        Canvas(Modifier.fillMaxSize()) {
            val u = this.size.width / 24f
            if (fuel) {
                // pump body inside: x 5..13, y 4..20 (24 grid), filled from the bottom
                val top = 20f - 16f * f
                drawRect(color, Offset(5f * u, top * u), Size(8f * u, (20f - top) * u))
            } else {
                // thick pill battery inside (One UI 8 style, no nub): x 3..21, y 8..16, filled from the left
                val inner = androidx.compose.ui.graphics.Path().apply {
                    addRoundRect(androidx.compose.ui.geometry.RoundRect(3f * u, 8f * u, 21f * u, 16f * u, androidx.compose.ui.geometry.CornerRadius(4f * u)))
                }
                clipPath(inner) {
                    drawRect(color, Offset(3f * u, 8f * u), Size(18f * f * u, 8f * u))
                }
            }
        }
        Icon(if (fuel) Ic.fuel else Ic.batteryOutline, null, tint = p.muted, modifier = Modifier.fillMaxSize())
    }
}

/** True when the system turned animations off (developer options or accessibility "remove animations"). */
@Composable
internal fun rememberAnimationsOff(): Boolean {
    val ctx = LocalContext.current
    return remember {
        android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

var tmpPins = true
