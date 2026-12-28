package app.plumen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One round button of a [RoundRow]; [words]: every label it can show, not only the one it shows now. */
class RoundButton(val words: List<String>, val show: @Composable (RoundLook) -> Unit)

/** How large every button of a [RoundRow] is (dp), the size of the labels (sp) and the lines kept free for them. */
data class RoundLook(val perRow: Int, val width: Float, val circle: Float, val text: Float, val lines: Int) {
    companion object {
        /** Smaller circles are hard to hit. */
        private const val MIN_CIRCLE = 48f
        private const val MAX_CIRCLE = 54f
        private const val GAP = 6f
        private val TEXTS = listOf(12f, 11.5f, 11f)

        /**
         * One row for all [count] buttons across [room] dp, or else two rows that are as equal as can be.
         * [lines] tells for a width (dp) and a text size (sp) how many lines the longest label takes,
         * or null when one of its words has no room.
         */
        fun of(count: Int, room: Float, lines: (width: Float, text: Float) -> Int?): RoundLook {
            fun look(perRow: Int): RoundLook? {
                val width = room / perRow
                if (width - GAP < MIN_CIRCLE) return null
                return TEXTS.firstNotNullOfOrNull { text -> lines(width, text)?.takeIf { it <= 2 }?.let { RoundLook(perRow, width, minOf(MAX_CIRCLE, width - GAP), text, it) } }
            }
            val half = (count + 1) / 2
            return look(count) ?: look(half) ?: (room / half).let { RoundLook(half, it, (it - GAP).coerceIn(MIN_CIRCLE, MAX_CIRCLE), TEXTS.last(), 2) }
        }
    }
}

/**
 * The round buttons side by side, all with the same room and the same size of text. What fits is
 * decided for all labels they can show, so the page does not jump when one of them changes.
 */
@Composable
fun RoundRow(buttons: List<RoundButton>, modifier: Modifier = Modifier) {
    if (buttons.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = LocalTextStyle.current
    val words = buttons.flatMap { it.words }.distinct()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = maxWidth.value
        val look = remember(words, buttons.size, room, density, style) {
            RoundLook.of(buttons.size, room) { width, text ->
                // Bold, as it is while a button is on.
                val bold = style.copy(fontSize = text.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                val px = with(density) { (width - 2f).dp.roundToPx() }
                if (words.any { w -> w.split(' ').any { measurer.measure(it, bold, softWrap = false).size.width > px } }) null
                else words.maxOf { measurer.measure(it, bold, constraints = Constraints(maxWidth = px)).lineCount }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            buttons.chunked(look.perRow).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Top) { row.forEach { it.show(look) } }
            }
        }
    }
}
