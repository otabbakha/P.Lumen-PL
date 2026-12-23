package app.plumen.ui

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.plumen.R
import app.plumen.domain.DayPlan

/** One part of a trip on the map: along the [road], or a straight line between two places. */
data class DayLine(val points: List<DayPlan.Point>, val road: Boolean)

/** The way of one shown trip over its stops; [id] is that of its first part. */
data class DayRoute(val id: Long, val lines: List<DayLine>)

/** A place of the day with its name, once it is known. */
data class DayStop(val at: DayPlan.Point, val name: String?)

/**
 * Dots with their names in small fields. A name goes to the side with more room and is shortened
 * there when it does not fit; it is left out where it would cover another one or [keep]: places of
 * the map with something on top of them, from its width and height.
 */
private class StopPins(private val ctx: Context, private val dot: Int, ink: Int, private val paper: Int) {
    private val dp = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * dp * ctx.resources.configuration.fontScale; color = ink }
    private val field = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; alpha = 217 }
    private val look = "$dot.$ink.$paper"
    private val round = mapBitmap(ctx, 16f, 16f) { c ->
        fill.color = paper; c.drawCircle(8f * dp, 8f * dp, 8f * dp, fill)
        fill.color = dot; c.drawCircle(8f * dp, 8f * dp, 6f * dp, fill)
    }

    fun dots(stops: List<DayStop>) = stops.map { MapPin(it.at, "stop.$look", round) }

    fun names(stops: List<DayStop>, map: MapState, keep: (Float, Float) -> List<RectF>): List<MapPin> {
        val at = stops.map { map.pixel(it.at) ?: return emptyList() }
        val width = map.size.width.toFloat()
        val taken = at.mapTo(mutableListOf()) { RectF(it.x - 7f * dp, it.y - 7f * dp, it.x + 7f * dp, it.y + 7f * dp) }
        taken += keep(width, map.size.height.toFloat())
        val high = text.descent() - text.ascent() + 6f * dp
        val gap = 10f * dp; val edge = 4f * dp
        return stops.mapIndexedNotNull { i, s ->
            val name = s.name ?: return@mapIndexedNotNull null
            val x = at[i].x; val y = at[i].y
            if (x < 0 || x > width) return@mapIndexedNotNull null
            val full = minOf(text.measureText(name) + 14f * dp, width * 0.45f)
            val roomRight = width - edge - (x + gap); val roomLeft = x - gap - edge
            // The room of a side, at least enough for a few letters.
            fun right() = minOf(full, roomRight).takeIf { it >= minOf(full, 48f * dp) }?.let { RectF(x + gap, y - high / 2, x + gap + it, y + high / 2) }
            fun left() = minOf(full, roomLeft).takeIf { it >= minOf(full, 48f * dp) }?.let { RectF(x - gap - it, y - high / 2, x - gap, y + high / 2) }
            val sides = if (roomRight >= full || roomRight >= roomLeft) listOf(right(), left()) else listOf(left(), right())
            val r = sides.filterNotNull().firstOrNull { side -> taken.none { RectF.intersects(it, side) } } ?: return@mapIndexedNotNull null
            taken += r
            val tag = tag(name, r.width(), high)
            // The field stands beside the dot: the place is that far outside of its picture.
            MapPin(s.at, "name.$look.${tag.width}.$name", tag, x = if (r.left > x) -gap / tag.width else 1 + gap / tag.width)
        }
    }

    private fun tag(name: String, width: Float, high: Float) = mapBitmap(ctx, width / dp, high / dp) { c ->
        val pad = 7f * dp
        c.drawRoundRect(RectF(0f, 0f, width, high), high / 2, high / 2, field)
        val shown = TextUtils.ellipsize(name, text, width - 2 * pad + 1f, TextUtils.TruncateAt.END).toString()
        c.drawText(shown, pad, high / 2 - (text.ascent() + text.descent()) / 2, text)
    }
}

/** The first [part] of a way that draws itself. */
private fun List<MapPoint>.first(part: Float) = if (part >= 1f) this else subList(0, (size * part).toInt().coerceIn(2, size))

/**
 * The map of a day: its places, and a grey line for each trip; the [selected] one in the
 * active colour and the others paler. The car only reports where a trip starts and ends: the lines
 * follow calculated roads, and are straight and dotted where none is known. Not [interactive]: the
 * whole map is one tap target. [hint] stands in a small field at the bottom left.
 */
@Composable
fun DayMap(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, modifier: Modifier = Modifier, hint: String? = null, interactive: Boolean = false, onClick: () -> Unit = {}) {
    val p = P.c
    val ctx = LocalContext.current
    val map = rememberMapState()
    val places = stops.map { it.at }
    val corners = remember(places, routes) {
        val all = places + routes.flatMap { r -> r.lines.flatMap { it.points } }
        if (places.size < 2) places else listOf(MapPoint(all.minOf { it.lat }, all.minOf { it.lon }), MapPoint(all.maxOf { it.lat }, all.maxOf { it.lon }))
    }
    // The whole day in view, also when a further place or a road that leads further out comes in.
    LaunchedEffect(map.ready, map.size, corners) {
        if (!map.ready) return@LaunchedEffect
        if (corners.size > 1) map.fit(corners, map.size.width / 6, map.size.height / 6) else corners.firstOrNull()?.let { map.show(it, 14.0) }
    }
    // A picked trip draws itself along its roads, also when they come in later.
    val drawn = routes.firstOrNull { it.id == selected }?.let { r -> r.id to r.lines.count { it.road } }
    var part by remember(drawn) { mutableStateOf(if (drawn != null && drawn.second > 0) 0f else 1f) }
    LaunchedEffect(drawn) {
        if (part < 1f) animate(0f, 1f, animationSpec = tween(700, easing = FastOutSlowInEasing)) { v, _ -> part = v }
    }
    var foot by remember { mutableStateOf(0) }
    val active = p.active
    val lines = remember(routes, selected, part, active) {
        routes.sortedBy { it.id == selected }.flatMap { r ->
            val on = r.id == selected
            r.lines.filter { it.points.size > 1 }.map { way ->
                MapLine(
                    if (on && way.road) way.points.first(part) else way.points,
                    (if (on) active else Color(0xFF8A9099).copy(alpha = if (selected != null) 0.4f else 1f)).toArgb(),
                    if (on) 5f else if (way.road) 3.5f else 3f,
                    dotted = !way.road,
                )
            }
        }
    }
    val stopPins = remember(ctx, p.card, p.text) { StopPins(ctx, Color(0xFF8A919C).toArgb(), p.text.toArgb(), p.card.toArgb()) }
    // The names find their places anew whenever the map comes to rest.
    val pins = remember(stopPins, stops, map.ready, map.size, map.rests, foot) {
        val dp = map.density
        stopPins.dots(stops) + if (!map.ready) emptyList() else stopPins.names(stops, map) { w, h ->
            // The button at the top right and the line at the bottom.
            listOfNotNull(RectF(w - 46f * dp, 0f, w, 46f * dp).takeIf { !interactive }, RectF(0f, h - foot, w, h))
        }
    }
    Box(modifier) {
        VectorMap(map, lines, pins, Modifier.fillMaxSize(), interactive)
        if (!interactive) {
            // Catches every tap so the small map does not move inside the page.
            val none = remember { MutableInteractionSource() }
            Box(Modifier.fillMaxSize().clickable(interactionSource = none, indication = null, onClick = onClick))
        }
        // Both in one row, whose place the names keep free.
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().onSizeChanged { foot = it.height }.padding(start = 8.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) {
                if (hint != null) Txt(
                    hint, size = 11, color = p.muted,
                    modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(8.dp)).background(p.card.copy(alpha = 0.88f)).padding(horizontal = 8.dp, vertical = 1.dp),
                )
            }
            MapCredit(links = interactive)
        }
    }
}

/**
 * Required credit for the map and its data. With [links] it opens their pages, and "Fix the map"
 * the page to report a mistake, as the OpenStreetMap services ask for. No position is sent.
 */
@Composable
internal fun MapCredit(modifier: Modifier = Modifier, links: Boolean = true) {
    val ctx = LocalContext.current
    val ink = Color(0xFF4A505A)
    fun open(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    Row(modifier.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.75f))) {
        val space = if (links) Modifier.padding(horizontal = 6.dp, vertical = 6.dp) else Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        Txt("© OpenMapTiles", size = 9, color = ink, maxLines = 1, modifier = (if (links) Modifier.clickable(role = Role.Button) { open("https://openmaptiles.org/") } else Modifier).then(space))
        Txt("© OpenStreetMap", size = 9, color = ink, maxLines = 1, modifier = (if (links) Modifier.clickable(role = Role.Button) { open("https://www.openstreetmap.org/copyright") } else Modifier).then(space))
        if (links) Txt(stringResource(R.string.fix_map), size = 9, color = ink, maxLines = 1, modifier = Modifier.clickable(role = Role.Button) { open("https://www.openstreetmap.org/fixthemap") }.then(space))
    }
}

/** The same map over the whole screen, movable and zoomable. */
@Composable
fun DayMapDialog(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, hint: String?, onDismiss: () -> Unit) {
    val p = P.c
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(p.background)) {
            DayMap(routes, stops, selected, Modifier.fillMaxSize().navigationBarsPadding(), hint, interactive = true)
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(44.dp).clip(CircleShape)
                    .background(p.card).border(1.5.dp, p.border, CircleShape).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.close, null, tint = p.text, modifier = Modifier.size(20.dp)) }
        }
    }
}
