package app.plumen.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.plumen.tmpPage
import dev.chrisbanes.haze.*

@Composable fun tx(en: String, de: String, fr: String = en, pt: String = en) = when (LocalConfiguration.current.locales[0].language) { "de" -> de; "fr" -> fr; "pt" -> pt; else -> en }
fun tmpTab() = when { tmpPage.startsWith("inv_") && tmpPage != "inv_card" -> Tab.SETTINGS.ordinal; tmpPage.startsWith("tips") || tmpPage.startsWith("cyc") -> Tab.STATS.ordinal; else -> 0 }
val tmpGlass get() = tmpPage.contains("glass")
val LocalHandle = compositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable fun GlassBox(scroll: ScrollState, handle: @Composable () -> Unit, head: @Composable () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = P.c
    val haze = remember { HazeState() }
    var h by remember { mutableIntStateOf(0) }
    val d = LocalDensity.current
    val seen = (scroll.value / with(d) { 24.dp.toPx() }).coerceIn(0f, 1f)
    val style = HazeStyle(p.card, HazeTint(p.card.copy(alpha = if (p.dark) 0.72f else 0.80f)), 24.dp, 0.04f)
    val soft = if (h == 0) 0.8f else 1f - with(d) { 14.dp.toPx() } / h
    LaunchedEffect(scroll.maxValue) {
        if (scroll.maxValue in 1 until Int.MAX_VALUE && tmpPage.endsWith("half")) { kotlinx.coroutines.delay(500); scroll.scrollTo(minOf(scroll.maxValue, with(d) { 150.dp.roundToPx() })) }
    }
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().haze(haze).background(p.card).verticalScroll(scroll)) {
            Spacer(Modifier.height(with(d) { h.toDp() }))
            content()
        }
        val glass = if (tmpPage.contains("noblur")) Modifier.matchParentSize().alpha(seen).background(Brush.verticalGradient(0f to p.card.copy(alpha = 0.97f), soft to p.card.copy(alpha = 0.97f), 1f to p.card.copy(alpha = 0f)))
            else Modifier.matchParentSize().hazeChild(haze, style) { alpha = seen; mask = Brush.verticalGradient(0f to Color.Black, soft to Color.Black, 1f to Color.Transparent) }
        Box(Modifier.fillMaxWidth()) {
            Box(glass)
            Column(Modifier.fillMaxWidth().onSizeChanged { h = it.height }) {
                Box(Modifier.align(Alignment.CenterHorizontally)) { handle() }
                head()
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}
