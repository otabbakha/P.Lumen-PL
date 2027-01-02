package app.plumen.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.PathParser
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.domain.CarColors
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** Colours to choose from for the car on the map. */
enum class CarPaint(val argb: Int, @StringRes val label: Int) {
    BLACK(0xFF16181B.toInt(), R.string.paint_black),
    GREY(0xFF7D838B.toInt(), R.string.paint_grey),
    SILVER(0xFFC3C8CE.toInt(), R.string.paint_silver),
    WHITE(0xFFEEF0F2.toInt(), R.string.paint_white),
    RED(0xFFB8302A.toInt(), R.string.paint_red),
    BLUE(0xFF2D5FA8.toInt(), R.string.paint_blue),
    GREEN(0xFF3D7A4F.toInt(), R.string.paint_green),
    ORANGE(0xFFE0782A.toInt(), R.string.paint_orange),
    YELLOW(0xFFE8C43A.toInt(), R.string.paint_yellow);

    companion object {
        /** Null: as on the car's picture. */
        fun of(name: String) = entries.firstOrNull { it.name == name }
    }
}

/** The colours on the car's side picture. Measured once, and again when the pictures were downloaded again. */
internal object PictureColors {
    private var known: Pair<String, CarColors>? = null
    private var missed: Pair<String, Long>? = null

    suspend fun of(ctx: Context, urls: List<String>, version: Int): CarColors? {
        val key = "$version " + urls.joinToString(" ")
        known?.takeIf { it.first == key }?.let { return it.second }
        // The server may be away: not asked again at every look at the map.
        if (urls.isEmpty() || missed?.let { it.first == key && System.currentTimeMillis() - it.second < RETRY_MS } == true) return null
        val loader = coil.Coil.imageLoader(ctx)
        val cars = urls.mapNotNull { (loader.execute(carRequest(ctx, it, CAR_PX_SMALL).build()) as? SuccessResult)?.drawable?.toBitmap() }
        val colors = withContext(Dispatchers.Default) {
            // Seen from the side a car is longest.
            cars.maxByOrNull { it.width.toFloat() / it.height }?.let { b ->
                val px = IntArray(b.width * b.height)
                b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                CarColors.measure(px, b.width, b.height)
            }
        }
        if (colors != null) known = key to colors else missed = key to System.currentTimeMillis()
        return colors
    }

    private const val RETRY_MS = 10 * 60_000L
}

/** Colours of the car on the map: chosen in the settings, else those of its picture, else grey. */
@Composable
internal fun carColors(vm: MainViewModel): CarColors {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val urls = vehicles.firstOrNull { it.id == s.selectedVehicleId }?.pictures.orEmpty()
    val version = CarPictures.version.intValue
    val body = CarPaint.of(s.carBody); val roof = CarPaint.of(s.carRoof)
    val needed = !s.mapArrow && (body == null || roof == null)
    val picture by produceState<CarColors?>(null, urls, version, needed) { value = if (needed) PictureColors.of(ctx, urls, version) else null }
    return CarColors(body?.argb ?: picture?.body ?: CarPaint.GREY.argb, roof?.argb ?: picture?.roof ?: CarPaint.GREY.argb)
}

/**
 * What marks the car on the map, with a name that is the same for the same picture. The map is turned by
 * [bearing] and tilted by [tilt] degrees; while it is [moving] a rougher picture has to do.
 */
@Composable
internal fun carMark(vm: MainViewModel, heading: Double?, bearing: Double = 0.0, tilt: Double = 0.0, moving: Boolean = false): Pair<String, Bitmap> {
    val p = P.c
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val colors = carColors(vm)
    val active = p.active.toArgb()
    val ground = mapGround(p.dark)
    // In small steps, so that few pictures are needed. An unknown direction is drawn as north, the arrow as a dot.
    val turn = if (heading == null && s.mapArrow) null else (((heading ?: 0.0) - bearing) / STEP).roundToInt().mod(360 / STEP) * STEP
    val slant = (tilt / STEP).roundToInt() * STEP
    val rough = moving && !s.mapArrow && slant >= FROM_ABOVE
    return remember(s.mapArrow, colors, active, ground, turn, slant, rough) {
        val name = "$active.$ground.$turn.$slant"
        if (s.mapArrow) "arrow.$name" to arrowMark(ctx, active, ground, turn, slant)
        else "car.$name.${colors.body}.${colors.roof}.$rough" to
            if (slant < FROM_ABOVE) carTop(ctx, colors, active, p.dark, turn ?: 0) else carTilted(ctx, colors, active, turn ?: 0, slant, rough)
    }
}

/** Degrees between two pictures of the car. */
private const val STEP = 3
/** Up to this tilt the car is seen from above. */
private const val FROM_ABOVE = 9

/** The car on the tilted map, as long as the one seen from above. */
internal fun carTilted(ctx: Context, colors: CarColors, active: Int, turn: Int, tilt: Int, rough: Boolean) = mapBitmap(ctx, 80f, 80f) { c ->
    val dp = c.width / 80f
    val r = c.width / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    c.save()
    // On the ground, so as flat as the map.
    c.translate(r, r); c.scale(1f, flatness(tilt))
    paint.color = active; paint.alpha = 36; c.drawCircle(0f, 0f, 27 * dp, paint); paint.alpha = 255
    c.rotate(turn.toFloat()); c.scale(0.55f, 1f)
    paint.color = 0xFF000000.toInt()
    paint.shader = RadialGradient(0f, 0f, 34 * dp, intArrayOf(0x99000000.toInt(), 0x80000000.toInt(), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    c.drawCircle(0f, 0f, 34 * dp, paint)
    c.restore()
    val car = Car3D.draw(c.width, 15.0 * dp, turn.toDouble(), tilt.toDouble(), colors.body, colors.roof, rough)
    c.drawBitmap(Bitmap.createBitmap(car, c.width, c.width, Bitmap.Config.ARGB_8888), null, Rect(0, 0, c.width, c.width), null)
}

/** How much shorter the ground looks from bottom to top. */
private fun flatness(tilt: Int) = cos(tilt * PI / 180).toFloat()

/** Draws around the middle with the front up; one unit is 0.9 dp. */
private fun mark(ctx: Context, active: Int, turn: Int, tilt: Int = 0, draw: (Canvas, Paint) -> Unit) = mapBitmap(ctx, SIZE * UNIT, SIZE * UNIT) { c ->
    c.translate(c.width / 2f, c.height / 2f)
    c.scale(c.width / SIZE, c.width / SIZE * flatness(tilt))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    paint.color = active; paint.alpha = 36; c.drawCircle(0f, 0f, 30f, paint); paint.alpha = 255
    c.rotate(turn.toFloat())
    draw(c, paint)
}

/** An arrow in the direction of the car, or a dot when it is not known. */
private fun arrowMark(ctx: Context, active: Int, ground: Int, turn: Int?, tilt: Int) = mark(ctx, active, turn ?: 0, tilt) { c, paint ->
    val shape = if (turn == null) Path().apply { addCircle(0f, 0f, 10f, Path.Direction.CW) } else path("M0 -20 L13 16 L0 9 L-13 16Z")
    paint.color = ground; paint.style = Paint.Style.STROKE; paint.strokeWidth = 5f; c.drawPath(shape, paint)
    paint.color = active; paint.style = Paint.Style.FILL; c.drawPath(shape, paint)
}

/** The car seen from above. Trim, glass and lights keep their colours. */
private fun carTop(ctx: Context, colors: CarColors, active: Int, dark: Boolean, turn: Int) = mark(ctx, active, turn) { c, paint ->
    fun fill(shape: Path, color: Int) { paint.style = Paint.Style.FILL; paint.color = color; c.drawPath(shape, paint) }
    fun shade(shape: Path, x0: Float, y0: Float, x1: Float, y1: Float, stops: List<Pair<Float, Long>>) {
        paint.style = Paint.Style.FILL; paint.color = 0xFF000000.toInt()
        paint.shader = LinearGradient(x0, y0, x1, y1, stops.map { it.second.toInt() }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        c.drawPath(shape, paint)
        paint.shader = null
    }
    fun line(shape: String, color: Long, width: Float) { paint.style = Paint.Style.STROKE; paint.strokeWidth = width; paint.color = color.toInt(); c.drawPath(path(shape), paint) }

    paint.color = 0x59000000; c.drawOval(-13.5f, -24f, 16.5f, 30f, paint)
    paint.color = 0xFF0B0C0E.toInt()
    for (x in listOf(-14.5f, 9.5f)) for (y in listOf(-21f, 12f)) c.drawRoundRect(x, y, x + 5, y + 9, 2f, 2f, paint)
    val body = path(BODY); val roof = path(ROOF)
    fill(body, colors.body)
    fill(path("M-12.5 -11 L-16 -10 L-15.5 -8 L-12.5 -8.5Z M12.5 -11 L16 -10 L15.5 -8 L12.5 -8.5Z"), colors.body)
    shade(body, -13f, 0f, 13f, 0f, listOf(0f to 0x59000000, 0.3f to 0x2EFFFFFF, 0.55f to 0x0DFFFFFF, 1f to 0x66000000))
    line("M-12.6 -8 L-12.9 14 M12.6 -8 L12.9 14", 0xFFC3C8CE, 1.4f)
    val glass = listOf(0f to 0xFF3A4654, 0.45f to 0xFF7D8B99, 1f to 0xFF202831)
    shade(path("M-10 -14 C-5 -18 5 -18 10 -14 L8.5 -6 C3 -7.5 -3 -7.5 -8.5 -6Z"), -10f, 0f, 10f, 0f, glass)
    fill(roof, colors.roof)
    shade(roof, -9f, -6f, 9f, 16f, listOf(0f to 0x4DFFFFFF, 0.5f to 0x00FFFFFF, 0.5f to 0x00000000, 1f to 0x4D000000))
    line("M-6 -2 L-6.2 12 M6 -2 L6.2 12", 0x59000000, 1f)
    shade(path("M-9 17 C-3 18.5 3 18.5 9 17 L8.6 23 C3 24.5 -3 24.5 -8.6 23Z"), -9f, 0f, 9f, 0f, glass)
    line("M-10.5 -27 L-6 -29.5 M10.5 -27 L6 -29.5", 0xFFFFF6D0, 1.8f)
    line("M-11 27 L-6 28.5 M11 27 L6 28.5", 0xFFE5534B, 1.8f)
    line(BODY, if (dark) 0xD9E6E8EB else 0x991B1E22, 1.3f)
}

private fun path(data: String): Path = PathParser.createPathFromPathData(data)

private const val BODY = "M-12 -24 C-12 -29 -7 -31 0 -31 C7 -31 12 -29 12 -24 L13 22 C13 28 8 30 0 30 C-8 30 -13 28 -13 22Z"
private const val ROOF = "M-8.6 -5 L-9 15 C-3 16 3 16 9 15 L8.6 -5 C3 -6.3 -3 -6.3 -8.6 -5Z"
private const val SIZE = 70f
private const val UNIT = 0.9f
