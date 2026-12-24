package app.plumen.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.Brands
import app.plumen.data.AppSettings
import app.plumen.domain.CarSide
import app.plumen.domain.PictureViews
import app.plumen.domain.Spot
import app.plumen.domain.Wheel
import app.plumen.ui.DotSpinner
import app.plumen.ui.FlapEditor
import app.plumen.ui.Ic
import app.plumen.ui.MEASURE_PX
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.PictureLooks
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.VehicleImage
import app.plumen.ui.WheelEditor
import app.plumen.ui.flapCentre
import app.plumen.ui.flapString
import app.plumen.ui.parseFlap
import app.plumen.ui.path
import app.plumen.ui.pixels
import app.plumen.ui.rememberAnimationsOff
import app.plumen.ui.rememberViews
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The pages under "Your car": where this one stands, and the ways on from it. */
internal class CarPage(val number: Int, val count: Int, val pictures: List<String>, val onNext: () -> Unit)

private val StageShape = RoundedCornerShape(18.dp)

// ---------------- picture and logo ----------------

@Composable
internal fun PictureStep(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, page: CarPage, logo: LogoActions) {
    val p = P.c
    val pictures = page.pictures
    val selected = if (pictures.isEmpty()) -1 else s.imageIndex.coerceIn(pictures.indices)
    CarPageFrame(page, stringResource(R.string.st_pic)) {
        if (pictures.isEmpty()) Txt(stringResource(R.string.no_pictures), size = 14, color = p.muted)
        else {
            val (views, loaded) = rememberViews(pictures, selected)
            val here = PictureLooks.of(pictures[selected]) != null
            Stage {
                key(selected) { VehicleImage(pictures[selected], null, Modifier.alpha(if (here) 1f else 0f), spinner = false) }
                if (!here) Column(Modifier.padding(horizontal = 24.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(0.6f).height(64.dp).shimmer(RoundedCornerShape(44.dp, 34.dp, 12.dp, 12.dp)))
                    Spacer(Modifier.height(12.dp))
                    Txt(stringResource(R.string.st_pics_loading, loaded, pictures.size), size = 14, color = p.muted)
                    Spacer(Modifier.height(4.dp))
                    Txt(stringResource(R.string.st_pics_slow), size = 12, color = p.muted, align = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(10.dp))
            Thumbs(pictures, views.exterior, selected) { i -> onChange { it.copy(imageIndex = i) } }
        }
        Spacer(Modifier.height(16.dp))
        LogoRow(s, logo)
        Spacer(Modifier.height(16.dp))
        Explain(stringResource(R.string.st_pic_what), stringResource(R.string.st_pic_why))
    }
}

/** Looking for a logo, and taking one from the internet or the phone (null: the name instead). */
internal class LogoActions(val search: suspend (brand: String) -> List<String>, val take: (url: String) -> Unit, val own: (android.net.Uri?) -> Unit)

@Composable
private fun LogoRow(s: AppSettings, logo: LogoActions) {
    val p = P.c
    val scope = rememberCoroutineScope()
    val brand = Brands.byId(s.brandId).label
    var found by remember { mutableStateOf<List<String>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf("") }
    /** Which of the two ways the picture in use came. */
    var own by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) { chosen = ""; own = true; logo.own(uri) } }
    val image = s.logoPath.isNotEmpty()
    SectionLabel(stringResource(R.string.st_name_logo))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LogoTile(stringResource(R.string.st_name), null, !image, Modifier.weight(1f), { chosen = ""; found = null; logo.own(null) }) {
            Txt(brand.uppercase(), size = 13, weight = FontWeight.SemiBold, letter = 0.6f, maxLines = 1)
        }
        LogoTile(stringResource(R.string.st_find_logo), null, image && !own, Modifier.weight(1f), {
            if (!searching) scope.launch { searching = true; found = runCatching { logo.search(brand) }.getOrDefault(emptyList()); searching = false }
        }) { if (searching) DotSpinner(20.dp, p.gold) else if (image && !own) LogoImage(s.logoPath) else Icon(Ic.shield, null, tint = p.text, modifier = Modifier.size(20.dp)) }
        LogoTile(stringResource(R.string.st_own_logo), stringResource(R.string.st_logo_kinds), image && own, Modifier.weight(1f), { pick.launch("image/*") }) {
            if (image && own) LogoImage(s.logoPath) else Icon(Ic.image, null, tint = p.text, modifier = Modifier.size(20.dp))
        }
    }
    found?.let { list ->
        Spacer(Modifier.height(10.dp))
        if (list.isEmpty()) Txt(stringResource(R.string.setup_logo_none), size = 13, color = p.muted)
        LogoGrid(list, chosen) { chosen = it; own = false; logo.take(it) }
        if (list.isNotEmpty()) Txt(stringResource(R.string.setup_logo_note), size = 12, color = p.muted)
    }
}

@Composable
private fun LogoImage(path: String) = AsyncImage(File(path.substringBefore("?")), null, Modifier.fillMaxWidth().height(24.dp), contentScale = ContentScale.Fit)

@Composable
private fun LogoTile(title: String, sub: String?, selected: Boolean, modifier: Modifier, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.heightIn(min = 84.dp).clip(shape).border(1.5.dp, if (selected) p.active else p.border, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) { picture() }
        Spacer(Modifier.height(4.dp))
        Txt(title, size = 13, align = TextAlign.Center)
        if (sub != null) Txt(sub, size = 11, color = p.muted, align = TextAlign.Center)
    }
}

// ---------------- charging cable ----------------

/** Usual place of the flap on a car that looks to the left, for the finger that shows what to do. */
private val USUAL_FLAP = Offset(0.8f, 0.42f)

@Composable
internal fun CableStep(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, page: CarPage) {
    val p = P.c
    val scope = rememberCoroutineScope()
    val pictures = page.pictures
    if (pictures.isEmpty()) { CarPageFrame(page, stringResource(R.string.st_cable)) { Txt(stringResource(R.string.no_pictures), size = 14, color = p.muted) }; return }
    val saved = s.chargeImageIndex.takeIf { it in pictures.indices }
    var pick by rememberSaveable { mutableIntStateOf(saved ?: -1) }
    var flap by rememberSaveable { mutableStateOf(if (saved != null) s.chargeFlap else "") }
    val views = rememberViews(pictures, pick).first
    // The cars of these brands have the flap on the left, so that side is offered first.
    val view = pick.takeIf { it in pictures.indices } ?: PictureViews.side(pictures.map { PictureLooks.of(it) }, views.exterior, frontLeft = true) ?: s.imageIndex.coerceIn(pictures.indices)
    val points = remember(flap) { parseFlap(flap) }
    var picture by remember(view) { mutableStateOf<Bitmap?>(null) }
    /** Counts the taps; each one starts the little show again. */
    var taps by remember { mutableIntStateOf(0) }
    var plugged by remember { mutableStateOf(false) }
    var popup by remember { mutableStateOf(false) }
    var explained by rememberSaveable { mutableStateOf(false) }
    var adjust by remember { mutableStateOf(false) }
    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        plugged = true
        delay(1400)
        if (!explained) { explained = true; popup = true }
        delay(700)
        plugged = false
    }
    val next = {
        if (points.isNotEmpty()) flapCentre(points).let { c -> onChange { it.copy(chargeImageIndex = view, chargeFlap = flap, chargePortX = c.x, chargePortY = c.y) } }
        else if (pick >= 0) onChange { it.copy(chargeImageIndex = view, chargeFlap = "", chargePortX = -1f, chargePortY = -1f) }
        page.onNext()
    }
    CarPageFrame(page, stringResource(R.string.st_cable), onNext = next) {
        PictureNote(R.string.st_cable_pic, R.string.st_cable_pic_sub)
        Thumbs(pictures, views.exterior, view) { i -> if (i != view) { flap = ""; plugged = false }; pick = i }
        Spacer(Modifier.height(10.dp))
        Stage(hint = stringResource(when { points.isEmpty() -> R.string.st_tap_flap; plugged -> R.string.st_plugged; else -> R.string.st_fit })) {
            key(view) {
                Box {
                    VehicleImage(
                        pictures[view], stringResource(R.string.st_cable_pic), plugged = points.isNotEmpty(), charging = true, rate = 40.0, flap = points,
                        onTap = { x, y ->
                            picture?.let { b ->
                                scope.launch {
                                    val edge = withContext(Dispatchers.Default) { b.pixels(FLAP_PX) { px, w, h -> CarSide.flap(px, w, h, x, y) } }
                                    pick = view; flap = flapString(edge.map { Offset(it.x, it.y) }); taps++
                                }
                            }
                        },
                        onBitmap = { picture = it },
                    )
                    if (points.isEmpty() && picture != null) {
                        val at = if (PictureLooks.of(pictures[view])?.frontLeft == false) Offset(1 - USUAL_FLAP.x, USUAL_FLAP.y) else USUAL_FLAP
                        BoxWithConstraints(Modifier.matchParentSize()) {
                            Finger(Modifier.offset(x = maxWidth * at.x - 13.dp, y = maxHeight * at.y - 13.dp))
                        }
                    }
                    if (points.isNotEmpty()) Canvas(Modifier.matchParentSize()) {
                        val line = Path().apply {
                            points.forEachIndexed { i, o -> if (i == 0) moveTo(o.x * size.width, o.y * size.height) else lineTo(o.x * size.width, o.y * size.height) }
                            close()
                        }
                        drawPath(line, p.active, style = Stroke(1.5.dp.toPx()))
                    }
                }
            }
            if (points.isNotEmpty() && !plugged) AdjustButton(stringResource(R.string.st_adjust)) { adjust = true }
        }
        Spacer(Modifier.height(16.dp))
        Explain(stringResource(R.string.st_cable_what), stringResource(R.string.st_cable_why))
    }
    if (popup) SetupPopup(stringResource(R.string.st_pop_cable), stringResource(R.string.st_pop_cable_text), stringResource(R.string.st_nice), { popup = false }) {
        VehicleImage(pictures[view], null, plugged = true, charging = true, rate = 40.0, flap = points)
    }
    if (adjust) Sheet(stringResource(R.string.charge_flap), { adjust = false }) {
        FlapEditor(pictures[view], flap) { f -> flap = f; pick = view; adjust = false }
    }
}

/** The gap around a flap is one pixel wide on a small picture and gone on a tiny one. */
private const val FLAP_PX = 1000

// ---------------- wheels ----------------

private enum class Search { READY, LOOKING, DRIVING, CHECK, NOTHING }

@Composable
internal fun WheelsStep(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, page: CarPage) {
    val p = P.c
    val scope = rememberCoroutineScope()
    val still = rememberAnimationsOff()
    val pictures = page.pictures
    if (pictures.isEmpty()) { CarPageFrame(page, stringResource(R.string.st_wheels)) { Txt(stringResource(R.string.no_pictures), size = 14, color = p.muted) }; return }
    val saved = s.driveImageIndex.takeIf { it in pictures.indices }
    var pick by rememberSaveable { mutableIntStateOf(saved ?: -1) }
    var marked by rememberSaveable { mutableStateOf(if (saved != null) s.driveWheels else "") }
    var turned by rememberSaveable { mutableStateOf(saved != null && s.driveTurned) }
    var state by rememberSaveable { mutableStateOf(if (saved != null && s.driveWheels.isNotEmpty()) Search.CHECK else Search.READY) }
    val views = rememberViews(pictures, pick).first
    val view = pick.takeIf { it in pictures.indices } ?: PictureViews.side(pictures.map { PictureLooks.of(it) }, views.exterior) ?: s.imageIndex.coerceIn(pictures.indices)
    val rims = remember(marked) { Wheel.parse(marked) }
    var picture by remember(view) { mutableStateOf<Bitmap?>(null) }
    var ratio by remember(view) { mutableFloatStateOf(2.2f) }
    var edit by remember { mutableStateOf(false) }
    fun find() {
        val b = picture ?: return
        pick = view; state = Search.LOOKING
        scope.launch {
            val found = withContext(Dispatchers.Default) { b.pixels(MEASURE_PX) { px, w, h -> CarSide.wheels(px, w, h) } }
            if (!still) delay(900)
            if (state != Search.LOOKING || pick != view) return@launch
            if (found == null) { state = Search.NOTHING; return@launch }
            marked = Wheel.text(found.map { w -> w.edge(6, b.width.toFloat() / b.height).map { Spot(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) } })
            state = Search.CHECK
            if (still) return@launch
            delay(900); if (state == Search.CHECK && pick == view) state = Search.DRIVING
            delay(3300); if (state == Search.DRIVING) state = Search.CHECK
        }
    }
    CarPageFrame(
        page, stringResource(R.string.st_wheels),
        button = if (state == Search.READY || state == Search.LOOKING) stringResource(R.string.st_find) else stringResource(R.string.st_next),
        enabled = state != Search.LOOKING && (state != Search.READY || picture != null), busy = state == Search.LOOKING,
        onNext = {
            if (state == Search.READY) find()
            else { onChange { it.copy(driveImageIndex = view, driveWheels = marked, driveTurned = turned) }; page.onNext() }
        },
    ) {
        PictureNote(R.string.st_wheels_pic, R.string.st_wheels_pic_sub)
        Thumbs(pictures, views.exterior, view) { i -> if (i != view) { marked = ""; turned = false; state = Search.READY }; pick = i }
        Spacer(Modifier.height(10.dp))
        Stage(hint = when (state) {
            Search.READY -> null
            Search.LOOKING -> stringResource(R.string.st_finding)
            Search.DRIVING -> stringResource(R.string.st_found)
            Search.CHECK -> stringResource(R.string.st_check)
            Search.NOTHING -> stringResource(R.string.st_not_found)
        }) {
            key(view) {
                Box {
                    VehicleImage(
                        pictures[view], stringResource(R.string.st_wheels_pic), driving = if (state == Search.DRIVING) true else null, wheels = rims, turned = turned,
                        onRatio = { ratio = it }, onBitmap = { picture = it },
                    )
                    if (state == Search.CHECK) Canvas(Modifier.matchParentSize()) {
                        rims.forEach { rim -> Wheel.through(rim, ratio)?.let { drawPath(it.path(size, 1f), p.active, style = Stroke(2.dp.toPx())) } }
                    }
                    if (state == Search.LOOKING) {
                        val t = rememberLoop(1.2f, 0.6f)
                        Box(Modifier.matchParentSize().drawBehind {
                            val x = size.width * t() / 1.2f
                            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, p.active.copy(alpha = 0.35f), Color.Transparent), x - 30.dp.toPx(), x + 30.dp.toPx()))
                        })
                    }
                }
            }
            if (state == Search.CHECK) AdjustButton(stringResource(R.string.st_adjust)) { edit = true }
            if (state == Search.NOTHING) AdjustButton(stringResource(R.string.st_mark)) { edit = true }
        }
        Spacer(Modifier.height(16.dp))
        Explain(stringResource(R.string.st_wheels_what), stringResource(R.string.st_wheels_why))
    }
    if (edit) Sheet(stringResource(R.string.wheels), { edit = false }) {
        WheelEditor(pictures[view], rims, savedStill = false, savedTurned = turned, onCancel = { edit = false }) { w, t ->
            marked = Wheel.text(w); turned = t; pick = view; edit = false
            state = if (w.isEmpty()) Search.NOTHING else Search.CHECK
        }
    }
}

// ---------------- shared ----------------

@Composable
internal fun carPictures(vm: MainViewModel): List<String> {
    val s by vm.settings.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    return vehicles.firstOrNull { it.id == s.selectedVehicleId }?.pictures.orEmpty()
}

@Composable
private fun CarPageFrame(
    page: CarPage, title: String, button: String = stringResource(R.string.st_next), enabled: Boolean = true, busy: Boolean = false, onNext: () -> Unit = page.onNext,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) = SetupPage(
    3, title, above = if (page.count > 1) stringResource(R.string.st_car_n, page.number, page.count) else null, onSkip = page.onNext,
    footer = { PButton(button, Modifier.fillMaxWidth(), main = true, enabled = enabled, busy = busy, onClick = onNext) }, content = content,
)

@Composable
private fun PictureNote(title: Int, sub: Int) {
    Txt(stringResource(title), size = 14, weight = FontWeight.SemiBold)
    Txt(stringResource(sub), size = 13, color = P.c.muted)
    Spacer(Modifier.height(8.dp))
}

/** The place for the big picture, with one line about what to do below it. */
@Composable
private fun Stage(hint: String? = null, content: @Composable BoxScope.() -> Unit) {
    val p = P.c
    Column(Modifier.fillMaxWidth().clip(StageShape).background(p.surface), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().heightIn(min = 170.dp).padding(12.dp), contentAlignment = Alignment.Center, content = content)
        if (hint != null) Txt(hint, size = 14, color = p.active, align = TextAlign.Center, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp))
    }
}

@Composable
private fun BoxScope.AdjustButton(text: String, onClick: () -> Unit) {
    val p = P.c
    Txt(
        text, size = 13, weight = FontWeight.SemiBold,
        modifier = Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(10.dp)).background(p.card).border(1.dp, p.border, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
    )
}

/** The views from outside as small pictures, six in a row; those still on their way shimmer. */
@Composable
private fun Thumbs(pictures: List<String>, shown: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(12.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        shown.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { i ->
                    val here = PictureLooks.of(pictures[i]) != null
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(shape).background(p.surface).then(if (here) Modifier else Modifier.shimmer(shape))
                            .border(1.5.dp, if (i == selected) p.active else p.border, shape)
                            .clickable(enabled = here, role = Role.Button) { onPick(i) }.semantics { this.selected = i == selected }.padding(3.dp),
                        contentAlignment = Alignment.Center,
                    ) { key(i) { VehicleImage(pictures[i], stringResource(R.string.pic_view_of, shown.indexOf(i) + 1, shown.size), small = true, spinner = false) } }
                }
                repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A soft light that wanders over an empty place. */
@Composable
private fun Modifier.shimmer(shape: Shape): Modifier {
    val p = P.c
    val t = rememberLoop(1.4f, 0.7f)
    return clip(shape).background(p.border).drawBehind {
        val x = size.width * (t() / 0.7f - 0.5f)
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, p.muted.copy(alpha = 0.22f), Color.Transparent), x - size.width * 0.4f, x + size.width * 0.4f))
    }
}
