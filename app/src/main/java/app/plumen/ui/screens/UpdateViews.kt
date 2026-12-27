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
import androidx.compose.foundation.verticalScroll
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
import app.plumen.ui.Divider
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.LevelBar
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.TallSheet
import app.plumen.ui.Txt
import app.plumen.update.AppRelease
import app.plumen.update.NoteBlock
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

/** All changes, with the install button always in reach below them. */
@Composable
internal fun UpdateNotes(r: AppRelease, notes: List<NoteBlock>, progress: Float?, onClose: () -> Unit, onInstall: () -> Unit) {
    val p = P.c
    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Txt(stringResource(R.string.whats_new_in, r.version), size = 19, weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                Txt(sizeAndDate(r), size = 13, color = p.muted)
            }
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Ic.close, stringResource(R.string.close), tint = p.muted, modifier = Modifier.size(20.dp))
            }
        }
        Divider()
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 16.dp)) {
            notes.forEach { b ->
                when (b) {
                    is NoteBlock.Heading -> Txt(b.text, size = 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() })
                    is NoteBlock.Point -> NotePoint(b.text)
                    is NoteBlock.Paragraph -> NoteText(b.text, p.muted, Modifier.padding(vertical = 6.dp))
                    is NoteBlock.Picture -> NotePicture(b)
                }
            }
        }
        Divider()
        Column(Modifier.padding(horizontal = 18.dp).padding(top = 10.dp, bottom = 14.dp).navigationBarsPadding()) { InstallButton(progress, onInstall) }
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

@Composable internal fun NewsTmp(vm: app.plumen.ui.MainViewModel, page: String) {
    val p = P.c
    val de = java.util.Locale.getDefault().language == "de"
    if (page == "about") { val sc = rememberScrollState(); androidx.compose.runtime.LaunchedEffect(sc.maxValue) { sc.scrollTo(sc.maxValue) }
        Column(Modifier.fillMaxWidth().fillMaxHeight().background(p.background).verticalScroll(sc).padding(16.dp).padding(top = 30.dp)) { Txt(stringResource(R.string.set_about), size = 24, weight = FontWeight.SemiBold); HelpPage(vm) { }; Spacer(Modifier.height(40.dp)) }; return }
    val few = page == "news3"
    val list = if (de) (if (few) listOf("Neu" to listOf("Preis am Schnelllader" to "P.Lumen fragt, was die kWh kostet. So stimmen deine Kosten."), "Besser" to listOf("Akku bei Ankunft" to "Die Route rechnet jetzt mit, wie du wirklich fährst."), "Behoben" to listOf("Anfang einer Ladung" to "Ladungen beginnen jetzt mit dem Akkustand beim Ankommen.")) else listOf("Neu" to listOf("Wetter an deinem Standort" to "Schalte es im Wetterblatt ein. Der Ortsname steht gleich dabei.", "Preis am Schnelllader" to "P.Lumen fragt, was die kWh kostet. So stimmen deine Kosten.", "Ladeziel erreicht" to "Du bekommst eine Meldung, wenn der Akku für den Weg reicht.", "Wöchentliche Sicherung" to "P.Lumen kann deine Daten jede Woche auf dem Handy sichern.", "Serviceheft" to "Halte Wartungen und Reparaturen mit Kilometerstand fest.", "Was es an der Säule gibt" to "Du siehst, ob WC, Essen oder Sitzplätze in der Nähe sind."), "Besser" to listOf("Akku bei Ankunft" to "Die Route rechnet jetzt mit, wie du wirklich fährst.", "Erledigte Ladestopps" to "Fertige Stopps verschwinden von selbst aus der Liste.", "Ø Geschwindigkeit in Android Auto" to "Sie steht jetzt beim Akkustand.", "Einfacherer Routenplaner" to "Deine bevorzugten Netze kommen immer zuerst.", "Ladekurve zum Antippen" to "Fahre mit dem Finger darüber und sieh Leistung, Akku und Uhrzeit."), "Behoben" to listOf("Anfang einer Ladung" to "Ladungen beginnen jetzt mit dem Akkustand beim Ankommen.", "Fahrten mit Ladestopp" to "Ein kurzer Halt beginnt keine neue Fahrt mehr.", "Große Schrift" to "Blätter und Listen sind auch mit großer Schrift gut lesbar.", "Orte der kurzen Halte" to "Die Fahrtenliste zeigt den richtigen Ort."))) else (if (few) listOf("New" to listOf("Price at the fast charger" to "P.Lumen asks what a kWh costs, so your costs are right."), "Better" to listOf("Battery on arrival" to "The route now counts how you really drive."), "Fixed" to listOf("Start of a charge" to "Charges now begin with the level you arrived with.")) else listOf("New" to listOf("Weather at your location" to "Turn it on in the weather sheet. The town's name is shown too.", "Price at the fast charger" to "P.Lumen asks what a kWh costs, so your costs are right.", "Charging target reached" to "You get a message when the battery is full enough for the rest of the way.", "Weekly backup" to "P.Lumen can save your data once a week on your phone.", "Service log" to "Keep your services and repairs together with the mileage.", "What's at the charger" to "See if there is a toilet, food or a place to sit nearby."), "Better" to listOf("Battery on arrival" to "The route now counts how you really drive.", "Finished charging stops" to "Stops you have done leave the list by themselves.", "Average speed in Android Auto" to "It is shown next to your battery level.", "Simpler route planner" to "Your preferred networks always come first.", "Touch the charging curve" to "Slide along it to see power, level and time."), "Fixed" to listOf("Start of a charge" to "Charges now begin with the level you arrived with.", "Trips with a charging stop" to "A short stop no longer starts a new trip.", "Large text" to "Sheets and lists are easy to read with large text.", "Places of short stops" to "The trip list shows the right town.")))
    Box(Modifier.fillMaxWidth().fillMaxHeight().background(p.background))
    val sc = rememberScrollState()
    androidx.compose.runtime.LaunchedEffect(sc.maxValue) { if (page == "newsend") sc.scrollTo(sc.maxValue) }
    val head: @Composable () -> Unit = {
        Row(Modifier.padding(start = 18.dp, end = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Txt(if (de) "Neu in P.Lumen" else "What's new in P.Lumen", size = 19, weight = FontWeight.SemiBold)
                Txt("Version 0.3.10-beta.13", size = 13, color = p.muted)
            }
            Box(Modifier.size(44.dp).clip(CircleShape).clickable { }, contentAlignment = Alignment.Center) { Icon(Ic.close, null, tint = p.muted, modifier = Modifier.size(20.dp)) }
        }
        Divider()
    }
    val body: @Composable () -> Unit = {
        list.forEach { (g, items) ->
            Txt(g, size = 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            items.forEach { (t, x) ->
                val line = with(LocalDensity.current) { 20.sp.toDp() }
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Box(Modifier.width(16.dp).height(line), contentAlignment = Alignment.CenterStart) { Box(Modifier.padding(start = 2.dp).size(5.dp).background(p.active, CircleShape)) }
                    Column(Modifier.weight(1f)) {
                        Text(t, color = p.text, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
                        NoteText(x, p.muted)
                    }
                }
            }
        }
    }
    val foot: @Composable () -> Unit = { Divider(); Column(Modifier.padding(horizontal = 18.dp).padding(top = 10.dp, bottom = 14.dp).navigationBarsPadding()) { PButton("OK", Modifier.fillMaxWidth(), main = true) { } } }
    val inner = Modifier.verticalScroll(sc).padding(horizontal = 18.dp).padding(top = 2.dp, bottom = 16.dp)
    Box(Modifier.fillMaxWidth().fillMaxHeight().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.BottomCenter) {
        val maxH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.9f
        Column(Modifier.fillMaxWidth().heightIn(max = maxH).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(p.card)) {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(32.dp, 4.dp).background(p.dim, CircleShape)) }
            head()
            Column(Modifier.weight(1f, fill = false).then(inner)) { body() }
            foot()
        }
    }
}
