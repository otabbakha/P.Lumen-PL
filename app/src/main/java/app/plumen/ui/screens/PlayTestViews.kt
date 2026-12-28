package app.plumen.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.ui.BottomBarHeight
import app.plumen.ui.ButtonPair
import app.plumen.ui.Card
import app.plumen.ui.Dismissible
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.Txt
import app.plumen.update.PlayInvite
import app.plumen.update.PlayStore
import app.plumen.update.PlayTest

/** The Android Auto page under a veil: with the version from GitHub nothing of it works in the car. */
@Composable
internal fun PlayTestVeil(modifier: Modifier, onJoin: () -> Unit, page: @Composable () -> Unit) {
    val p = P.c
    Box(modifier.fillMaxWidth()) {
        // Only to be seen: neither touch nor a screen reader reaches it.
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = false).padding(horizontal = 8.dp).clearAndSetSemantics { }) { page() }
        Box(
            Modifier.matchParentSize().background((if (p.dark) Color(0xFF2A2D31) else Color(0xFFB9BDC2)).copy(alpha = 0.78f))
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        )
        Box(Modifier.matchParentSize().padding(horizontal = 12.dp).padding(top = 12.dp, bottom = BottomBarHeight + 28.dp), contentAlignment = Alignment.Center) {
            Card(Modifier.verticalScroll(rememberScrollState()), padding = 18.dp, borderColor = p.active) {
                Icon(Ic.car, null, tint = p.active, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(10.dp))
                Txt(stringResource(R.string.play_auto_title), size = 19, weight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Txt(stringResource(R.string.play_auto_text), size = 14, color = p.muted)
                Spacer(Modifier.height(16.dp))
                PButton(stringResource(R.string.play_become), Modifier.fillMaxWidth(), main = true, onClick = onJoin)
            }
        }
    }
}

/** On the vehicle page, quiet and seldom; see [PlayInvite.card]. */
@Composable
internal fun PlayTestCard(onLater: () -> Unit, onMore: () -> Unit) = Dismissible("play test", true, onLater) { close ->
    val p = P.c
    Card(Modifier.padding(top = 16.dp), padding = 14.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Ic.car, null, tint = p.active, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(stringResource(R.string.play_card_title), size = 15, weight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Txt(stringResource(R.string.play_card_text), size = 13, color = p.muted)
            }
        }
        Spacer(Modifier.height(12.dp))
        val later = stringResource(R.string.play_later); val more = stringResource(R.string.play_more)
        ButtonPair(listOf(later, more), compact = true) { m ->
            PButton(later, m, compact = true, onClick = close)
            PButton(more, m, compact = true, main = true, onClick = onMore)
        }
    }
}

/** From GitHub to the test in Google Play in three steps, without losing anything. */
@Composable
internal fun PlayTestSheet(vm: MainViewModel, test: PlayTest, onDismiss: () -> Unit) = Sheet(stringResource(R.string.play_sheet_title), onDismiss) {
    val p = P.c
    val ctx = LocalContext.current
    val b by vm.backupUi.collectAsStateWithLifecycle()
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) vm.backupTo(uri) }
    SheetCard {
        row {
            Step(1, stringResource(R.string.play_backup), stringResource(R.string.play_backup_text)) {
                if (b.last > 0) Txt(stringResource(R.string.backup_last) + ": " + Fmt.dateTime(b.last), size = 12, color = p.dim, modifier = Modifier.padding(bottom = 8.dp))
                PButton(stringResource(R.string.play_backup), Modifier.fillMaxWidth(), compact = true, busy = b.busy) { create.launch(vm.backupFileName()) }
            }
        }
        row {
            Step(2, stringResource(R.string.play_sign_up), stringResource(R.string.play_sign_up_text)) {
                val group = stringResource(R.string.play_group); val join = stringResource(R.string.play_join)
                ButtonPair(listOf(group, join), compact = true) { m ->
                    PButton(group, m, compact = true) { PlayInvite.open(ctx, test.group) }
                    PButton(join, m, compact = true) { PlayInvite.open(ctx, test.join) }
                }
            }
        }
        row {
            Step(3, stringResource(R.string.play_update), stringResource(R.string.play_update_text)) {
                PButton(stringResource(R.string.play_open), Modifier.fillMaxWidth(), compact = true) { PlayStore.open(ctx) }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Card(padding = 14.dp, background = p.active.copy(alpha = 0.10f), borderColor = p.active) {
        Row {
            Icon(Ic.alert, null, tint = p.active, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Txt(stringResource(R.string.play_keep), size = 14)
        }
    }
}

@Composable
private fun Step(n: Int, title: String, text: String, buttons: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
    val p = P.c
    Box(Modifier.size(stopMark()).border(1.5.dp, p.active, CircleShape), contentAlignment = Alignment.Center) { StopNumber(n) }
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        Txt(title, size = 15, weight = FontWeight.SemiBold)
        Txt(text, size = 13, color = p.muted)
        Spacer(Modifier.height(10.dp))
        buttons()
    }
}
