package app.plumen.ui

import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild

/** Frosted glass on [ground], as in the bar at the bottom and in the titles of the sheets. */
@Composable
internal fun glass(ground: Color): HazeStyle {
    val p = P.c
    return HazeStyle(backgroundColor = ground, tint = HazeTint(p.card.copy(alpha = if (p.dark) 0.72f else 0.80f)), blurRadius = 24.dp, noiseFactor = 0.04f)
}

/** The handle of the sheet around, for a [GlassColumn] that draws it over its own content. */
internal val LocalSheetHandle = staticCompositionLocalOf<@Composable () -> Unit> { { } }

/** How far the content is scrolled when the glass is there as a whole (dp). */
private const val GLASS_AFTER = 24
/** The lower edge of the glass fades out over this height (dp). */
private const val GLASS_EDGE = 14

/**
 * Scrolls [content] below the handle and the [title] of a sheet, which stay and turn into frosted glass once
 * something is behind them. Before Android 12 nothing can be blurred: there they are plain, so no text shows through.
 */
@Composable
internal fun GlassColumn(scroll: ScrollState, title: @Composable () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = P.c
    val density = LocalDensity.current
    val haze = remember { HazeState() }
    var top by remember { mutableIntStateOf(0) }
    val style = glass(p.card)
    val seen = (scroll.value / with(density) { GLASS_AFTER.dp.toPx() }).coerceIn(0f, 1f)
    val edge = if (top == 0) 0.8f else 1f - with(density) { GLASS_EDGE.dp.toPx() } / top
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().haze(haze).background(p.card).verticalScroll(scroll)) {
            Spacer(Modifier.height(with(density) { top.toDp() }))
            content()
        }
        Box(Modifier.fillMaxWidth()) {
            Box(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !app.plumen.tmpPage.endsWith("_old")) Modifier.matchParentSize().hazeChild(haze, style) {
                    alpha = seen
                    mask = Brush.verticalGradient(0f to Color.Black, edge to Color.Black, 1f to Color.Transparent)
                } else Modifier.matchParentSize().alpha(seen).background(Brush.verticalGradient(0f to p.card, edge to p.card, 1f to p.card.copy(alpha = 0f))),
            )
            Column(Modifier.fillMaxWidth().onSizeChanged { top = it.height }) {
                Box(Modifier.align(Alignment.CenterHorizontally)) { LocalSheetHandle.current() }
                title()
                Spacer(Modifier.height(GLASS_EDGE.dp))
            }
        }
    }
}
