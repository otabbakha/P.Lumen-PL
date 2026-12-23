package app.plumen.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * A page that slides in over a tab and goes back like the pages of the settings: while the back
 * gesture is swiped, it follows the finger and the tab shows behind it. [behind] stays composed,
 * so it is as it was left. [active]: the tab is the one on screen, so "back" is meant for it.
 */
@Composable
internal fun <T : Any> SlideOver(page: T?, active: Boolean, onBack: () -> Unit, behind: @Composable () -> Unit, content: @Composable (T) -> Unit) {
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(page) }
    val slide = remember { Animatable(if (page != null) 0f else 1f) } // 0 = page fully shown, 1 = slid away
    var dir by remember { mutableFloatStateOf(1f) }                   // +1 slides to the right, -1 to the left
    LaunchedEffect(page) {
        if (page != null) {
            if (shown == null) { dir = 1f; slide.snapTo(1f) }
            shown = page
            slide.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
        } else if (shown != null) {
            slide.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
            shown = null
        }
    }
    PredictiveBackHandler(enabled = active && page != null) { events ->
        try {
            events.collect { e ->
                dir = if (e.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                slide.snapTo(e.progress * 0.85f)
            }
            onBack()
        } catch (e: CancellationException) {
            scope.launch { slide.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) }
            throw e
        }
    }
    Box(Modifier.fillMaxSize()) {
        val current = shown
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val k = slide.value
                    translationX = if (current == null) 0f else -dir * (1f - k) * size.width * 0.22f
                    alpha = if (current == null) 1f else if (k > 0f) 0.55f + 0.45f * k else 0f
                }
                // Covered: not there for a screen reader either.
                .then(if (current != null) Modifier.clearAndSetSemantics { } else Modifier),
        ) { behind() }
        if (current != null) Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val k = slide.value
                    translationX = dir * k * size.width
                    val sc = 1f - 0.06f * (k * 2f).coerceAtMost(1f)
                    scaleX = sc; scaleY = sc
                    val corner = (k * 4f).coerceAtMost(1f) * 28f
                    shape = RoundedCornerShape(corner.dp); clip = corner > 0f
                    shadowElevation = if (k > 0f) 16.dp.toPx() else 0f
                }
                .background(P.c.background),
        ) { content(current) }
    }
}
