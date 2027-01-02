package app.plumen.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Sheet
import app.plumen.ui.Txt

/** Version of the terms the user accepts in the setup; raise it when the terms change. */
// 5 was already used by 0.3.2-beta.36, so the next change was 6 (map services). 7: problem reports by email. 8: map by OpenFreeMap.
const val TERMS_VERSION = 15

/**
 * Full terms of use and privacy policy (English, bundled with the app). [startAt]: opened from the
 * update notice; starts at the block with these first words. From [SERVICES], lines starting with
 * "+ " (new with terms 8 or later) get a gold dot.
 */
@Composable
fun LegalSheet(startAt: String? = null, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val text = remember { runCatching { ctx.resources.openRawResource(R.raw.legal).bufferedReader().use { it.readText() } }.getOrDefault("") }
    val scroll = rememberScrollState()
    var startY by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(startY) { startY?.let { scroll.animateScrollTo(it) } }
    Sheet(stringResource(R.string.terms_title), onDismiss, scroll) {
        text.split("\n\n").forEach { block ->
            val b = block.trim()
            val start = if (startAt != null && b.startsWith(startAt))
                Modifier.onGloballyPositioned { startY = it.positionInParent().y.toInt() } else Modifier
            when {
                b.startsWith("# ") -> {
                    Spacer(Modifier.height(6.dp))
                    Txt(b.removePrefix("# "), size = 17, weight = FontWeight.SemiBold, modifier = start)
                }
                b.lines().any { it.startsWith("- ") || it.startsWith("+ ") } -> Column(
                    start,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    b.lines().forEach { line ->
                        // New services get a gold dot only when opened from the update notice.
                        val bullet = line.startsWith("- ") || line.startsWith("+ ")
                        val new = startAt == SERVICES && line.startsWith("+ ")
                        if (bullet) Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.width(14.dp).padding(top = 6.dp)) {
                                if (new) Box(Modifier.size(8.dp).clip(CircleShape).background(p.gold))
                                else Box(Modifier.padding(start = 2.dp).size(4.dp).clip(CircleShape).background(p.muted))
                            }
                            Txt(line.substring(2), size = 13, color = p.muted, modifier = Modifier.weight(1f))
                        } else Txt(line, size = 13, color = p.muted)
                    }
                }
                else -> Txt(b, size = 13, color = p.muted, modifier = start)
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** First words of the services block in legal.txt. */
internal const val SERVICES = "Services the app contacts"

/** What is new since the version somebody [accepted], one text each. */
internal fun termsNews(accepted: Int): List<Int> = listOfNotNull(
    R.string.terms_update_readings.takeIf { accepted < 15 },
    R.string.terms_update_places.takeIf { accepted < 14 },
    R.string.terms_update_here.takeIf { accepted < 13 },
    R.string.terms_update_route.takeIf { accepted < 11 },
    R.string.terms_update_report_days.takeIf { accepted < 10 },
    R.string.terms_update_chargers.takeIf { accepted < 9 },
    R.string.terms_update_map.takeIf { accepted < 8 },
    R.string.terms_update_body.takeIf { accepted < 6 },
    R.string.terms_update_reports.takeIf { accepted < 7 },
)

/**
 * Shown once to existing users when the terms changed (accepted version older than [TERMS_VERSION]).
 * New users accept the current version in the setup assistant. Read and OK both count as read;
 * a tap beside the card does not close it.
 */
@Composable
fun TermsUpdateDialog(vm: MainViewModel) {
    val p = P.c
    var read by remember { mutableStateOf(false) }
    val accept = { vm.update { it.copy(termsAccepted = TERMS_VERSION) } }
    val accepted = remember { vm.settings.value.termsAccepted }
    if (read) { LegalSheet(startAt = SERVICES) { read = false; accept() }; return }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border.copy(alpha = 0.6f), shape).padding(22.dp),
        ) {
            Icon(Ic.shield, null, tint = p.gold, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(12.dp))
            Txt(stringResource(R.string.terms_update_title), size = 20, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            // Several changes in a large font: the text scrolls, the buttons stay.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                termsNews(accepted).forEachIndexed { i, text ->
                    if (i > 0) Spacer(Modifier.height(10.dp))
                    Txt(stringResource(text), size = 14, color = p.muted)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton(stringResource(R.string.terms_update_read), Modifier.weight(1f)) { read = true }
                PButton(stringResource(R.string.ok), Modifier.weight(1f), selected = true) { accept() }
            }
        }
    }
}
