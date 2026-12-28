package app.plumen.ui
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*

class RoundLook(val width: Dp, val circle: Dp, val sp: Float)
val LocalRound = compositionLocalOf { RoundLook(66.dp, 54.dp, 12f) }
@Composable fun tmpShort(t: String): String = when (LocalConfiguration.current.locales[0].language) {
    "fr" -> when (t) { "Verrouillée" -> "Fermée"; "Déverrouillée" -> "Ouverte"; else -> t }
    "pt" -> when (t) { "Climat." -> "Clima"; "Climatização ligada" -> "Clima ligado"; else -> t }
    else -> t }
@Composable fun TmpActions(labels: List<String>, actions: List<@Composable () -> Unit>) {
    val m = rememberTextMeasurer(); val d = LocalDensity.current; val style = androidx.compose.material3.LocalTextStyle.current
    val texts = labels.map { tmpShort(it) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val all = maxWidth
        fun look(n: Int, must: Boolean): RoundLook? {
            val w = all / n; if (w < 50.dp && !must) return null
            val room = with(d) { (w - 2.dp).roundToPx() }
            val sp = listOf(12f, 11.5f, 11f).firstOrNull { sp ->
                val st = style.copy(fontSize = sp.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                texts.all { t -> t.split(' ').all { m.measure(it, st, softWrap = false).size.width <= room } && m.measure(t, st, constraints = Constraints(maxWidth = room)).lineCount <= 2 }
            } ?: if (must) 11f else return null
            return RoundLook(w, minOf(54.dp, maxOf(48.dp, w - 6.dp)), sp)
        }
        val one = look(actions.size, false); val per = if (one != null) actions.size else (actions.size + 1) / 2; val look = one ?: look(per, true)!!
        android.util.Log.i("TMPROUND", "width $all per $per field ${look.width} circle ${look.circle} sp ${look.sp}")
        CompositionLocalProvider(LocalRound provides look) { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { actions.chunked(per).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { row.forEach { it() } } } } }
    }
}
