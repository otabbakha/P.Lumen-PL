package app.plumen.ui

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.plumen.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Something that can be put away: with the close button inside [content] it fades out, with a swipe
 * to the right it slides out; then the space closes. [onGone] comes once, at the end or when the
 * screen goes away in between. [key]: what is shown, a new one starts afresh.
 *
 * Only a swipe to the right is taken: to the left it still turns to the next tab, down it refreshes.
 */
@Composable
fun Dismissible(key: Any, enabled: Boolean, onGone: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    val still = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val gone by rememberUpdatedState(onGone)
    var x by remember(key) { mutableFloatStateOf(0f) }
    var fade by remember(key) { mutableFloatStateOf(1f) }
    var room by remember(key) { mutableFloatStateOf(1f) }
    var leaving by remember(key) { mutableStateOf(false) }

    fun leave(slideTo: Float?, velocity: Float = 0f) {
        if (leaving) return
        leaving = true
        val done = gone
        scope.launch {
            try {
                if (!still) {
                    if (slideTo != null) animate(x, slideTo, velocity, tween(SLIDE_MS, easing = EaseOut)) { v, _ -> x = v }
                    else animate(1f, 0f, animationSpec = tween(FADE_MS)) { v, _ -> fade = v }
                    animate(1f, 0f, animationSpec = tween(ROOM_MS, easing = EaseOut)) { v, _ -> room = v }
                }
            } finally { done() }
        }
    }

    Box(
        Modifier
            .layout { m, c ->
                val pl = m.measure(c)
                layout(pl.width, (pl.height * room).roundToInt()) { pl.place(0, 0) }
            }
            .pointerInput(key, enabled, leaving) {
                if (leaving) {
                    // Invisible by now: its buttons must not work any more.
                    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                }
                if (!enabled) return@pointerInput
                var back: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var over = 0f
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, o -> if (o > 0f) { change.consume(); over = o } } ?: return@awaitEachGesture
                    back?.cancel()
                    x += over
                    val speed = VelocityTracker()
                    speed.addPosition(start.uptimeMillis, start.position)
                    val lifted = horizontalDrag(start.id) {
                        speed.addPosition(it.uptimeMillis, it.position)
                        x = (x + it.positionChange().x).coerceAtLeast(0f)
                        it.consume()
                    }
                    val v = speed.calculateVelocity().x
                    if (lifted && swipedAway(x, size.width.toFloat(), v, FLING.toPx())) leave(size.width.toFloat(), v)
                    else back = scope.launch { animate(x, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { to, _ -> x = to } }
                }
            }
            .graphicsLayer {
                val out = if (size.width > 0f) (x / size.width).coerceIn(0f, 1f) else 0f
                translationX = x
                rotationZ = TILT * out
                alpha = fade * (1f - out)
            },
    ) { content { leave(null) } }
}

/** Whether letting go at [x] of [width] puts the card away: far enough, or thrown to the right; thrown back it stays. */
internal fun swipedAway(x: Float, width: Float, velocity: Float, fling: Float): Boolean = when {
    x <= 0f || velocity <= -fling -> false
    velocity >= fling -> true
    else -> x >= width * 0.4f
}

/** The × of a card: takes the room of its symbol, but can be tapped on 44 dp. */
@Composable
fun CloseButton(onClick: () -> Unit) {
    Box(Modifier.size(20.dp).requiredSize(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Ic.close, stringResource(R.string.close), tint = P.c.muted, modifier = Modifier.size(20.dp))
    }
}

private const val FADE_MS = 300
private const val SLIDE_MS = 280
private const val ROOM_MS = 420
private const val TILT = 3f
private val FLING = 800.dp
