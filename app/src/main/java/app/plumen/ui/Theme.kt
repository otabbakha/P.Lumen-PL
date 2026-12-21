package app.plumen.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.plumen.data.ThemeMode

/** Colours of the P.Lumen design language (dark first, with a light variant). */
@Immutable
data class Palette(
    val dark: Boolean,
    val background: Color,
    val card: Color,
    val surface: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val dim: Color,
    val vehicleLine: Color,
    val green: Color = Color(0xFF3FBF6F),
    val blue: Color = Color(0xFF3D8FE0),
    val red: Color = Color(0xFFE5534B),
    val gold: Color = Color(0xFFF0C04A),
    val silver: Color = Color(0xFFB8BEC6),
    /** Warning/data yellow (fuel, maintenance, sun). Stays yellow in both modes, unlike [gold]. */
    val yellow: Color = Color(0xFFF0C04A),
) {
    /**
     * App-wide colour rule: [gold] = selected/active, [silver] = touch, [text] = writing.
     * Light mode mirrors dark: gold becomes blue, silver becomes grey, white becomes black.
     */
    val active: Color get() = gold
}

val DarkPalette = Palette(
    dark = true,
    background = Color(0xFF121418), card = Color(0xFF1A1D22), surface = Color(0xFF262A32),
    border = Color(0xFF2C3038), text = Color(0xFFE6E8EB), muted = Color(0xFF8A919C), dim = Color(0xFF5D636D),
    vehicleLine = Color(0xFFC9CED6), green = Color(0xFF4ADE80),
)

val LightPalette = Palette(
    dark = false,
    background = Color(0xFFF3F4F6), card = Color(0xFFFFFFFF), surface = Color(0xFFF0F1F4),
    border = Color(0xFFDDE0E5), text = Color(0xFF1A1D22), muted = Color(0xFF5D636D), dim = Color(0xFF8A919C),
    vehicleLine = Color(0xFF5D636D), gold = Color(0xFF3D8FE0), silver = Color(0xFF9AA1AB), yellow = Color(0xFFD9A520),
)

val LocalPalette = staticCompositionLocalOf { DarkPalette }

object P {
    val c: Palette @Composable get() = LocalPalette.current
}

@Composable
fun PLumenTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val p = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) darkColorScheme(
        primary = p.gold, background = p.background, surface = p.card, onSurface = p.text, onBackground = p.text,
        surfaceContainerLow = p.card, surfaceContainer = p.card, surfaceContainerHigh = p.card,
    ) else lightColorScheme(
        primary = p.gold, background = p.background, surface = p.card, onSurface = p.text, onBackground = p.text,
        surfaceContainerLow = p.card, surfaceContainer = p.card, surfaceContainerHigh = p.card,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
