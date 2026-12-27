package app.plumen.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.domain.CarSide
import app.plumen.domain.Wheel
import app.plumen.ui.Card
import app.plumen.ui.DotSpinner
import app.plumen.ui.FlapEditor
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.RemoveButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.VehicleImage
import app.plumen.ui.WheelEditor
import app.plumen.ui.parseFlap
import app.plumen.ui.plumenBorder
import app.plumen.domain.Powertrain
import coil.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.launch

private enum class CarSheet { STANDARD, CHARGING, FLAP, DRIVING, WHEELS, LOGO, TYPE }

/** Settings › Vehicle: the pictures on top, below one row each for pictures, logo and type of car. */
@Composable
internal fun VehiclePage(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val pictures = vehicles.firstOrNull { it.id == s.selectedVehicleId }?.pictures.orEmpty()
    // The same choice as on the vehicle tab: a view the account no longer has falls back.
    val standard = if (pictures.isEmpty()) -1 else s.imageIndex.coerceIn(pictures.indices)
    val charging = s.chargeImageIndex.takeIf { it in pictures.indices } ?: -1
    val flap = remember(s.chargeFlap) { parseFlap(s.chargeFlap) }
    val flapSet = flap.isNotEmpty() || s.chargePortX in 0f..1f && s.chargePortY in 0f..1f
    val driving = s.driveImageIndex.takeIf { it in pictures.indices } ?: -1
    val wheels = remember(s.driveWheels) { Wheel.parse(s.driveWheels) }
    // Width to height of each view, known once it is loaded: long ones show the car from the side.
    val ratios = remember(pictures) { mutableStateMapOf<Int, Float>() }
    fun number(views: app.plumen.domain.PictureViews, i: Int) = views.exterior.indexOf(i) + 1
    val views = app.plumen.ui.rememberViews(pictures, standard).first
    val chargeViews = app.plumen.ui.rememberViews(pictures, charging).first
    val driveViews = app.plumen.ui.rememberViews(pictures, driving).first
    fun side(i: Int) = (ratios[i] ?: 0f) >= CarSide.RATIO
    var sheet by remember { mutableStateOf<CarSheet?>(null) }
    // The view chosen for charging; kept only together with its flap.
    var view by remember { mutableStateOf(-1) }
    fun open(which: CarSheet) { vm.clearPicturesUi(); sheet = which }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tile(stringResource(R.string.pic_standard), Modifier.weight(1f), { open(CarSheet.STANDARD) }) {
            pictures.getOrNull(standard)?.let { VehicleImage(it, null, small = true) }
        }
        Tile(stringResource(R.string.pic_charging), Modifier.weight(1f), { open(CarSheet.CHARGING) }) {
            pictures.getOrNull(if (charging >= 0) charging else standard)?.let {
                if (charging >= 0) VehicleImage(it, null, plugged = true, charging = true, portX = s.chargePortX, portY = s.chargePortY, flap = flap, small = true)
                else VehicleImage(it, null, small = true)
            }
        }
        Tile(stringResource(R.string.pic_driving), Modifier.weight(1f), { open(CarSheet.DRIVING) }) {
            pictures.getOrNull(if (driving >= 0) driving else standard)?.let { VehicleImage(it, null, small = true, driving = if (driving >= 0) true else null, wheels = wheels, turned = s.driveTurned) }
        }
    }
    Spacer(Modifier.height(18.dp))
    SectionLabel(stringResource(R.string.pictures))
    Card(padding = 8.dp) {
        ChangeRow(
            Ic.image, stringResource(R.string.vehicle_image),
            when {
                standard < 0 -> stringResource(R.string.pic_none)
                // Chosen before pictures from inside were left out.
                standard in views.interior -> stringResource(R.string.pics_interior)
                else -> stringResource(R.string.pic_view_of, number(views, standard), views.exterior.size)
            },
        ) { open(CarSheet.STANDARD) }
        app.plumen.ui.Divider()
        ChangeRow(
            Ic.plug, stringResource(R.string.charge_image),
            when {
                standard < 0 -> stringResource(R.string.pic_none)
                charging < 0 -> stringResource(R.string.pic_same)
                else -> (if (charging in chargeViews.interior) stringResource(R.string.pics_interior) else stringResource(R.string.pic_view, number(chargeViews, charging))) + if (flapSet) " · " + stringResource(R.string.pic_flap_set) else ""
            },
        ) { open(CarSheet.CHARGING) }
        app.plumen.ui.Divider()
        ChangeRow(
            Ic.gauge, stringResource(R.string.drive_image),
            when {
                standard < 0 -> stringResource(R.string.pic_none)
                driving < 0 -> stringResource(R.string.pic_same)
                else -> (if (driving in driveViews.interior) stringResource(R.string.pics_interior) else stringResource(R.string.pic_view, number(driveViews, driving))) + " · " + stringResource(if (wheels.isEmpty()) R.string.pic_air_only else R.string.pic_wheels_set)
            },
        ) { open(CarSheet.DRIVING) }
    }
    SheetNote(stringResource(R.string.pictures_note))
    Spacer(Modifier.height(18.dp))
    SectionLabel(stringResource(R.string.logo))
    val brand = vm.repo.auth.brand.label
    Card(padding = 8.dp) {
        ChangeRow(
            Ic.shield, stringResource(R.string.logo),
            if (s.logoPath.isEmpty()) stringResource(R.string.logo_text_default, brand) else stringResource(R.string.setup_logo_as_image),
            middle = if (s.logoPath.isEmpty()) null else ({ Logo(s.logoPath, Modifier.size(40.dp)) }),
        ) { open(CarSheet.LOGO) }
    }
    Spacer(Modifier.height(18.dp))
    SectionLabel(stringResource(R.string.car_type))
    // Preset from the car; the prices follow it.
    val status by vm.status.collectAsStateWithLifecycle()
    val reported = status?.powertrain ?: Powertrain.ELECTRIC
    val drive = shownDrive(vm)
    val drives = listOf(Powertrain.ELECTRIC to stringResource(R.string.drive_ev), Powertrain.PLUGIN_HYBRID to stringResource(R.string.drive_phev), Powertrain.COMBUSTION to stringResource(R.string.drive_ice))
    Card(padding = 8.dp) {
        ChangeRow(Ic.car, stringResource(R.string.your_car), drives.first { it.first == drive }.second) { open(CarSheet.TYPE) }
    }

    when (sheet) {
        CarSheet.STANDARD -> PictureSheet(vm, stringResource(R.string.vehicle_image), null, pictures, standard, { sheet = null }) { i ->
            vm.update { it.copy(imageIndex = i) }; sheet = null
        }
        CarSheet.CHARGING -> PictureSheet(
            vm, stringResource(R.string.charge_image), stringResource(R.string.pic_choose_flap), pictures, charging, { sheet = null },
            below = if (charging < 0) null else ({
                PButton(stringResource(R.string.pic_same), Modifier.fillMaxWidth()) {
                    vm.update { it.copy(chargeImageIndex = -1, chargePortX = -1f, chargePortY = -1f, chargeFlap = "") }
                    sheet = null
                }
            }),
        ) { i -> view = i; sheet = CarSheet.FLAP }
        CarSheet.FLAP -> pictures.getOrNull(view)?.let { url ->
            Sheet(stringResource(R.string.charge_flap), { sheet = null }) {
                // Nothing changes before "Save": then the picture and its flap together.
                FlapEditor(url, if (view == charging) s.chargeFlap else "") { f -> vm.saveChargePicture(view, f); sheet = null }
                Spacer(Modifier.height(8.dp))
                PButton(stringResource(R.string.cancel), Modifier.fillMaxWidth()) { sheet = null }
            }
        }
        CarSheet.DRIVING -> PictureSheet(
            vm, stringResource(R.string.drive_image), stringResource(R.string.drive_choose), pictures, driving, { sheet = null },
            below = if (driving < 0) null else ({
                PButton(stringResource(R.string.pic_same), Modifier.fillMaxWidth()) { vm.saveDrivePicture(-1, emptyList()); sheet = null }
            }),
            caption = { i -> if (i in ratios) stringResource(if (side(i)) R.string.drive_wheels_turn else R.string.drive_air_only) else "" },
            onRatio = { i, r -> ratios[i] = r },
        ) { i -> if (side(i)) { view = i; sheet = CarSheet.WHEELS } else if (i in ratios) { vm.saveDrivePicture(i, emptyList()); sheet = null } }
        CarSheet.WHEELS -> pictures.getOrNull(view)?.let { url ->
            Sheet(stringResource(R.string.wheels), { sheet = null }) {
                WheelEditor(url, if (view == driving) wheels else emptyList(), view == driving && s.driveWheels.isEmpty(), view == driving && s.driveTurned, onCancel = { sheet = null }) { w, t -> vm.saveDrivePicture(view, w, t); sheet = null }
            }
        }
        CarSheet.LOGO -> Sheet(stringResource(R.string.logo), { sheet = null }) { LogoChoice(vm, s.logoPath, brand) }
        CarSheet.TYPE -> Sheet(stringResource(R.string.your_car), { sheet = null }) {
            app.plumen.ui.Segmented(drives, drive) { v -> vm.update { it.copy(priceDrive = v.takeIf { d -> d != reported }) } }
        }
        null -> Unit
    }
}

@Composable
private fun Tile(title: String, modifier: Modifier, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.height(150.dp).clip(shape).background(p.card).border(1.dp, p.border, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        app.plumen.ui.FitTxt(title, 13, p.muted, at = Alignment.CenterStart, modifier = Modifier.padding(start = 4.dp))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { picture() }
    }
}

/** A row with its value and a framed "Change"; the whole row can be tapped. */
@Composable
private fun ChangeRow(icon: ImageVector, title: String, sub: String, middle: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val p = P.c
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().clickable(interaction, null, role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 15, maxLines = 2)
            Txt(sub, size = 12, color = p.dim, maxLines = 2)
        }
        if (middle != null) { Spacer(Modifier.width(8.dp)); middle() }
        Spacer(Modifier.width(10.dp))
        val shape = RoundedCornerShape(12.dp)
        Box(Modifier.heightIn(min = 36.dp).plumenBorder(interaction, false, shape).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Txt(stringResource(R.string.change), size = 14, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** All views of the car; the arrows download them again. */
@Composable
private fun PictureSheet(
    vm: MainViewModel, title: String, hint: String?, pictures: List<String>, selected: Int, onDismiss: () -> Unit,
    below: (@Composable () -> Unit)? = null, caption: (@Composable (Int) -> String)? = null, onRatio: ((Int, Float) -> Unit)? = null, onPick: (Int) -> Unit,
) {
    val p = P.c
    val load by vm.picturesUi.collectAsStateWithLifecycle()
    Sheet(
        title, onDismiss,
        action = if (vm.repo.demo) null else ({
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).border(1.5.dp, p.border, RoundedCornerShape(12.dp))
                    .clickable(enabled = !load.busy, role = Role.Button) { vm.reloadPictures() },
                contentAlignment = Alignment.Center,
            ) {
                if (load.busy) DotSpinner(20.dp, p.gold)
                else Icon(Ic.refresh, stringResource(R.string.pics_again), tint = p.text, modifier = Modifier.size(18.dp))
            }
        }),
    ) {
        if (hint != null) { Txt(hint, size = 13, color = p.muted); Spacer(Modifier.height(10.dp)) }
        if (pictures.isEmpty()) Txt(stringResource(R.string.no_pictures), size = 14, color = p.muted)
        PictureGrid(pictures, selected, caption, onRatio, onPick)
        if (pictures.isNotEmpty() && !vm.repo.demo) {
            val (views, loaded) = app.plumen.ui.rememberViews(pictures, selected)
            val n = load.done ?: loaded
            if (load.done == 0) ResultLine(false, stringResource(if (load.refused) R.string.pics_refused else R.string.pics_failed))
            else if (n > 0) ResultLine(
                true, if (n == 1) stringResource(R.string.pics_loaded_one) else stringResource(R.string.pics_loaded, n),
                more = if (views.hidden > 0) stringResource(R.string.pics_hidden, views.hidden) else null,
            )
        }
        if (below != null) { Spacer(Modifier.height(8.dp)); below() }
    }
}

/**
 * The views of the car from outside in two columns, the chosen one framed, each with an optional
 * [caption]. Below them the pictures from inside, only to look at. Of nearly equal ones only one is shown.
 */
@Composable
internal fun PictureGrid(pictures: List<String>, selected: Int, caption: (@Composable (Int) -> String)? = null, onRatio: ((Int, Float) -> Unit)? = null, onPick: (Int) -> Unit) {
    if (pictures.isEmpty()) return
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    val (views, loaded) = app.plumen.ui.rememberViews(pictures, selected)
    var slow by remember(pictures) { mutableStateOf(false) }
    LaunchedEffect(pictures) { while (true) { kotlinx.coroutines.delay(4000); slow = app.plumen.ui.Pictures.retry.refusing() } }
    if (slow && loaded < pictures.size) { Txt(stringResource(R.string.pics_slow), size = 13, color = p.muted); Spacer(Modifier.height(10.dp)) }
    val shown = views.exterior
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionLabel(stringResource(R.string.pics_exterior), Modifier.weight(1f))
        Txt(if (shown.size == 1) stringResource(R.string.pics_one_view) else stringResource(R.string.pics_views, shown.size), size = 12, color = p.muted, modifier = Modifier.padding(end = 4.dp))
    }
    shown.chunked(2).forEachIndexed { row, pair ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEachIndexed { col, i ->
                Column(
                    Modifier.weight(1f).height(if (caption == null) 100.dp else 124.dp).clip(shape).background(p.surface)
                        .border(1.5.dp, if (i == selected) p.active else p.border, shape)
                        .selectable(i == selected, role = Role.Button) { onPick(i) }.padding(8.dp),
                ) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        // Each place belongs to its picture, also when others leave the list.
                        androidx.compose.runtime.key(i) {
                            VehicleImage(pictures[i], stringResource(R.string.pic_view_of, row * 2 + col + 1, shown.size), onRatio = onRatio?.let { f -> { r -> f(i, r) } }, small = true)
                        }
                    }
                    if (caption != null) Txt(caption(i), size = 12, color = p.muted, maxLines = 1, modifier = Modifier.padding(top = 4.dp).align(Alignment.CenterHorizontally))
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    if (views.interior.isNotEmpty()) Interior(views.interior.map { pictures[it] })
}

/** Pictures from inside the car, folded away. */
@Composable
private fun Interior(pictures: List<String>) {
    val p = P.c
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, androidx.compose.animation.core.tween(300), label = "chevron")
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(shape).border(1.dp, p.border, shape)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(stringResource(R.string.pics_interior), size = 15, modifier = Modifier.weight(1f))
            Txt(if (pictures.size == 1) stringResource(R.string.pics_one) else stringResource(R.string.pics_n, pictures.size), size = 13, color = p.muted)
            Spacer(Modifier.width(8.dp))
            Icon(Ic.down, null, tint = p.muted, modifier = Modifier.size(18.dp).rotate(turn))
        }
        app.plumen.ui.Unfold(open) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                pictures.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { url ->
                            Box(Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(10.dp)).background(p.surface), contentAlignment = Alignment.Center) {
                                VehicleImage(url, stringResource(R.string.pics_interior), small = true)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Txt(stringResource(R.string.pics_interior_note), size = 12, color = p.dim)
            }
        }
    }
}

// ---------------- logo ----------------

@Composable
private fun Logo(path: String, modifier: Modifier) = AsyncImage(File(path.substringBefore("?")), null, modifier, contentScale = ContentScale.Fit)

/** The logo in use, and the ways to another one. */
@Composable
private fun LogoChoice(vm: MainViewModel, path: String, brand: String) {
    val p = P.c
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<String>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) { chosen = ""; vm.saveLogo(uri) } }
    Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
        if (path.isNotEmpty()) Logo(path, Modifier.fillMaxWidth().height(72.dp))
        else Txt(brand.uppercase(), size = 22, weight = FontWeight.SemiBold, letter = 3f)
    }
    Spacer(Modifier.height(14.dp))
    PButton(stringResource(R.string.logo_fetch), Modifier.fillMaxWidth(), icon = Ic.download, busy = searching) {
        scope.launch {
            searching = true
            found = runCatching { vm.searchLogos(brand) }.getOrDefault(emptyList())
            searching = false
        }
    }
    found?.let { list ->
        Spacer(Modifier.height(10.dp))
        if (list.isEmpty()) Txt(stringResource(R.string.setup_logo_none), size = 13, color = p.muted)
        LogoGrid(list, chosen) { chosen = it; vm.saveLogoUrl(it) }
    }
    Spacer(Modifier.height(10.dp))
    PButton(stringResource(R.string.logo_own), Modifier.fillMaxWidth(), icon = Ic.image) { pick.launch("image/*") }
    if (path.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        RemoveButton(stringResource(R.string.remove), Modifier.fillMaxWidth()) { chosen = ""; vm.saveLogo(null) }
    }
    SheetNote(stringResource(R.string.logo_note))
}

/** Found logos in three columns on white, as most are drawn for it. */
@Composable
internal fun LogoGrid(list: List<String>, chosen: String, onPick: (String) -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(12.dp)
    list.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { url ->
                Box(
                    Modifier.weight(1f).height(76.dp).clip(shape).background(Color.White)
                        .border(1.5.dp, if (chosen == url) p.gold else p.border, shape)
                        .clickable { onPick(url) }.padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) { 
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    AsyncImage(androidx.compose.runtime.remember(url) { app.plumen.ui.Pictures.logoRequest(ctx, url) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
