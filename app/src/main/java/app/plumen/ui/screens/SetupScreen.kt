package app.plumen.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.Brands
import app.plumen.api.Countries
import app.plumen.api.LoginState
import app.plumen.data.Units
import app.plumen.domain.Powertrain
import app.plumen.remote.RemoteBlock
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
import app.plumen.ui.Ic
import app.plumen.ui.KeyValueLine
import app.plumen.ui.MainViewModel
import app.plumen.ui.demoFromStart
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Picker
import app.plumen.ui.PictureLooks
import app.plumen.ui.SectionLabel
import app.plumen.ui.SignInError
import app.plumen.ui.SignInPhase
import app.plumen.ui.SignInUi
import app.plumen.ui.SmallButton
import app.plumen.ui.Txt
import app.plumen.ui.VehicleImage
import app.plumen.ui.rememberAnimationsOff
import kotlinx.coroutines.delay

internal enum class SetupStep { SPLASH, HELLO, SIGN_IN, PICTURE, CABLE, WHEELS, PRICE, REMOTE, DONE }

/** The pages for a car that charges by cable or not, with or without pictures. */
internal fun setupSteps(cable: Boolean, combustion: Boolean, pictures: Boolean): List<SetupStep> = SetupStep.entries.filter {
    when (it) {
        SetupStep.CABLE -> cable && pictures
        SetupStep.WHEELS -> pictures
        SetupStep.PRICE -> cable
        // Preconditioning and waking are for cars with a big battery.
        SetupStep.REMOTE -> !combustion
        else -> true
    }
}

/**
 * First-run setup in six steps: hello with the consent, signing in, the car (picture and logo, charging cable,
 * turning wheels), the price at home, remote control and a summary. Every page says what happens and why; all
 * but the first two can be skipped. Drive and units come from the account, everything can be changed in Settings.
 */
@Composable
fun SetupScreen(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val pictures = carPictures(vm)
    var step by rememberSaveable { mutableStateOf(SetupStep.SPLASH) }
    val steps = setupSteps(s.driveType == "ev" || s.driveType == "phev", s.driveType == "ice" || s.driveType == "mhev", pictures.isNotEmpty())
    val next: () -> Unit = { step = steps.firstOrNull { it > step } ?: SetupStep.DONE }
    BackHandler(enabled = step > SetupStep.HELLO) { step = steps.last { it < step } }
    UnitsFollowCountry(vm)
    LaunchedEffect(status?.powertrain) {
        val real = when (status?.powertrain) {
            Powertrain.ELECTRIC -> "ev"
            Powertrain.PLUGIN_HYBRID -> "phev"
            Powertrain.COMBUSTION -> if (s.driveType == "mhev") "mhev" else "ice"
            null -> null
        }
        if (real != null && real != s.driveType) vm.update { it.copy(driveType = real) }
    }
    val carSteps = steps.filter { it in SetupStep.PICTURE..SetupStep.WHEELS }
    val logo = remember { LogoActions(vm::searchLogos, { vm.saveLogoUrl(it) }, { vm.saveLogo(it) }) }
    fun page(at: SetupStep) = CarPage(carSteps.indexOf(at) + 1, carSteps.size, pictures, next)

    Box(Modifier.fillMaxSize().background(p.background)) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val fwd = targetState > initialState
                (slideInHorizontally(tween(260)) { if (fwd) it / 5 else -it / 5 } + fadeIn(tween(260))) togetherWith
                    (slideOutHorizontally(tween(200)) { if (fwd) -it / 5 else it / 5 } + fadeOut(tween(200)))
            },
            label = "setup",
        ) { st ->
            when (st) {
                SetupStep.SPLASH -> Splash { step = SetupStep.HELLO }
                SetupStep.HELLO -> Hello(s.termsAccepted >= TERMS_VERSION, { on -> vm.update { it.copy(termsAccepted = if (on) TERMS_VERSION else 0) } }, {
                    vm.setDemo(true)
                    vm.update { it.demoFromStart() }
                }, next)
                SetupStep.SIGN_IN -> SignInStep(vm, next)
                SetupStep.PICTURE -> PictureStep(s, { vm.update(it) }, page(st), logo)
                SetupStep.CABLE -> CableStep(s, { vm.update(it) }, page(st))
                SetupStep.WHEELS -> WheelsStep(s, { vm.update(it) }, page(st))
                SetupStep.PRICE -> SetupPage(4, stringResource(R.string.st_price), onSkip = next, footer = { PButton(stringResource(R.string.st_next), Modifier.fillMaxWidth(), main = true, onClick = next) }) {
                    PriceStep(s) { change -> vm.update(change) }
                }
                SetupStep.REMOTE -> RemoteStep(vm, next)
                SetupStep.DONE -> DoneStep(vm)
            }
        }
    }
}

// ---------------- splash ----------------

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

// ---------------- hello ----------------

@Composable
internal fun Hello(agreed: Boolean, onAgree: (Boolean) -> Unit, onDemo: () -> Unit, onStart: () -> Unit) {
    val p = P.c
    var legal by remember { mutableStateOf<String?>(null) }
    SetupPage(
        1, stringResource(R.string.st_hello), stringResource(R.string.st_hello_lead),
        footer = {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).toggleable(agreed, role = Role.Checkbox, onValueChange = onAgree).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(22.dp).border(1.5.dp, if (agreed) p.active else p.muted, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    if (agreed) Icon(Ic.check, null, tint = p.active, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(12.dp))
                val ctx = LocalContext.current
                Text(
                    agreement(ctx.getString(R.string.st_agree), stringResource(R.string.st_agree_terms) to { legal = "# Terms" }, stringResource(R.string.st_agree_privacy) to { legal = "# Privacy" }),
                    color = p.text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            PButton(stringResource(R.string.st_start), Modifier.fillMaxWidth(), main = true, enabled = agreed, onClick = onStart)
            LinkText(stringResource(R.string.st_demo), onClick = onDemo)
        },
    ) {
        Explain(stringResource(R.string.st_hello_what), stringResource(R.string.st_hello_why))
        Spacer(Modifier.height(14.dp))
        Txt(stringResource(R.string.unofficial), size = 12, color = p.muted)
    }
    legal?.let { LegalSheet(startAt = it) { legal = null } }
}

/** [template] with its two places filled by underlined words that open the text they name. */
internal fun agreement(template: String, vararg links: Pair<String, () -> Unit>): AnnotatedString = buildAnnotatedString {
    var rest = template
    links.forEachIndexed { i, (word, open) ->
        val place = "%${i + 1}\$s"
        append(rest.substringBefore(place))
        withLink(LinkAnnotation.Clickable(place, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) { open() }) { append(word) }
        rest = rest.substringAfter(place)
    }
    append(rest)
}

// ---------------- sign in ----------------

@Composable
private fun SignInStep(vm: MainViewModel, onNext: () -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val login by vm.loginState.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val state by vm.signIn.collectAsStateWithLifecycle()
    var popup by remember { mutableStateOf(false) }
    var explained by rememberSaveable { mutableStateOf(false) }
    // Not signed in yet: start with the phone's country when the brand serves it.
    LaunchedEffect(Unit) {
        if (login != LoginState.NONE) return@LaunchedEffect
        val phone = Countries.phone()
        if (phone != s.country && phone in Brands.byId(s.brandId).countries) vm.update { it.copy(country = phone) }
    }
    val ok = login == LoginState.OK && vehicles.isNotEmpty() && state.phase == SignInPhase.IDLE && state.error == null
    /** Signed in before this page: it stays until the user goes on. */
    var again by remember { mutableStateOf(!ok) }
    LaunchedEffect(ok) { if (ok && again) onNext() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.signInLeft() }
    fun open() {
        if (vm.startSignIn()) runCatching { app.plumen.SignInReturn.open(ctx); ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vm.repo.auth.startSignIn()))) }.onFailure { vm.signInLeft() }
    }
    SignInPage(
        state, connected = if (ok && !again) vm.repo.auth.account else null, app = vm.repo.auth.chosenBrand.appName, carBrand = vm.repo.auth.chosenBrand.label,
        brand = {
            Picker(s.brandId, Brands.all.map { it.id to it.label }) { id -> Brands.byId(id).let { b -> vm.update { it.copy(brandId = b.id, country = b.countryOrDefault(it.country)) } } }
        },
        country = {
            var list by remember { mutableStateOf(false) }
            SelectBox(Countries.name(Brands.byId(s.brandId).countryOrDefault(s.country), LocalConfiguration.current.locales[0])) { list = true }
            if (list) CountrySheet(vm) { list = false }
        },
        onSignIn = { if (state.error?.let { vm.signInAgain(it) } != true) { if (explained) open() else popup = true } },
        onCode = { vm.connect(it) }, onNext = onNext, onOther = { again = true; open() },
    )
    if (popup) SetupPopup(stringResource(R.string.st_pop_browser), stringResource(R.string.st_pop_browser_text), stringResource(R.string.st_pop_browser_ok), { popup = false; explained = true; open() }, onDismiss = { popup = false }) { OpenWithPicture() }
}

/** [connected]: the account when there is nothing to do here any more. [app]: name of the brand's app. */
@Composable
internal fun SignInPage(
    state: SignInUi, connected: String?, app: String, carBrand: String, brand: @Composable () -> Unit, country: @Composable () -> Unit,
    onSignIn: () -> Unit, onCode: (String) -> Unit, onNext: () -> Unit, onOther: () -> Unit,
) {
    val p = P.c
    var paste by rememberSaveable { mutableStateOf(false) }
    // Not kept in the saved state: the address holds the key to the account.
    var code by remember { mutableStateOf("") }
    val busy = state.phase != SignInPhase.IDLE
    SetupPage(
        2, stringResource(R.string.st_signin), stringResource(R.string.st_signin_lead),
        footer = {
            if (connected != null) {
                PButton(stringResource(R.string.st_next), Modifier.fillMaxWidth(), main = true, onClick = onNext)
                LinkText(stringResource(R.string.st_signin_again), onClick = onOther)
                return@SetupPage
            }
            if (busy) Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                DotSpinner(20.dp, p.gold)
                Spacer(Modifier.width(10.dp))
                Txt(stringResource(if (state.phase == SignInPhase.BROWSER) R.string.st_browser_open else R.string.st_loading_car), size = 14, color = p.muted)
            }
            state.error?.let { SignInProblem(it, state.brand, carBrand) }
            PButton(stringResource(when (state.error) {
                SignInError.OFFLINE, SignInError.NOT_LOADED, SignInError.NO_CAR -> R.string.try_again
                SignInError.EXPIRED, SignInError.BRAND -> R.string.st_signin_again
                SignInError.ADDRESS, null -> R.string.st_signin_do
            }), Modifier.fillMaxWidth(), main = true, enabled = !busy, onClick = onSignIn)
            if (state.error == SignInError.NO_CAR) {
                Spacer(Modifier.height(8.dp))
                PButton(stringResource(R.string.st_signin_again), Modifier.fillMaxWidth(), enabled = !busy, onClick = onOther)
            }
            LinkText(stringResource(R.string.st_not_back)) { paste = !paste }
        },
    ) {
        if (connected != null) {
            Card(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.check, null, tint = p.green, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Txt(stringResource(R.string.st_connected), size = 16, weight = FontWeight.Medium)
                }
                if (connected.isNotEmpty()) KeyValueLine(stringResource(R.string.account), connected)
            }
            return@SetupPage
        }
        if (paste) {
            Card(padding = 14.dp) {
                Txt(stringResource(R.string.st_paste), size = 14)
                Spacer(Modifier.height(8.dp))
                Field(code, { code = it }, stringResource(R.string.code_or_url), singleLine = false)
                Spacer(Modifier.height(8.dp))
                PButton(stringResource(R.string.connect_button), Modifier.fillMaxWidth(), enabled = code.isNotBlank() && state.phase != SignInPhase.LOADING) { onCode(code); code = "" }
                Spacer(Modifier.height(8.dp))
                Txt(stringResource(R.string.login_note, app), size = 12, color = p.muted)
            }
            Spacer(Modifier.height(14.dp))
        }
        SectionLabel(stringResource(R.string.brand))
        brand()
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.country))
        country()
        Spacer(Modifier.height(14.dp))
        ThereAndBack()
        Spacer(Modifier.height(14.dp))
        Explain(stringResource(R.string.st_signin_what), stringResource(R.string.st_signin_why))
    }
}

@Composable
private fun SelectBox(text: String, onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(p.surface).border(1.5.dp, p.border, shape).clickable(role = Role.DropdownList, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(text, size = 14, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Icon(Ic.down, null, tint = p.text, modifier = Modifier.size(16.dp))
    }
}

/** P.Lumen, the browser, and back: one after the other lights up. */
@Composable
private fun ThereAndBack() {
    val t = rememberLoop(4.5f, 2f)
    val at by remember(t) { derivedStateOf { (t() / 1.5f).toInt() } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FlowBox("P.Lumen", null, at == 0, Modifier.weight(1f))
        Icon(Ic.chevron, null, tint = P.c.muted, modifier = Modifier.size(16.dp))
        FlowBox(stringResource(R.string.st_flow_browser), Ic.globe, at == 1, Modifier.weight(1f))
        Icon(Ic.chevron, null, tint = P.c.muted, modifier = Modifier.size(16.dp))
        FlowBox(stringResource(R.string.st_flow_back), Ic.check, at == 2, Modifier.weight(1f))
    }
}

@Composable
private fun FlowBox(text: String, icon: ImageVector?, on: Boolean, modifier: Modifier) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    val a by animateFloatAsState(if (on) 1f else 0f, tween(250), label = "flow")
    val line = androidx.compose.ui.graphics.lerp(p.border, p.active, a)
    val ink = androidx.compose.ui.graphics.lerp(p.muted, p.text, a)
    Column(modifier.height(90.dp).clip(shape).border(1.5.dp, line, shape).padding(6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        if (icon == null) Icon(painterResource(R.drawable.logo_mark), null, tint = ink, modifier = Modifier.size(18.dp)) else Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(5.dp))
        Txt(text, size = 12, color = ink, align = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun SignInProblem(error: SignInError, brand: String?, carBrand: String) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    val (title, text) = when (error) {
        SignInError.OFFLINE -> R.string.st_e_offline to R.string.st_e_offline_text
        SignInError.EXPIRED -> R.string.st_e_expired to R.string.st_e_expired_text
        SignInError.NOT_LOADED -> R.string.st_e_car to R.string.st_e_car_text
        SignInError.NO_CAR -> R.string.st_e_none to R.string.st_e_none_text
        SignInError.BRAND -> R.string.st_e_brand to R.string.msg_login_wrong_brand
        SignInError.ADDRESS -> R.string.st_e_address to R.string.st_e_address_text
    }
    Row(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(shape).background(p.card).border(1.5.dp, p.red, shape).padding(12.dp)) {
        Icon(if (error == SignInError.OFFLINE) Ic.wifi else Ic.alert, null, tint = p.red, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(stringResource(title), size = 14, weight = FontWeight.SemiBold)
            Txt(
                when (error) { SignInError.BRAND -> stringResource(text, brand.orEmpty()); SignInError.NO_CAR -> stringResource(text, carBrand); else -> stringResource(text) },
                size = 13, color = p.muted,
            )
            if (error == SignInError.NO_CAR) Txt(stringResource(R.string.st_e_none_other), size = 13, color = p.muted, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

// ---------------- done ----------------

/** The first weekly backup waits until the first trips are here. */
private const val BACKUP_AFTER_MIN = 60L

@Composable
private fun DoneStep(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val remote by vm.remote.collectAsStateWithLifecycle()
    val pictures = carPictures(vm)
    LaunchedEffect(Unit) { vm.updateRemoteInfo() }
    var units by remember { mutableStateOf(false) }
    val backup by vm.backupUi.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadBackupUi() }
    // Only before Android 10, where the app may not make its own folder.
    val folder = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBackupFolder(uri, uri.lastPathSegment?.substringAfterLast(':')?.ifEmpty { null } ?: uri.lastPathSegment)
    }
    DonePage(
        picture = if (pictures.isEmpty()) null else pictures[s.imageIndex.coerceIn(pictures.indices)],
        drive = status?.let { stringResource(when (it.powertrain) { Powertrain.ELECTRIC -> R.string.drive_ev; Powertrain.PLUGIN_HYBRID -> R.string.drive_phev; else -> R.string.drive_ice }) },
        units = Units.distance.short + " · " + Units.currency.symbol, remoteReady = remote.block == RemoteBlock.NONE, onUnits = { units = true },
        backup = backup.auto, onBackup = { v -> if (v && backup.place == null) folder.launch(null) else vm.setBackupAuto(v, delayMin = BACKUP_AFTER_MIN) },
    ) { vm.update { it.copy(setupDone = true, unitsChosen = true) } }
    if (units) UnitsSheet(vm) { units = false }
}

@Composable
internal fun DonePage(picture: String?, drive: String?, units: String, remoteReady: Boolean, onUnits: () -> Unit, backup: Boolean, onBackup: (Boolean) -> Unit, onOpen: () -> Unit) {
    val p = P.c
    val still = rememberAnimationsOff()
    val tick = remember { Animatable(if (still) 1f else 0f) }
    val way = remember { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(Unit) { tick.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val here = picture == null || PictureLooks.of(picture) != null
    LaunchedEffect(here) { if (here) { delay(300); way.animateTo(0f, tween(1100, easing = FastOutSlowInEasing)) } }
    SetupPage(SETUP_STEPS, null, footer = { PButton(stringResource(R.string.st_open), Modifier.fillMaxWidth(), main = true, onClick = onOpen) }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(64.dp)) {
                val r = size.minDimension / 2 - 2.dp.toPx()
                val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawArc(p.green, -90f, 360f * (tick.value / 0.6f).coerceAtMost(1f), false, Offset(center.x - r, center.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = stroke)
                val hook = Path().apply { moveTo(size.width * 0.32f, size.height * 0.52f); lineTo(size.width * 0.45f, size.height * 0.65f); lineTo(size.width * 0.69f, size.height * 0.38f) }
                val part = Path(); val m = PathMeasure().apply { setPath(hook, false) }
                m.getSegment(0f, m.length * ((tick.value - 0.6f) / 0.4f).coerceIn(0f, 1f), part)
                drawPath(part, p.green, style = stroke)
            }
            Spacer(Modifier.height(12.dp))
            Txt(stringResource(R.string.st_done), size = 26, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Txt(stringResource(R.string.st_done_sub), size = 15, color = p.muted, align = TextAlign.Center)
        }
        Spacer(Modifier.height(14.dp))
        if (picture != null) Box(Modifier.fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            // Forwards, whichever way it looks on the picture.
            val from = if (PictureLooks.of(picture)?.frontLeft == false) -1f else 1f
            VehicleImage(picture, null, Modifier.fillMaxWidth(0.8f).graphicsLayer { translationX = from * way.value * size.width * 1.2f }, spinner = false)
        }
        Spacer(Modifier.height(14.dp))
        Card(padding = 14.dp) {
            if (drive != null) { DoneRow(stringResource(R.string.setup_drive)) { Txt(drive, size = 14); Txt(" · " + stringResource(R.string.st_drive_found), size = 14, color = p.green) }; Divider() }
            DoneRow(stringResource(R.string.units)) { Txt(units, size = 14); Spacer(Modifier.width(10.dp)); SmallButton(stringResource(R.string.change), null, onClick = onUnits) }
            Divider()
            DoneRow(stringResource(R.string.setup_sum_remote)) { Txt(stringResource(if (remoteReady) R.string.st_ready else R.string.st_later), size = 14, color = if (remoteReady) p.green else p.text) }
            Divider()
            DoneRow(stringResource(R.string.st_backup)) { app.plumen.ui.PSwitch(backup, onChange = onBackup) }
            Txt(stringResource(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) R.string.st_backup_sub else R.string.st_backup_sub_folder), size = 12, color = p.dim, modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun DoneRow(label: String, value: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
    Txt(label, size = 14, color = P.c.muted, modifier = Modifier.weight(1f))
    value()
}
