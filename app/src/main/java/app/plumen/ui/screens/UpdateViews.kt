package app.plumen.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.domain.Stats
import app.plumen.ui.Card
import app.plumen.ui.CloseButton
import app.plumen.ui.Dismissible
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.GlassColumn
import app.plumen.ui.Ic
import app.plumen.ui.LevelBar
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.TallSheet
import app.plumen.ui.Txt
import app.plumen.update.AppRelease
import app.plumen.update.NoteBlock
import app.plumen.update.PlayStore
import app.plumen.update.ReleaseNotes
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale

/** A newer version: what matters most, everything on request, and the install button. */
@Composable
internal fun UpdateCard(r: AppRelease, progress: Float?, onInstall: () -> Unit) {
    val p = P.c
    val notes = remember(r.notes) { ReleaseNotes.parse(r.notes) }
    var all by rememberSaveable(r.version) { mutableStateOf(false) }
    val large = app.plumen.ui.largeFont
    Card(Modifier.border(1.5.dp, p.gold, RoundedCornerShape(18.dp)), padding = 16.dp) {
        Txt(stringResource(R.string.update_available).uppercase(), size = 11, color = p.gold, weight = FontWeight.SemiBold, letter = 1f)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Txt(stringResource(R.string.version_n, r.version), size = 20, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (!large) Txt(sizeAndDate(r), size = 13, color = p.muted)
        }
        if (large) Txt(sizeAndDate(r), size = 13, color = p.muted)
        if (r.prerelease) Txt(stringResource(R.string.beta), size = 12, color = p.gold)
        val top = remember(notes) { ReleaseNotes.highlights(notes) }
        if (top.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            top.forEach { NotePoint(it) }
        }
        if (notes.isNotEmpty()) {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { all = true }.heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(stringResource(R.string.show_all_changes), size = 14, color = p.gold, weight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                Icon(Ic.chevron, null, tint = p.gold, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(4.dp))
        } else Spacer(Modifier.height(12.dp))
        InstallButton(progress, onInstall)
    }
    if (all) TallSheet({ all = false }) { close -> UpdateNotes(r, notes, progress, close, onInstall) }
}

/** On the vehicle page of the version from Google Play: a newer [version] waits there. */
@Composable
internal fun PlayUpdateCard(version: String, onClose: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    Dismissible(version, true, onClose) { close ->
        Card(Modifier.padding(top = 16.dp).border(1.5.dp, p.gold, RoundedCornerShape(18.dp)), padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.update_available).uppercase(), size = 11, color = p.gold, weight = FontWeight.SemiBold, letter = 1f, modifier = Modifier.weight(1f))
                CloseButton(close)
            }
            Spacer(Modifier.height(6.dp))
            Txt(stringResource(R.string.version_n, version), size = 20, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            PButton(stringResource(R.string.play_open), Modifier.fillMaxWidth(), main = true) { PlayStore.open(ctx) }
        }
    }
}

/** All changes, with the install button always in reach below them. */
@Composable
internal fun UpdateNotes(r: AppRelease, notes: List<NoteBlock>, progress: Float?, onClose: () -> Unit, onInstall: () -> Unit) {
    val p = P.c
    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
        GlassColumn(rememberScrollState(), title = { SheetTitle(stringResource(R.string.whats_new_in, r.version), sizeAndDate(r), onClose) }, Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp)) {
                notes.forEachIndexed { i, b ->
                    when (b) {
                        is NoteBlock.Heading -> Txt(b.text, size = 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = if (i == 0) 0.dp else 16.dp, bottom = 4.dp).semantics { heading() })
                        is NoteBlock.Point -> NotePoint(b.text)
                        is NoteBlock.Paragraph -> NoteText(b.text, p.muted, Modifier.padding(vertical = 6.dp))
                        is NoteBlock.Picture -> NotePicture(b)
                    }
                }
            }
        }
        Divider()
        Column(Modifier.padding(horizontal = 18.dp).padding(top = 10.dp, bottom = 14.dp).navigationBarsPadding()) { InstallButton(progress, onInstall) }
    }
}

/** The title of a sheet with a cross to close it; [sub] stands below in small. */
@Composable
internal fun SheetTitle(title: String, sub: String, onClose: () -> Unit) = Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.Top) {
    val p = P.c
    Column(Modifier.weight(1f)) {
        Txt(title, size = 19, weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        Txt(sub, size = 13, color = p.muted)
    }
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
        Icon(Ic.close, stringResource(R.string.close), tint = p.muted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun InstallButton(progress: Float?, onInstall: () -> Unit) {
    val p = P.c
    PButton(stringResource(if (progress != null) R.string.downloading else R.string.download_install), Modifier.fillMaxWidth(), icon = Ic.download, main = true, enabled = progress == null, onClick = onInstall)
    if (progress != null) {
        Spacer(Modifier.height(10.dp))
        LevelBar(progress, p.blue)
        Txt(stringResource(R.string.downloading_pct, (progress * 100).toInt()), size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun NotePoint(text: String) {
    // As high as the first line, so the dot stays beside it with a large system font too.
    val line = with(LocalDensity.current) { 20.sp.toDp() }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Box(Modifier.width(16.dp).height(line), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.padding(start = 2.dp).size(5.dp).background(P.c.gold, CircleShape))
        }
        NoteText(text, P.c.text, Modifier.weight(1f))
    }
}

@Composable
private fun NoteText(text: String, color: Color, modifier: Modifier = Modifier) =
    Text(text, modifier = modifier, color = color, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp)

/**
 * Takes no room until it is loaded, and none at all without network. A picture of a phone screen is much
 * higher than the sheet, so the height has a limit. Not stored, so the car pictures keep their space.
 */
@Composable
private fun NotePicture(b: NoteBlock.Picture) = BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
    val ctx = LocalContext.current
    val width = constraints.maxWidth
    val height = with(LocalDensity.current) { 420.dp.roundToPx() }
    val request = remember(b.url, width, height) {
        ImageRequest.Builder(ctx).data(b.url).size(width, height).scale(Scale.FIT).diskCachePolicy(CachePolicy.DISABLED).build()
    }
    val painter = rememberAsyncImagePainter(request)
    val own = painter.intrinsicSize
    if (painter.state is AsyncImagePainter.State.Success && own.isSpecified && own.width > 0f && own.height > 0f) {
        val scale = minOf(width / own.width, height / own.height)
        val size = with(LocalDensity.current) { DpSize((own.width * scale).toDp(), (own.height * scale).toDp()) }
        Image(painter, b.alt, Modifier.padding(top = 8.dp, bottom = 6.dp).size(size).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.FillBounds)
    }
}

private fun sizeAndDate(r: AppRelease): String =
    listOfNotNull(Fmt.n(r.sizeBytes / 1_048_576.0) + " MB", r.publishedAt?.let { Fmt.date(Stats.date(it)) }).joinToString(" · ")
