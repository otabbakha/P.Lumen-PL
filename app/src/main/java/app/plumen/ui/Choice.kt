package app.plumen.ui

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** Room around the menu inside its window, for the shadow. */
private val MenuMargin = 16.dp
private val MenuGap = 6.dp

/** Bordered selector that unfolds the app's own menu right below it, exactly as wide (year, month). */
@Composable
fun <T> Picker(selected: T, options: List<Pair<T, String>>, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val p = P.c
    var open by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(220, easing = FastOutSlowInEasing), label = "chevron")
    Box(modifier.onGloballyPositioned { anchor = it.boundsInWindow() }) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).plumenBorder(interaction, open, shape).clip(shape).background(p.surface)
                .clickable(interaction, null, role = Role.DropdownList) { open = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(options.firstOrNull { it.first == selected }?.second.orEmpty(), size = 14, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Icon(Ic.down, null, tint = p.text, modifier = Modifier.size(16.dp).rotate(turn))
        }
        PickerMenu(open, anchor, selected, options, { open = false }) { open = false; onPick(it) }
    }
}

@Composable
private fun <T> PickerMenu(open: Boolean, anchor: Rect, selected: T, options: List<Pair<T, String>>, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = open
    if (!shown.currentState && !shown.targetState) return

    val p = P.c
    val density = LocalDensity.current
    val screen = LocalView.current.rootView.height
    val bottomInset = WindowInsets.navigationBars.getBottom(density)
    // Down to just above the bottom bar; upwards only when there is clearly more room.
    val (below, above) = with(density) {
        (screen - anchor.bottom - bottomInset).toDp() - BottomBarHeight - MenuGap - 8.dp to anchor.top.toDp() - MenuGap - 40.dp
    }
    val up = below < 180.dp && above > below
    val room: Dp = (if (up) above else below).coerceAtLeast(96.dp)
    val place = remember(up, density) { MenuPlace(up, with(density) { MenuMargin.roundToPx() }, with(density) { MenuGap.roundToPx() }) }

    Popup(place, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
        val unfold by rememberTransition(shown, label = "menu").animateFloat({ tween(220, easing = FastOutSlowInEasing) }, label = "unfold") { if (it) 1f else 0f }
        val shape = RoundedCornerShape(16.dp)
        Box(Modifier.padding(MenuMargin)) {
            Column(
                Modifier
                    .graphicsLayer {
                        scaleY = 0.6f + 0.4f * unfold
                        alpha = unfold
                        transformOrigin = TransformOrigin(0.5f, if (up) 1f else 0f)
                    }
                    .width(with(density) { anchor.width.toDp() })
                    .heightIn(max = room)
                    .shadow(8.dp, shape)
                    .clip(shape)
                    .background(p.card)
                    .border(1.dp, p.border, shape)
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
            ) {
                options.forEachIndexed { i, (v, label) ->
                    if (i > 0) Divider()
                    Txt(
                        label, size = 15, color = if (v == selected) p.active else p.text, maxLines = 1,
                        modifier = Modifier.fillMaxWidth()
                            .selectable(v == selected, enabled = open, role = Role.RadioButton) { onPick(v) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

/** Below the button, or above it when [up]; [margin] is the empty room around the menu. */
private class MenuPlace(private val up: Boolean, private val margin: Int, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset(
        anchorBounds.left - margin,
        if (up) anchorBounds.top - gap + margin - popupContentSize.height else anchorBounds.bottom + gap - margin,
    )
}

/**
 * Connected choice: one shared area, and behind the chosen option a glowing pill that glides to the
 * next one. [fit]: a long label gets twice the width of the short ones, for many options in one row.
 */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, fit: Boolean = false, onSelect: (T) -> Unit) {
    val p = P.c
    val weights = options.map { (_, label) -> if (fit && label.length > 3) 2f else 1f }
    val at = options.indexOfFirst { it.first == selected }
    val glide = tween<Float>(320, easing = FastOutSlowInEasing)
    val start by animateFloatAsState(weights.take(at.coerceAtLeast(0)).sum() / weights.sum(), glide, label = "pill start")
    val width by animateFloatAsState(weights.getOrElse(at) { 0f } / weights.sum(), glide, label = "pill width")
    val shape = RoundedCornerShape(14.dp)
    androidx.compose.runtime.SideEffect { android.util.Log.i("SEG", "shown $at") }
    val pick by rememberUpdatedState(onSelect)
    Row(
        modifier.fillMaxWidth().background(p.card, shape).border(1.dp, p.border, shape).padding(3.dp)
            .drawBehind {
                if (at < 0) return@drawBehind
                val from = Offset(size.width * start, 0f)
                val pill = Size(size.width * width, size.height)
                val corner = CornerRadius(11.dp.toPx())
                for (i in 5 downTo 1) drawRoundRect(p.active.copy(alpha = 0.035f * (6 - i)), from, pill, corner, Stroke(14.dp.toPx() * i / 5))
                drawRoundRect(p.card, from, pill, corner)
                drawRoundRect(p.active.copy(alpha = 0.10f), from, pill, corner)
                val line = 1.5.dp.toPx()
                drawRoundRect(p.active, from + Offset(line / 2, line / 2), Size(pill.width - line, pill.height - line), corner, Stroke(line))
            }
            .then(if (app.plumen.tmpPage == "tipsold") Modifier else Modifier.pointerInput(weights) {
                // A finger that rolls a little sideways still means the option it is on. Without this
                // the page behind takes the touch as the start of a swipe, and the tap is lost.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var x = down.position.x
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume(); x = c.position.x } ?: return@awaitEachGesture
                    val up = horizontalDrag(drag.id) { c -> c.consume(); x = c.position.x }
                    val on = optionAt(weights, x / size.width)
                    if (up && on != null && on == optionAt(weights, down.position.x / size.width)) { android.util.Log.i("SEG", "pick ${options[on].first} roll"); pick(options[on].first) }
                }
            })
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, (v, label) ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val color by animateColorAsState(if (i == at || pressed) p.text else if (p.dark) p.silver else p.muted, tween(250), label = "label")
            Box(
                Modifier.weight(weights[i]).heightIn(min = 42.dp).selectable(i == at, interaction, null, role = Role.RadioButton) { android.util.Log.i("SEG", "pick $v tap"); onSelect(v) }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Txt(label, size = 14, color = color, weight = if (i == at) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1) }
        }
    }
}

/** Which option lies at [x], 0..1 across the row; null outside of it. */
internal fun optionAt(weights: List<Float>, x: Float): Int? {
    if (x < 0f || x >= 1f) return null
    var end = 0f
    return weights.indexOfFirst { end += it / weights.sum(); x < end }.takeIf { it >= 0 } ?: weights.lastIndex
}
