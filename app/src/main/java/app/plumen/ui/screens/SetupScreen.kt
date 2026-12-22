package app.plumen.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.Brands
import app.plumen.api.LoginState
import app.plumen.domain.Powertrain
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.ChipFlow
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.KeyValueLine
import app.plumen.ui.LimitSlider
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import app.plumen.ui.VehicleImage
import app.plumen.ui.carPictureUrl
import app.plumen.ui.plumenBorder
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Version of the terms the user accepts in the setup; raise it when the terms change. */
// 5 was already used by 0.3.2-beta.36, so the next change is 6.
const val TERMS_VERSION = 4

private enum class Step { SPLASH, WELCOME, CAR, LOGO, TERMS, ACCOUNT, PICTURE, CHARGING, DONE }

/**
 * First-run setup: splash (2 s), welcome, car type, logo, terms, account, picture, charging
 * (electric and plug-in hybrid only) and a summary. Every choice can be changed later in Settings.
 */
@Composable
fun SetupScreen(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(Step.SPLASH) }
    val electric = s.driveType == "ev" || s.driveType == "phev"
    val flow = remember(electric) { Step.entries.filter { it != Step.CHARGING || electric } }
    val idx = flow.indexOf(step).coerceAtLeast(0)
    val next: () -> Unit = { step = flow.getOrElse(idx + 1) { Step.DONE } }
    val back: () -> Unit = { step = flow.getOrElse(idx - 1) { Step.WELCOME }.let { if (it == Step.SPLASH) Step.WELCOME else it } }
    BackHandler(enabled = step.ordinal > Step.WELCOME.ordinal) { back() }

    // Once the car is connected, its real drive type wins over the user's guess.
    val status by vm.status.collectAsStateWithLifecycle()
    LaunchedEffect(status?.powertrain) {
        val real = when (status?.powertrain) {
            Powertrain.ELECTRIC -> "ev"
            Powertrain.PLUGIN_HYBRID -> "phev"
            Powertrain.COMBUSTION -> if (s.driveType == "mhev") "mhev" else "ice"
            null -> null
        }
        if (real != null && real != s.driveType) vm.update { it.copy(driveType = real) }
    }

    Box(Modifier.fillMaxSize().background(p.background)) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val fwd = targetState.ordinal > initialState.ordinal
                (slideInHorizontally(tween(260)) { if (fwd) it / 5 else -it / 5 } + fadeIn(tween(260))) togetherWith
                    (slideOutHorizontally(tween(200)) { if (fwd) -it / 5 else it / 5 } + fadeOut(tween(200)))
            },
            label = "setup",
        ) { st ->
            when (st) {
                Step.SPLASH -> Splash { step = Step.WELCOME }
                Step.WELCOME -> Welcome(vm, next)
                Step.CAR -> Page(idx, flow.size, R.string.setup_car_title, R.string.setup_car_sub, back, next) { CarStep(vm) }
                Step.LOGO -> Page(idx, flow.size, R.string.setup_logo_title, R.string.setup_logo_sub, back, next) { LogoStep(vm) }
                Step.TERMS -> Page(idx, flow.size, R.string.setup_terms_title, null, back, next, canGo = s.termsAccepted >= TERMS_VERSION) { TermsStep(vm) }
                Step.ACCOUNT -> AccountPage(vm, idx, flow.size, back, next)
                Step.PICTURE -> Page(idx, flow.size, R.string.setup_picture_title, R.string.setup_picture_sub, back, next) { PictureStep(vm) }
                Step.CHARGING -> Page(idx, flow.size, R.string.setup_charging_title, R.string.setup_charging_sub, back, next) { ChargingStep(vm) }
                Step.DONE -> Done(vm)
            }
        }
    }
}

// ---------------- frame ----------------

@Composable
private fun Page(
    index: Int, count: Int, title: Int, sub: Int?, onBack: () -> Unit, onNext: () -> Unit,
    canGo: Boolean = true, nextLabel: Int = R.string.setup_continue, skip: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = P.c
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.back, stringResource(R.string.back), tint = p.text, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.weight(1f))
            // Progress: one dash per step after the welcome screen, gold up to the current one.
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (i in 2 until count) {
                    Box(Modifier.width(if (i == index) 18.dp else 8.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (i <= index) p.gold else p.border))
                }
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(40.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            Txt(stringResource(title), size = 26, weight = FontWeight.SemiBold)
            if (sub != null) {
                Spacer(Modifier.height(8.dp))
                Txt(stringResource(sub), size = 14, color = p.muted)
            }
            Spacer(Modifier.height(20.dp))
            content()
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            PButton(stringResource(nextLabel), Modifier.fillMaxWidth(), selected = canGo, enabled = canGo, onClick = onNext)
            if (skip != null) {
                Spacer(Modifier.height(8.dp))
                PButton(stringResource(R.string.setup_skip), Modifier.fillMaxWidth(), onClick = skip)
            }
        }
    }
}

// ---------------- splash & welcome ----------------

@Composable
fun Splash(onDone: () -> Unit) {
    val p = P.c
    var go by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (go) 1f else 0f, tween(1900, easing = LinearEasing), label = "load")
    LaunchedEffect(Unit) { go = true; delay(2000); onDone() }
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.logo_mark), null, tint = p.gold, modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(14.dp))
            Txt("P.Lumen", size = 28, weight = FontWeight.SemiBold, letter = 0.5f)
            Spacer(Modifier.height(28.dp))
            Box(Modifier.width(140.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(p.border)) {
                Box(Modifier.fillMaxWidth(progress).height(3.dp).background(p.gold))
            }
            Spacer(Modifier.height(10.dp))
            Txt(stringResource(R.string.setup_loading), size = 12, color = p.dim)
        }
        Txt(
            stringResource(R.string.made_by), size = 12, color = p.dim, letter = 0.3f,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp),
        )
    }
}

@Composable
private fun Welcome(vm: MainViewModel, onStart: () -> Unit) {
    val p = P.c
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp)) {
        Spacer(Modifier.weight(1f))
        Icon(painterResource(R.drawable.logo_mark), null, tint = p.gold, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(24.dp))
        Txt(stringResource(R.string.setup_welcome_title), size = 30, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(R.string.setup_welcome_sub), size = 15, color = p.muted)
        Spacer(Modifier.height(12.dp))
        Txt(stringResource(R.string.unofficial), size = 12, color = p.dim)
        Spacer(Modifier.weight(1.4f))
        PButton(stringResource(R.string.setup_start), Modifier.fillMaxWidth(), selected = true, onClick = onStart)
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.setup_demo), Modifier.fillMaxWidth()) {
            vm.setDemo(true)
            vm.update { it.copy(setupDone = true) }
        }
    }
}

// ---------------- car ----------------

@Composable
private fun CarStep(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    // Not signed in yet: start with the phone's country when the brand serves it.
    LaunchedEffect(Unit) {
        if (vm.repo.auth.state != app.plumen.api.LoginState.NONE) return@LaunchedEffect
        val phone = app.plumen.api.Countries.phone()
        if (phone != s.country && phone in Brands.byId(s.brandId).countries) vm.update { it.copy(country = phone) }
    }
    SectionLabel(stringResource(R.string.brand))
    ChipFlow {
        Brands.all.forEach { b -> Chip(b.label, s.brandId == b.id) { vm.update { it.copy(brandId = b.id, country = b.countryOrDefault(it.country)) } } }
    }
    Spacer(Modifier.height(12.dp))
    Card(padding = 8.dp) { CountryPicker(vm) }
    Spacer(Modifier.height(20.dp))
    SectionLabel(stringResource(R.string.setup_drive))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple("ev", R.string.drive_ev, R.string.drive_ev_sub) to Ic.bolt,
            Triple("phev", R.string.drive_phev, R.string.drive_phev_sub) to Ic.plug,
            Triple("mhev", R.string.drive_mhev, R.string.drive_mhev_sub) to Ic.leaf,
            Triple("ice", R.string.drive_ice, R.string.drive_ice_sub) to Ic.fuel,
        ).forEach { (t, icon) ->
            ChoiceRow(icon, stringResource(t.second), stringResource(t.third), s.driveType == t.first) {
                vm.update { it.copy(driveType = t.first) }
            }
        }
    }
}

/** Selectable row: icon, title and line below; only the border changes (silver on touch, gold when chosen). */
@Composable
private fun ChoiceRow(icon: ImageVector, title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(16.dp)
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(p.card).plumenBorder(interaction, selected, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) p.gold else p.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 15, weight = FontWeight.Medium)
            Txt(sub, size = 12, color = p.muted)
        }
        if (selected) Icon(Ic.check, null, tint = p.gold, modifier = Modifier.size(20.dp))
    }
}

// ---------------- logo ----------------

@Composable
private fun LogoStep(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val brand = Brands.all.firstOrNull { it.id == s.brandId }?.label ?: "Peugeot"
    var results by remember { mutableStateOf<List<String>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) { chosen = "own"; vm.saveLogo(uri) } }
    fun search() = scope.launch {
        searching = true
        results = runCatching { vm.searchLogos(brand) }.getOrDefault(emptyList())
        searching = false
    }
    LaunchedEffect(brand) { if (results == null) search() }

    // Current choice
    Card(padding = 16.dp) {
        Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
            if (s.logoPath.isNotEmpty()) {
                AsyncImage(File(s.logoPath.substringBefore("?")), null, Modifier.height(56.dp).fillMaxWidth(), contentScale = ContentScale.Fit)
            } else {
                Txt(brand.uppercase(), size = 22, weight = FontWeight.SemiBold, letter = 3f)
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionLabel(stringResource(R.string.setup_logo_found), Modifier.weight(1f))
        if (searching) DotSpinner(18.dp, p.gold)
    }
    val list = results.orEmpty()
    if (!searching && results != null && list.isEmpty()) Txt(stringResource(R.string.setup_logo_none), size = 13, color = p.muted)
    list.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { url ->
                val on = chosen == url
                Box(
                    Modifier.weight(1f).height(76.dp).clip(RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color.White)
                        .border(1.5.dp, if (on) p.gold else p.border, RoundedCornerShape(12.dp))
                        .clickable { chosen = url; vm.saveLogoUrl(url) }
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) { AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Spacer(Modifier.height(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PButton(stringResource(R.string.setup_logo_again), Modifier.fillMaxWidth(), icon = Ic.refresh, enabled = !searching) { search() }
        PButton(stringResource(R.string.logo_upload), Modifier.fillMaxWidth(), icon = Ic.upload, selected = chosen == "own") { pick.launch("image/*") }
        PButton(stringResource(R.string.setup_logo_text), Modifier.fillMaxWidth(), selected = s.logoPath.isEmpty()) { chosen = ""; vm.saveLogo(null) }
    }
    Spacer(Modifier.height(12.dp))
    Txt(stringResource(R.string.setup_logo_note), size = 12, color = p.dim)
}

// ---------------- terms ----------------

@Composable
private fun TermsStep(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    var show by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TermLine(Ic.shield, stringResource(R.string.setup_terms_1))
        TermLine(Ic.fingerprint, stringResource(R.string.setup_terms_2))
        TermLine(Ic.remote, stringResource(R.string.setup_terms_3))
    }
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PButton(stringResource(R.string.terms_of_use), Modifier.weight(1f)) { show = true }
        PButton(stringResource(R.string.privacy_policy), Modifier.weight(1f)) { show = true }
    }
    Spacer(Modifier.height(16.dp))
    val accepted = s.termsAccepted >= TERMS_VERSION
    val shape = RoundedCornerShape(16.dp)
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(p.card).plumenBorder(interaction, accepted, shape)
            .clickable(interactionSource = interaction, indication = null) { vm.update { it.copy(termsAccepted = if (accepted) 0 else TERMS_VERSION) } }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).border(1.5.dp, if (accepted) p.gold else p.muted, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) { if (accepted) Icon(Ic.check, null, tint = p.gold, modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.width(12.dp))
        Txt(stringResource(R.string.setup_terms_agree), size = 14, modifier = Modifier.weight(1f))
    }
    if (show) LegalSheet { show = false }
}

@Composable
private fun TermLine(icon: ImageVector, text: String) {
    val p = P.c
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = p.muted, modifier = Modifier.size(20.dp).padding(top = 1.dp))
        Spacer(Modifier.width(12.dp))
        Txt(text, size = 14, color = p.text, modifier = Modifier.weight(1f))
    }
}

/**
 * Full terms of use and privacy policy (English, bundled with the app). [atServices]: opened from the
 * update notice; starts at "Services the app contacts", and lines starting with "+ " (new in this
 * version) get a gold dot.
 */
@Composable
fun LegalSheet(atServices: Boolean = false, onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val text = remember { runCatching { ctx.resources.openRawResource(R.raw.legal).bufferedReader().use { it.readText() } }.getOrDefault("") }
    val scroll = rememberScrollState()
    var servicesY by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(servicesY) { if (atServices) servicesY?.let { scroll.animateScrollTo(it) } }
    Sheet(stringResource(R.string.terms_title), onDismiss, scroll) {
        text.split("\n\n").forEach { block ->
            val b = block.trim()
            when {
                b.startsWith("# ") -> {
                    Spacer(Modifier.height(6.dp))
                    Txt(b.removePrefix("# "), size = 17, weight = FontWeight.SemiBold)
                }
                b.lines().any { it.startsWith("- ") || it.startsWith("+ ") } -> Column(
                    Modifier.onGloballyPositioned { if (b.startsWith(SERVICES)) servicesY = it.positionInParent().y.toInt() },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    b.lines().forEach { line ->
                        // New services get a gold dot only when opened from the update notice.
                        val bullet = line.startsWith("- ") || line.startsWith("+ ")
                        val new = atServices && line.startsWith("+ ")
                        if (bullet) Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.width(14.dp).padding(top = 6.dp)) {
                                if (new) Box(Modifier.size(8.dp).clip(CircleShape).background(p.gold))
                                else Box(Modifier.padding(start = 2.dp).size(4.dp).clip(CircleShape).background(p.muted))
                            }
                            Txt(line.substring(2), size = 13, color = p.muted, modifier = Modifier.weight(1f))
                        } else Txt(line, size = 13, color = p.muted)
                    }
                }
                else -> Txt(b, size = 13, color = p.muted)
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** First words of the services block in legal.txt. */
private const val SERVICES = "Services the app contacts"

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
    if (read) { LegalSheet(atServices = true) { read = false; accept() }; return }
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
            Txt(stringResource(R.string.terms_update_body), size = 14, color = p.muted)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton(stringResource(R.string.terms_update_read), Modifier.weight(1f)) { read = true }
                PButton(stringResource(R.string.ok), Modifier.weight(1f), selected = true) { accept() }
            }
        }
    }
}

// ---------------- account ----------------

@Composable
private fun AccountPage(vm: MainViewModel, index: Int, count: Int, onBack: () -> Unit, onNext: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val login by vm.loginState.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    val ok = login == LoginState.OK
    Page(index, count, R.string.setup_account_title, R.string.setup_account_sub, onBack, onNext, canGo = ok, skip = if (ok) null else onNext) {
        if (ok) {
            Card(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.check, null, tint = p.green, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Txt(stringResource(R.string.connected), size = 16, weight = FontWeight.Medium)
                }
                if (vm.repo.auth.account.isNotEmpty()) KeyValueLine(stringResource(R.string.account), vm.repo.auth.account)
            }
            return@Page
        }
        Card(padding = 14.dp) {
            Txt(stringResource(R.string.login_step1, vm.repo.auth.chosenBrand.appName), size = 14, color = p.muted)
            Spacer(Modifier.height(10.dp))
            PButton(stringResource(R.string.open_login), Modifier.fillMaxWidth(), icon = Ic.link, selected = true) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vm.repo.auth.authorizeUrl()))) }
            }
            Spacer(Modifier.height(14.dp))
            Txt(stringResource(R.string.login_step2), size = 14, color = p.muted)
            Spacer(Modifier.height(10.dp))
            Field(code, { code = it }, stringResource(R.string.code_or_url), singleLine = false)
            Spacer(Modifier.height(10.dp))
            PButton(
                stringResource(if (refreshing) R.string.connecting else R.string.connect_button), Modifier.fillMaxWidth(),
                enabled = code.isNotBlank() && !refreshing, busy = refreshing,
            ) { vm.connect(code); code = "" }
        }
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(R.string.login_note, vm.repo.auth.chosenBrand.appName), size = 12, color = p.dim)
    }
}

// ---------------- pictures ----------------

@Composable
private fun PictureGrid(pictures: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val p = P.c
    pictures.chunked(2).forEachIndexed { row, pair ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEachIndexed { col, url ->
                val i = row * 2 + col
                AsyncImage(
                    carPictureUrl(url), null,
                    Modifier.weight(1f).height(96.dp).clip(RoundedCornerShape(12.dp)).background(p.card)
                        .border(1.5.dp, if (i == selected) p.gold else p.border, RoundedCornerShape(12.dp))
                        .clickable { onPick(i) },
                    contentScale = ContentScale.Fit,
                )
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun PictureStep(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val pictures = vehicles.firstOrNull { it.id == s.selectedVehicleId }?.pictures.orEmpty()
    if (pictures.isEmpty()) {
        Txt(stringResource(R.string.setup_no_pictures), size = 14, color = p.muted)
        return
    }
    if (s.imageIndex in pictures.indices) {
        Card(padding = 12.dp) { VehicleImage(pictures[s.imageIndex], null) }
        Spacer(Modifier.height(14.dp))
    }
    PictureGrid(pictures, s.imageIndex) { i -> vm.update { it.copy(imageIndex = i) } }
}

// ---------------- charging ----------------

@Composable
private fun ChargingStep(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val pictures = vehicles.firstOrNull { it.id == s.selectedVehicleId }?.pictures.orEmpty()
    if (pictures.isNotEmpty()) {
        SectionLabel(stringResource(R.string.charge_image))
        PictureGrid(pictures, s.chargeImageIndex) { i -> vm.update { it.copy(chargeImageIndex = i, chargePortX = -1f, chargePortY = -1f, chargeFlap = "") } }
        if (s.chargeImageIndex in pictures.indices) {
            Spacer(Modifier.height(6.dp))
            Card(padding = 12.dp) {
                app.plumen.ui.FlapEditor(pictures[s.chargeImageIndex], s.chargeFlap) { f ->
                    val c = app.plumen.ui.flapCentre(app.plumen.ui.parseFlap(f))
                    vm.update { it.copy(chargeFlap = f, chargePortX = c.x, chargePortY = c.y) }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
    Card(padding = 14.dp) {
        LimitSlider(stringResource(R.string.charge_limit), s.chargeLimit) { v -> vm.update { it.copy(chargeLimit = v) } }
    }
    Spacer(Modifier.height(14.dp))
    var price by remember { mutableStateOf(Fmt.n(s.electricityPrice, 2)) }
    Field(price, { v ->
        price = v
        v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }?.let { d -> vm.update { it.copy(electricityPrice = d) } }
    }, stringResource(R.string.price_electricity), number = true)
    Spacer(Modifier.height(6.dp))
    Txt(stringResource(R.string.setup_price_note), size = 12, color = p.dim)
}

// ---------------- done ----------------

@Composable
private fun Done(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val login by vm.loginState.collectAsStateWithLifecycle()
    val brand = Brands.all.firstOrNull { it.id == s.brandId }?.label ?: "Peugeot"
    val drive = stringResource(when (s.driveType) { "phev" -> R.string.drive_phev; "mhev" -> R.string.drive_mhev; "ice" -> R.string.drive_ice; else -> R.string.drive_ev })
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp)) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(64.dp).clip(CircleShape).border(1.5.dp, p.gold, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Ic.check, null, tint = p.gold, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(20.dp))
        Txt(stringResource(R.string.setup_done_title), size = 28, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(R.string.setup_done_sub), size = 14, color = p.muted)
        Spacer(Modifier.height(20.dp))
        Card(padding = 14.dp) {
            KeyValueLine(stringResource(R.string.setup_sum_car), "$brand · $drive")
            KeyValueLine(stringResource(R.string.logo), stringResource(if (s.logoPath.isEmpty()) R.string.setup_logo_as_text else R.string.setup_logo_as_image))
            KeyValueLine(stringResource(R.string.account), stringResource(if (login == LoginState.OK) R.string.connected else R.string.not_connected))
            KeyValueLine(stringResource(R.string.setup_sum_remote), stringResource(R.string.setup_later))
        }
        Spacer(Modifier.weight(1.4f))
        PButton(stringResource(R.string.setup_open), Modifier.fillMaxWidth(), selected = true) {
            vm.update { it.copy(setupDone = true) }
            if (login == LoginState.OK) vm.refresh(app.plumen.core.LogText.OPENED)
        }
    }
}
