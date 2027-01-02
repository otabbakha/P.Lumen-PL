package app.plumen.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.plumen.R
import app.plumen.domain.DayPlan

/** One part of a trip on the map: along the [road], or a straight line between two places. */
data class DayLine(val points: List<DayPlan.Point>, val road: Boolean)

/** The way of one shown trip over its stops, from the first to the last of its [ends]; [id] is that of its first part. */
data class DayRoute(val id: Long, val lines: List<DayLine>, val ends: List<DayPlan.Point> = emptyList())

/** A place of the day with its name, once it is known. */
data class DayStop(val at: DayPlan.Point, val name: String?)

/**
 * Dots with their names in small fields. A name goes to the side with more room and is shortened
 * there when it does not fit; it is left out where it would cover another one or [keep]: places of
 * the map with something on top of them, from its width and height.
 */
private class StopPins(private val ctx: Context, dot: Int, ink: Int, paper: Int, active: Int, ground: Int) {
    private val dp = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * dp * ctx.resources.configuration.fontScale; color = ink }
    private val field = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; alpha = 217 }
    private val look = "$dot.$ink.$paper.$active"
    private val round = circle(paper, dot)
    private val end = circle(ground, active)

    private fun circle(edge: Int, inner: Int) = mapBitmap(ctx, 16f, 16f) { c ->
        fill.color = edge; c.drawCircle(8f * dp, 8f * dp, 8f * dp, fill)
        fill.color = inner; c.drawCircle(8f * dp, 8f * dp, 6f * dp, fill)
    }

    /** The [ends] of the picked trip in the active colour, above the others. */
    fun dots(stops: List<DayStop>, ends: List<DayPlan.Point>) = stops.sortedBy { it.at in ends }.map {
        if (it.at in ends) MapPin(it.at, "end.$look", end) else MapPin(it.at, "stop.$look", round)
    }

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

/**
 * The map of a day: its places, and a grey line for each trip; the [selected] one in the
 * active colour and the others paler. The car only reports where a trip starts and ends: the lines
 * follow calculated roads, and are straight and dotted where none is known. Not [interactive]: the
 * whole map is one tap target. [hint] stands in a small field at the bottom left, or in a card with
 * the [caption] of the picked trip when the map is [interactive].
 */
@Composable
fun DayMap(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, modifier: Modifier = Modifier, hint: String? = null, interactive: Boolean = false, caption: Pair<String, String>? = null, onClick: () -> Unit = {}) {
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
        if (corners.size > 1) map.size.let { map.fit(corners, MapFree(it.width / 6, it.height / 6, it.width / 6, it.height / 6)) } else corners.firstOrNull()?.let { map.show(it, 14.0) }
    }
    // A picked trip draws itself along its roads, also when they come in later.
    val drawn = routes.firstOrNull { it.id == selected }?.let { r -> r.id to r.lines.count { it.road } }
    var part by remember(drawn) { mutableStateOf(if (drawn != null && drawn.second > 0) 0f else 1f) }
    LaunchedEffect(drawn) {
        if (part < 1f) animate(0f, 1f, animationSpec = tween(1000, easing = FastOutSlowInEasing)) { v, _ -> part = v }
    }
    var foot by remember { mutableStateOf(0) }
    val active = p.active
    val ground = mapGround(p.dark)
    val lines = remember(routes, selected, part, active, ground) {
        val (on, off) = routes.partition { it.id == selected }
        val grey = Color(0xFF8A9099).copy(alpha = if (selected != null) 0.4f else 1f).toArgb()
        val roads = on.flatMap { it.lines }.filter { it.road }.map { wayLines(it.points.first(part), active.toArgb(), ground) }
        off.flatMap { it.lines }.map { MapLine(it.points, grey, if (it.road) 3.5f else 3f, dotted = !it.road) } +
            on.flatMap { it.lines }.filter { !it.road }.map { MapLine(it.points, active.toArgb(), 5f, dotted = true) } +
            // The edges first, so that none lies on the next part of the way.
            roads.map { it.first() } + roads.map { it.last() }
    }
    val ends = remember(routes, selected) { routes.firstOrNull { it.id == selected }?.ends.orEmpty() }
    val stopPins = remember(ctx, p.card, p.text, active, ground) { StopPins(ctx, Color(0xFF8A919C).toArgb(), p.text.toArgb(), p.card.toArgb(), active.toArgb(), ground) }
    // The names find their places anew whenever the map comes to rest.
    val pins = remember(stopPins, stops, ends, map.ready, map.size, map.rests, foot) {
        val dp = map.density
        stopPins.dots(stops, ends) + if (!map.ready) emptyList() else stopPins.names(stops, map) { w, h ->
            // The round button at the top and what stands at the bottom.
            listOf(if (interactive) RectF(0f, 0f, 76f * dp, 100f * dp) else RectF(w - 46f * dp, 0f, w, 46f * dp), RectF(0f, h - foot, w, h))
        }
    }
    Box(modifier) {
        VectorMap(map, lines, pins, Modifier.fillMaxSize(), interactive)
        if (!interactive) {
            // Catches every tap so the small map does not move inside the page.
            val none = remember { MutableInteractionSource() }
            Box(Modifier.fillMaxSize().clickable(interactionSource = none, indication = null, onClick = onClick))
        }
        if (interactive) Card(Modifier.align(Alignment.BottomCenter).onSizeChanged { foot = it.height }.navigationBarsPadding().padding(14.dp).fillMaxWidth(), padding = 14.dp) {
            if (caption != null) {
                Txt(caption.first, size = 15, weight = FontWeight.SemiBold, maxLines = 2)
                Txt(caption.second, size = 12, color = p.muted, modifier = Modifier.padding(top = 2.dp))
            }
            if (hint != null) Txt(hint, size = 12, color = p.muted, modifier = Modifier.padding(top = 2.dp))
            MapCredit(Modifier.padding(top = 2.dp).offset(x = (-6).dp), plain = true)
        }
        // Both on one strip down to the edge: no name of the map looks out below it. The names of the stops keep its place free.
        else Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().onSizeChanged { foot = it.height }.background(p.card).padding(start = 12.dp, end = 8.dp, top = 2.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (hint != null) Txt(
                    hint, size = 11, color = p.muted,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            MapCredit(links = false, plain = true)
        }
    }
}

/**
 * Required credit for the map and its data. With [links] it opens their pages, and "Fix the map"
 * the page to report a mistake, as the OpenStreetMap services ask for. No position is sent.
 * It lies [faint] on the map, with an edge in the colour of the ground like the names of the streets. [plain]: on a card instead.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun MapCredit(modifier: Modifier = Modifier, links: Boolean = true, plain: Boolean = false, faint: Float = 0.55f) {
    val p = P.c
    val ctx = LocalContext.current
    fun open(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    val edge = Color(mapGround(p.dark)); val wide = with(LocalDensity.current) { 2.5.dp.toPx() }
    @Composable fun Part(text: String, url: String) {
        val space = if (links) Modifier.padding(horizontal = 6.dp, vertical = 6.dp) else Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
        @Composable fun Line(color: Color, style: TextStyle = TextStyle(), modifier: Modifier = Modifier) = Text(text, fontSize = 9.sp, lineHeight = 13.sp, color = color, maxLines = 1, style = LocalTextStyle.current.merge(style), modifier = modifier)
        Box((if (links) Modifier.clickable(role = Role.Button) { open(url) } else Modifier).then(space)) {
            if (!plain) Line(edge, TextStyle(drawStyle = Stroke(wide, join = StrokeJoin.Round)), Modifier.clearAndSetSemantics { })
            Line(if (plain) p.muted else p.text)
        }
    }
    // In a large font "Improve this map" may have no room: then it is left out, not cut off.
    androidx.compose.foundation.layout.FlowRow(if (plain) modifier else modifier.alpha(faint), maxLines = 1) {
        Row {
            Part("© OpenMapTiles", "https://openmaptiles.org/")
            Part("© OpenStreetMap", "https://www.openstreetmap.org/copyright")
        }
        if (links) Part(stringResource(R.string.fix_map), "https://www.openstreetmap.org/fixthemap")
    }
}

/** The same map over the whole screen, movable and zoomable. It fades in and grows a little. */
@Composable
fun DayMapDialog(routes: List<DayRoute>, stops: List<DayStop>, selected: Long?, hint: String?, caption: Pair<String, String>?, onDismiss: () -> Unit) {
    val p = P.c
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { open = true }
    val there by animateFloatAsState(if (open) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "big map") { if (it == 0f) onDismiss() }
    Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = there; scaleX = 0.96f + 0.04f * there; scaleY = scaleX }.background(p.background)) {
            DayMap(routes, stops, selected, Modifier.fillMaxSize(), hint, interactive = true, caption = caption)
            Box(
                Modifier.align(Alignment.TopStart).statusBarsPadding().padding(14.dp).size(48.dp).clip(CircleShape)
                    .background(p.card).border(1.5.dp, p.border, CircleShape).clickable(role = Role.Button) { open = false },
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.back, stringResource(R.string.back), tint = p.text, modifier = Modifier.size(22.dp)) }
        }
    }
}
