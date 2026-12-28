package app.plumen.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.ui.P
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far the panel of the route is swiped down: 0 shows the whole plan, 1 only its most important numbers, so that the map is free. */
@Stable
internal class PanelStep(private val scope: CoroutineScope, private val still: Boolean) {
    private val at = Animatable(0f)
    /** Pixels between the two. */
    private var way = 1f

    val value get() = at.value
    val whole by derivedStateOf { at.value == 0f }
    /** It stands still in one of the two. */
    val resting by derivedStateOf { at.value == 0f || at.value == 1f }

    fun to(small: Boolean) { scope.launch { (if (small) 1f else 0f).let { if (still) at.snapTo(it) else at.animateTo(it, tween(300)) } } }
    fun drag(pixels: Float) { scope.launch { at.snapTo((at.value + pixels / way).coerceIn(0f, 1f)) } }
    /** The finger is up: on to where it was going, or to the nearer one. */
    fun release(speed: Float) = to(small(at.value, speed))
    fun measured(whole: Int, small: Int) { way = (whole - small).coerceAtLeast(1).toFloat() }

    /** The list scrolls first; only what it leaves over at its top moves the panel. */
    val scroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (value == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
            drag(available.y); return Offset(0f, available.y)
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
            drag(available.y); return Offset(0f, available.y)
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (value == 0f) return Velocity.Zero
            release(available.y); return available
        }
    }

    companion object {
        /** Pixels per second that count as a swipe. */
        private const val SWIPE = 900f
        fun small(at: Float, speed: Float) = if (speed > SWIPE) true else if (speed < -SWIPE) false else at > 0.5f
    }
}

/**
 * The panel of a planned route in its two steps. [small] lies over [whole] and comes into view on the way down.
 * [news]: something new stands in the whole plan while only the small one is shown.
 */
@Composable
internal fun RoutePanel(step: PanelStep, news: Boolean, modifier: Modifier, small: @Composable () -> Unit, whole: @Composable () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(18.dp)
    val drags = rememberDraggableState { step.drag(it) }
    Layout(
        content = {
            Column { Handle(R.string.route_show_map, false) { step.to(small = true) }; whole() }
            // A tap anywhere on it but on its button brings the plan back.
            Column(Modifier.background(p.card).clickable(remember { MutableInteractionSource() }, null) { step.to(small = false) }) { Handle(R.string.route_show_plan, news) { step.to(small = false) }; small() }
        },
        modifier = modifier.clip(shape).background(p.card).border(1.dp, p.border.copy(alpha = 0.6f), shape).nestedScroll(step.scroll)
            .draggable(drags, Orientation.Vertical, onDragStopped = { step.release(it) }),
    ) { parts, room ->
        val full = parts[0].measure(room.copy(minWidth = room.maxWidth, minHeight = 0))
        val low = parts[1].measure(room.copy(minWidth = room.maxWidth, minHeight = 0))
        step.measured(full.height, low.height)
        val t = step.value
        layout(room.maxWidth, (full.height + (low.height - full.height) * t).toInt()) {
            if (t < 1f) full.place(0, 0)
            if (t > 0f) low.placeWithLayer(0, 0) { alpha = (2 * t).coerceAtMost(1f) }
        }
    }
}

/** The bar at the top of the panel, with a dot when there is something new below it. */
@Composable
private fun Handle(says: Int, news: Boolean, onClick: () -> Unit) {
    val p = P.c
    val text = stringResource(says)
    Box(
        Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick).semantics { contentDescription = text }.padding(top = 10.dp, bottom = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.silver.copy(alpha = 0.7f)))
        if (news) Box(Modifier.offset(x = 28.dp).size(7.dp).clip(CircleShape).background(p.active))
    }
}
