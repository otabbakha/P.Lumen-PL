package app.plumen.ui.screens

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.BuildConfig
import app.plumen.MainActivity
import app.plumen.R
import app.plumen.api.Countries
import app.plumen.api.LoginState
import app.plumen.data.KwhCorrection
import app.plumen.data.PriceMode
import app.plumen.data.Language
import app.plumen.data.ThemeMode
import app.plumen.remote.RemoteBlock
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.domain.Powertrain
import app.plumen.domain.RawKind
import app.plumen.ui.Divider
import app.plumen.ui.Field
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.Unfold
import app.plumen.ui.RemoveButton
import app.plumen.ui.FoldButton
import app.plumen.ui.KeyValueLine
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.RemoteInfo
import app.plumen.ui.Segmented
import app.plumen.ui.SetupPhase
import app.plumen.ui.SetupUi
import app.plumen.ui.SmsUi
import app.plumen.ui.SectionLabel
import app.plumen.ui.ToggleRow
import app.plumen.ui.Txt
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.AppLock
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.StepSlider
import app.plumen.data.LockMode
import app.plumen.data.PlugFilter
import coil.compose.AsyncImage
import java.io.File

/** [parent]: the page that going back leads to (null = the menu). */
enum class SettingsPage(val title: Int, val parent: SettingsPage? = null) {
    CONNECTION(R.string.set_connection), VEHICLE(R.string.set_vehicle), PRICES(R.string.set_prices),
    NOTIFICATIONS(R.string.set_notifications), MAP(R.string.set_map), SECURITY(R.string.set_security_backup),
    APP(R.string.set_app), ABOUT(R.string.set_about), ADVANCED(R.string.set_advanced),
    CLOUD(R.string.set_cloud, ADVANCED),
    /** The stored answers of one kind; its title is the kind (see [MainViewModel.rawKind]). */
    RAW(R.string.set_cloud, CLOUD),

    // Pages of older versions. An update installed while one of them was open restores it by name.
    REMOTE(R.string.set_remote), WEATHER(R.string.weather), BATTERY(R.string.set_advanced), UPDATES(R.string.set_updates),
    BACKUP(R.string.set_backup), ANDROID_AUTO(R.string.set_android_auto), PLACES(R.string.set_places), CLOUD_TRIPS(R.string.tab_trips);

    /** The page that has the content of an old one now, otherwise the page itself. */
    val current: SettingsPage get() = when (this) {
        REMOTE -> CONNECTION; WEATHER -> VEHICLE; BATTERY -> ADVANCED; UPDATES -> ABOUT
        BACKUP -> SECURITY; ANDROID_AUTO -> APP; PLACES -> MAP; CLOUD_TRIPS -> CLOUD
        else -> this
    }
}

/**
 * Settings menu and its sub-pages. Going back works like Android 16: while the back gesture is
 * swiped from the screen edge, the sub-page follows the finger and the menu becomes visible behind
 * it; letting go finishes the slide (or springs back if the gesture is cancelled). Opening a page
 * slides it in from the right.
 */
@Composable
fun SettingsScreen(vm: MainViewModel, page: SettingsPage?, active: Boolean, again: kotlinx.coroutines.flow.Flow<*>, navigate: (SettingsPage?) -> Unit) {
    val p = P.c
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(page) }
    val slide = remember { Animatable(if (page != null) 0f else 1f) }   // 0 = page fully shown, 1 = slid away
    var dir by remember { mutableFloatStateOf(1f) }                     // +1 slides to the right, -1 to the left
    val menuScroll = rememberScrollState()
    app.plumen.ui.ScrollUpOn(again, menuScroll)
    // A page keeps its position while one of its own sub-pages is open.
    val scrolls = remember { mutableMapOf<SettingsPage, androidx.compose.foundation.ScrollState>() }
    LaunchedEffect(page) {
        if (page != null && shown?.parent == page) {
            // Back from a sub-page: it slides away and its parent already stands behind it.
            slide.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
            scrolls.remove(shown)
            shown = page
            slide.snapTo(0f)
        } else if (page != null) {
            if (shown != page || slide.value > 0f) {
                shown = page; dir = 1f
                slide.snapTo(1f)
                slide.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
            }
        } else if (shown != null) {
            slide.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
            shown = null
            scrolls.clear()
        }
    }
    PredictiveBackHandler(enabled = active && page != null) { events ->
        try {
            events.collect { e ->
                dir = if (e.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                slide.snapTo(e.progress * 0.85f)
            }
            navigate(page?.parent)
        } catch (e: CancellationException) {
            scope.launch { slide.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) }
            throw e
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val k = slide.value
        val current = shown
        // On the way to the menu itself (tab tapped again) the menu stands behind.
        val behind = current?.parent?.takeIf { page != null }
        if (behind != null) {
            // Under a sub-page: always composed, so nothing blinks when it becomes the page itself.
            Column(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationX = -dir * (1f - k) * w * 0.22f; alpha = if (k > 0f) 0.55f + 0.45f * k else 0f }
                    .verticalScroll(scrolls.getOrPut(behind) { androidx.compose.foundation.ScrollState(0) }).padding(horizontal = 8.dp),
            ) { PageContent(vm, behind, navigate) }
        } else if (current == null || k > 0f) {
            // the previous page (menu), waiting behind with a little parallax
            Column(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationX = -dir * (1f - k) * w * 0.22f; alpha = if (current == null) 1f else 0.55f + 0.45f * k }
                    .verticalScroll(menuScroll).padding(horizontal = 8.dp),
            ) {
                Txt(stringResource(R.string.tab_settings), size = 26, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 22.dp, bottom = 14.dp))
                SettingsMenu(vm, navigate)
                BottomBarSpace()
            }
        }
        if (current != null) {
            val corner = (k * 4f).coerceAtMost(1f) * 28f
            Column(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        translationX = dir * k * w
                        val sc = 1f - 0.06f * (k * 2f).coerceAtMost(1f)
                        scaleX = sc; scaleY = sc
                        shape = RoundedCornerShape(corner.dp); clip = corner > 0f
                        shadowElevation = if (k > 0f) 16.dp.toPx() else 0f
                    }
                    .background(p.background)
                    .verticalScroll(scrolls.getOrPut(current) { androidx.compose.foundation.ScrollState(0) }).padding(horizontal = 8.dp),
            ) { PageContent(vm, current, navigate) }
        }
    }
}

@Composable
private fun PageContent(vm: MainViewModel, current: SettingsPage, navigate: (SettingsPage?) -> Unit) {
    val p = P.c
    Row(Modifier.padding(top = 18.dp, bottom = 14.dp).clickable { navigate(current.parent) }, verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.back, stringResource(R.string.back), tint = p.muted, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        val kind by vm.rawKind.collectAsStateWithLifecycle()
        Txt(stringResource(if (current == SettingsPage.RAW) kind.title else current.title), size = 22, weight = FontWeight.SemiBold, maxLines = 1)
    }
    when (current) {
        SettingsPage.CONNECTION -> ConnectionPage(vm)
        SettingsPage.VEHICLE -> VehiclePage(vm)
        SettingsPage.PRICES -> PricesPage(vm) { navigate(it) }
        SettingsPage.NOTIFICATIONS -> NotificationsPage(vm)
        SettingsPage.MAP -> PlacesPage(vm)
        SettingsPage.SECURITY -> {
            SectionLabel(stringResource(R.string.set_security))
            SecurityPage(vm)
            Spacer(Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.set_backup))
            BackupPage(vm)
        }
        SettingsPage.APP -> {
            AppPage(vm)
            Spacer(Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.set_android_auto))
            AndroidAutoPage(vm) { navigate(it) }
        }
        SettingsPage.ABOUT -> AboutPage(vm)
        SettingsPage.ADVANCED -> AdvancedPage(vm) { navigate(it) }
        SettingsPage.CLOUD -> CloudPage(vm) { navigate(it) }
        SettingsPage.RAW -> RawPage(vm)
        else -> Unit // never shown, see SettingsPage.current
    }
    BottomBarSpace()
}

@Composable
private fun SettingsMenu(vm: MainViewModel, navigate: (SettingsPage) -> Unit) {
    val p = P.c
    val login by vm.loginState.collectAsStateWithLifecycle()
    val remote by vm.remote.collectAsStateWithLifecycle()
    val fault by vm.commandFault.collectAsStateWithLifecycle(null)
    val s by vm.settings.collectAsStateWithLifecycle()
    if (s.demo) {
        Card(padding = 8.dp) {
            ListRow(Ic.close, stringResource(R.string.end_demo), sub = stringResource(R.string.end_demo_sub), chevron = false) { vm.setDemo(false) }
        }
        Spacer(Modifier.height(12.dp))
    }
    Card(padding = 8.dp) {
        ListRow(
            Ic.link, stringResource(R.string.set_connection),
            value = loginText(login).first, valueColor = loginText(login).second,
            sub = stringResource(R.string.set_connection_sub, "").trimEnd(), subValue = remoteState(remote, fault?.remoteDown == true),
        ) { navigate(SettingsPage.CONNECTION) }
        Divider()
        ListRow(Ic.image, stringResource(R.string.set_vehicle), sub = stringResource(R.string.set_vehicle_sub)) { navigate(SettingsPage.VEHICLE) }
        Divider()
        val ev by vm.repo.evcc.collectAsStateWithLifecycle()
        ListRow(Ic.euro, stringResource(R.string.set_prices), value = if (s.evccOn) {
            // evcc is the price source: show it with its current price
            "evcc" + (ev.price?.let { " · " + Fmt.n(it * 100, 1) + " ct/kWh" } ?: "")
        } else when (s.priceMode) {
            PriceMode.FIXED -> Fmt.n(s.electricityPrice, 2) + " €/kWh"
            PriceMode.TARIFF -> stringResource(R.string.price_tariff)
            PriceMode.DYNAMIC -> stringResource(R.string.price_dynamic)
        }) { navigate(SettingsPage.PRICES) }
        Divider()
        ListRow(Ic.bell, stringResource(R.string.set_notifications)) { navigate(SettingsPage.NOTIFICATIONS) }
        Divider()
        ListRow(Ic.map, stringResource(R.string.set_map), sub = stringResource(R.string.set_places)) { navigate(SettingsPage.MAP) }
        Divider()
        ListRow(Ic.shield, stringResource(R.string.set_security_backup), value = stringResource(if (s.lockMode == LockMode.OFF) R.string.off else R.string.on)) { navigate(SettingsPage.SECURITY) }
        Divider()
        ListRow(Ic.sliders, stringResource(R.string.set_app), sub = stringResource(R.string.set_app_sub)) { navigate(SettingsPage.APP) }
        Divider()
        val upd by vm.updateUi.collectAsStateWithLifecycle()
        ListRow(
            Ic.info, stringResource(R.string.set_about), sub = stringResource(R.string.set_about_sub),
            value = if (upd.release != null) stringResource(R.string.update_available) else null, valueColor = p.gold,
        ) { navigate(SettingsPage.ABOUT) }
    }
    Spacer(Modifier.height(12.dp))
    Card(padding = 8.dp) {
        ListRow(Ic.wrench, stringResource(R.string.set_advanced), sub = stringResource(R.string.set_advanced_sub)) { navigate(SettingsPage.ADVANCED) }
    }
    if (BuildConfig.DONATE_URL.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        SupportCard()
    }
}

/** The last card of the settings. It only opens the sheet; the donation page opens from the button in there. */
@Composable
private fun SupportCard() {
    val p = P.c
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Card(
        Modifier.clickable(interaction, indication = null, role = Role.Button) { open = true },
        padding = 14.dp, borderColor = if (pressed) p.silver else p.border.copy(alpha = 0.6f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).border(1.5.dp, p.active, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(Ic.heart, null, tint = p.active, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(stringResource(R.string.support), size = 15, weight = FontWeight.SemiBold)
                Txt(stringResource(R.string.support_sub), size = 12, color = p.muted)
            }
            Spacer(Modifier.width(6.dp))
            Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
        }
    }
    if (open) SupportSheet { open = false }
}

@Composable
private fun loginText(l: LoginState): Pair<String, androidx.compose.ui.graphics.Color> = when (l) {
    LoginState.OK -> stringResource(R.string.connected) to P.c.green
    LoginState.EXPIRED -> stringResource(R.string.expired) to P.c.red
    LoginState.NONE -> stringResource(R.string.not_connected) to P.c.muted
}

/** Green only after a connection check or a command has worked. [failed]: remote control itself is down (see [app.plumen.remote.CommandReport.remoteDown]). */
@Composable
private fun remoteState(r: RemoteInfo, failed: Boolean): Pair<String, androidx.compose.ui.graphics.Color> = when (r.block) {
    RemoteBlock.NONE -> when {
        failed -> stringResource(R.string.not_working) to P.c.red
        r.checked -> stringResource(R.string.ready) to P.c.green
        else -> stringResource(R.string.not_checked) to P.c.muted
    }
    RemoteBlock.REJECTED -> stringResource(R.string.rejected) to P.c.red
    RemoteBlock.NOT_CONNECTED -> stringResource(R.string.not_connected) to P.c.muted
    RemoteBlock.NOT_SET_UP -> stringResource(R.string.not_set_up) to P.c.muted
}

// ---------------- account connection ----------------

/** Country of the brand account; the list holds the countries the brand's official app serves. */
@Composable
internal fun CountryPicker(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val brand = app.plumen.api.Brands.byId(s.brandId)
    val current = brand.countryOrDefault(s.country)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    var open by remember { mutableStateOf(false) }
    ListRow(Ic.pin, stringResource(R.string.country), value = Countries.name(current, locale)) { open = true }
    if (open) {
        val list = remember(brand, locale) { brand.countries.keys.map { it to Countries.name(it, locale) }.sortedBy { it.second } }
        Sheet(stringResource(R.string.country), onDismiss = { open = false }) {
            list.forEach { (code, name) ->
                ListRow(null, name, value = if (code == current) stringResource(R.string.selected) else null, valueColor = P.c.active, chevron = false) {
                    vm.update { it.copy(country = code) }; open = false
                }
            }
        }
    }
}

/** The state of one connection at a glance; [onClick] opens what went wrong. */
@Composable
private fun StateCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, color: androidx.compose.ui.graphics.Color, subColor: androidx.compose.ui.graphics.Color = P.c.muted, onClick: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Card(
        if (onClick != null) Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = onClick) else Modifier,
        padding = 14.dp, borderColor = if (pressed) P.c.silver else P.c.border.copy(alpha = 0.6f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).border(1.5.dp, color, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(title, size = 19, weight = FontWeight.SemiBold, color = color)
                Spacer(Modifier.height(2.dp))
                Txt(sub, size = 13, color = subColor)
            }
            if (onClick != null) {
                Spacer(Modifier.width(6.dp))
                Icon(Ic.chevron, null, tint = P.c.dim, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** "signed in 3 days ago"; null when the time of the sign-in is not known. */
@Composable
private fun signedInText(at: Long?): String? {
    val zone = java.time.ZoneId.systemDefault()
    val day = at?.let { java.time.Instant.ofEpochSecond(it).atZone(zone).toLocalDate() } ?: return null
    return when (val days = java.time.temporal.ChronoUnit.DAYS.between(day, java.time.LocalDate.now(zone)).toInt()) {
        in Int.MIN_VALUE..0 -> stringResource(R.string.signed_in_today)
        1 -> stringResource(R.string.signed_in_yesterday)
        else -> stringResource(R.string.signed_in_days, days)
    }
}

/** Two states at the top; everything rarely needed is folded and opens by itself when something is missing. */
@Composable
private fun ConnectionPage(vm: MainViewModel) {
    val login by vm.loginState.collectAsStateWithLifecycle()
    val auth = vm.repo.auth
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val (title, color) = loginText(login)
    StateCard(
        Ic.link, title,
        listOfNotNull(auth.brand.label, Countries.name(auth.country, locale), signedInText(auth.signedInAt).takeIf { login == LoginState.OK }).joinToString(" · "),
        color,
    )
    Spacer(Modifier.height(12.dp))
    RemoteSection(vm) { AccountFold(vm, login) }
}

/** Brand, country, sign-in and sign-out. */
@Composable
private fun AccountFold(vm: MainViewModel, login: LoginState) {
    val p = P.c
    // The brand and country shown below follow the settings.
    val s by vm.settings.collectAsStateWithLifecycle()
    val auth = vm.repo.auth
    /** The user's own tap; null: open as long as the sign-in is missing. A changed sign-in decides anew. */
    var choice by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Boolean?>(null) }
    var seen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(login) }
    LaunchedEffect(login) { if (seen != login) { seen = login; choice = null } }
    val open = choice ?: (login != LoginState.OK)
    FoldButton(stringResource(R.string.conn_account), open, list = true, value = app.plumen.api.Brands.byId(s.brandId).label) { choice = !open }
    Unfold(open) {
        Spacer(Modifier.height(8.dp))
        if (auth.account.isNotEmpty()) KeyValueLine(stringResource(R.string.account), auth.account)
        CountryPicker(vm)
        if (auth.choiceDiffers) Txt(stringResource(R.string.choice_differs, auth.brand.label, Countries.name(auth.country)), size = 12, color = p.yellow)
        else Txt(stringResource(R.string.country_change_note), size = 12, color = p.dim)
        Spacer(Modifier.height(16.dp))
        LoginSteps(vm)
        if (login != LoginState.NONE) {
            Spacer(Modifier.height(14.dp))
            PButton(stringResource(R.string.disconnect), Modifier.fillMaxWidth()) { vm.disconnect() }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun LoginSteps(vm: MainViewModel) {
    val p = P.c
    val ctx = LocalContext.current
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    Txt(stringResource(R.string.login_step1, vm.repo.auth.chosenBrand.appName), size = 14, color = p.muted)
    Spacer(Modifier.height(10.dp))
    PButton(stringResource(R.string.open_login), Modifier.fillMaxWidth(), icon = Ic.link) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vm.repo.auth.authorizeUrl()))) }
    }
    Spacer(Modifier.height(14.dp))
    Txt(stringResource(R.string.login_step2), size = 14, color = p.muted)
    Spacer(Modifier.height(10.dp))
    Field(code, { code = it }, stringResource(R.string.code_or_url), singleLine = false)
    Spacer(Modifier.height(10.dp))
    PButton(stringResource(if (refreshing) R.string.connecting else R.string.connect_button), Modifier.fillMaxWidth(), enabled = code.isNotBlank() && !refreshing) {
        vm.connect(code); code = ""
    }
    Spacer(Modifier.height(8.dp))
    Txt(stringResource(R.string.login_note, vm.repo.auth.chosenBrand.appName), size = 12, color = p.dim)
}

// ---------------- remote control (SMS + PIN) ----------------

/** The state of remote control and, below, what can be changed; [account] is the first of the folded parts. */
@Composable
private fun RemoteSection(vm: MainViewModel, account: @Composable () -> Unit) {
    val p = P.c
    val remote by vm.remote.collectAsStateWithLifecycle()
    val login by vm.loginState.collectAsStateWithLifecycle()
    var sms by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    /** The user's own tap on "Set up again"; null: as the state asks for. */
    var choice by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Boolean?>(null) }
    val request by vm.sms.collectAsStateWithLifecycle()
    val setup by vm.setup.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.updateRemoteInfo() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.leaveSetup() } }
    val fault by vm.commandFault.collectAsStateWithLifecycle(null)
    var details by remember { mutableStateOf(false) }
    // A command is only to read here: what exactly to send again is known on the vehicle page. The connection check can run again.
    val again = if (remote.canCheck) ({ choice = true; vm.checkRemoteAgain() }) else null
    fault?.let { f -> if (details) app.plumen.ui.CommandReportSheet(f, canRetry = !setup.busy, onRetry = again.takeIf { f.command == null }) { details = false } }

    val used = remote.codesToday >= CODES_PER_DAY
    val codes = stringResource(R.string.codes_today, remote.codesToday, CODES_PER_DAY)
    val broken = remote.block == RemoteBlock.REJECTED || remote.block == RemoteBlock.NONE && fault?.remoteDown == true
    // Set up and connected, only one command did not go through.
    val lastFailed = remote.block == RemoteBlock.NONE && fault != null && !broken
    val showFault = fault?.let { { details = true } }
    val sub = if (lastFailed) stringResource(R.string.cmd_last_failed) else codes
    when {
        broken -> StateCard(Ic.remote, stringResource(R.string.remote_broken), codes, p.red, if (used) p.red else p.muted, onClick = showFault)
        remote.block == RemoteBlock.NONE && remote.checked -> StateCard(Ic.remote, stringResource(R.string.remote_works), sub, p.green, if (used && !lastFailed) p.red else p.muted, onClick = showFault)
        else -> StateCard(
            Ic.remote, stringResource(R.string.set_remote),
            if (login != LoginState.OK) stringResource(R.string.remote_need_login) else remoteState(remote, false).first + " · " + sub, p.muted,
            onClick = showFault.takeIf { lastFailed },
        )
    }
    // Open only while setting up helps, not after any failed command. What is under way or asked for stays in view.
    val needed = remote.block == RemoteBlock.NOT_SET_UP || remote.block == RemoteBlock.REJECTED || remote.block == RemoteBlock.NONE && fault?.setupAtFault == true
    val open = setup.busy || (choice ?: (needed || setup.phase == SetupPhase.FAILED || request.busy || request.okAt != null || request.error != null))
    LaunchedEffect(needed) { if (needed) choice = null }
    LaunchedEffect(setup.phase) {
        if (setup.phase == SetupPhase.WORKS) {
            kotlinx.coroutines.delay(2000)
            choice = false
            kotlinx.coroutines.delay(400) // folded by then
            vm.leaveSetup()
        }
    }
    // Without a code left today nothing can be set up; the last one may be the one that just worked.
    val locked = used && !setup.busy && setup.phase != SetupPhase.WORKS
    val st by vm.settings.collectAsStateWithLifecycle()
    // Horn and lights have their own row under Settings › Vehicle.
    val missing by vm.repo.missing.collectAsStateWithLifecycle()
    val hidden = MainViewModel.hidden(st, missing) - MainViewModel.HORN_LIGHTS
    var hiddenOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(16.dp))
    SectionLabel(stringResource(R.string.more))
    Card(padding = 12.dp) {
        account()
        if (login == LoginState.OK) {
            Spacer(Modifier.height(10.dp))
            FoldButton(stringResource(if (remote.block == RemoteBlock.NOT_SET_UP) R.string.remote_setup else R.string.remote_redo), open, enabled = !setup.busy, list = true) { choice = !open }
            Unfold(open) {
                Spacer(Modifier.height(12.dp))
                Txt(stringResource(R.string.remote_step1, vm.repo.auth.brand.appName), size = 14, color = p.muted)
                Spacer(Modifier.height(10.dp))
                SmsButton(request, locked = setup.busy || locked) { choice = true; vm.requestSms() }
                Spacer(Modifier.height(14.dp))
                Txt(stringResource(R.string.remote_step2, vm.repo.auth.brand.appName), size = 14, color = p.muted)
                Spacer(Modifier.height(10.dp))
                Field(sms, { sms = it.trim() }, stringResource(R.string.sms_code), secret = true, enabled = !setup.busy && !locked)
                Spacer(Modifier.height(8.dp))
                Field(pin, { v -> pin = v.filter { it.isDigit() }.take(4) }, stringResource(R.string.app_pin), secret = true, number = true, enabled = !setup.busy && !locked)
                Spacer(Modifier.height(10.dp))
                PButton(
                    stringResource(when (setup.phase) { SetupPhase.ACTIVATING -> R.string.setup_activating; SetupPhase.CHECKING -> R.string.setup_checking; else -> R.string.activate }),
                    Modifier.fillMaxWidth(), enabled = setup.busy || !locked && sms.length >= 4 && pin.length == 4, busy = setup.busy,
                ) { choice = true; vm.activateRemote(sms, pin) { sms = ""; pin = "" } }
                SetupResult(setup, again)
                if (locked) Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.info, null, tint = p.muted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Txt(stringResource(R.string.setup_no_codes), size = 13, color = p.muted, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Txt(stringResource(R.string.remote_explain) + " " + stringResource(R.string.secrets_note), size = 12, color = p.dim)
                if (remote.block != RemoteBlock.NOT_SET_UP) {
                    Spacer(Modifier.height(14.dp))
                    var remove by remember { mutableStateOf(false) }
                    RemoveButton(stringResource(R.string.remote_reset), Modifier.fillMaxWidth(), enabled = !setup.busy) { remove = true }
                    if (remove) Sheet(stringResource(R.string.remote_reset_ask), { remove = false }) {
                        Txt(stringResource(R.string.remote_reset_text), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
                        if (locked) Txt(stringResource(R.string.remote_reset_limit), size = 14, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp))
                        Spacer(Modifier.height(16.dp))
                        RemoveButton(stringResource(R.string.remote_reset), Modifier.fillMaxWidth()) { remove = false; vm.resetRemote() }
                        Spacer(Modifier.height(8.dp))
                        PButton(stringResource(R.string.cancel), Modifier.fillMaxWidth()) { remove = false }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (login == LoginState.OK && hidden.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FoldButton(stringResource(R.string.conn_hidden), hiddenOpen, list = true, value = hidden.size.toString()) { hiddenOpen = !hiddenOpen }
            Unfold(hiddenOpen) {
                Spacer(Modifier.height(10.dp))
                Txt(stringResource(R.string.hidden_functions), size = 12, color = p.dim)
                Spacer(Modifier.height(8.dp))
                PButton(stringResource(R.string.show_hidden_functions), Modifier.fillMaxWidth()) { vm.update { it.copy(unsupported = it.unsupported - hidden, keepShown = it.keepShown + (hidden intersect missing)) } }
            }
        }
    }
}

/** Requests the SMS code: working at once, then what came of it. Again only after a minute, so no second code makes the first invalid. */
@Composable
private fun SmsButton(s: SmsUi, locked: Boolean, onClick: () -> Unit) {
    fun left() = s.okAt?.let { ((it + SMS_PAUSE_MS - android.os.SystemClock.elapsedRealtime() + 999) / 1000).toInt() } ?: 0
    var wait by remember(s.okAt) { mutableStateOf(left()) }
    LaunchedEffect(s.okAt) { while (wait > 0) { kotlinx.coroutines.delay(500); wait = left() } }
    PButton(
        if (wait > 0) stringResource(R.string.sms_again_in, "%d:%02d".format(wait / 60, wait % 60)) else stringResource(R.string.request_sms),
        Modifier.fillMaxWidth(), enabled = s.busy || wait <= 0 && !locked, busy = s.busy, onClick = onClick,
    )
    if (s.okAt != null) ResultLine(true, stringResource(R.string.sms_requested))
    s.error?.let { ResultLine(false, stringResource(R.string.sms_failed, stringResource(it))) }
}

private const val CODES_PER_DAY = app.plumen.remote.DAILY_CODES
private const val SMS_PAUSE_MS = 60_000L

/** Under "Activate": the two steps while it works, then the result. */
@Composable
private fun SetupResult(s: SetupUi, onRetry: (() -> Unit)?) {
    var details by remember { mutableStateOf(false) }
    when (s.phase) {
        SetupPhase.IDLE -> Unit
        SetupPhase.ACTIVATING, SetupPhase.CHECKING -> {
            Spacer(Modifier.height(6.dp))
            SetupStep(stringResource(R.string.setup_activating), done = s.phase == SetupPhase.CHECKING, active = s.phase == SetupPhase.ACTIVATING)
            SetupStep(stringResource(R.string.setup_checking), done = false, active = s.phase == SetupPhase.CHECKING)
        }
        SetupPhase.WORKS -> ResultLine(true, stringResource(R.string.setup_works))
        SetupPhase.FAILED -> s.error?.let { ResultLine(false, stringResource(it), s.report?.let { { details = true } }) }
    }
    s.report?.let { r -> if (details) app.plumen.ui.CommandReportSheet(r, canRetry = !s.busy, onRetry = onRetry) { details = false } }
}

@Composable
private fun SetupStep(label: String, done: Boolean, active: Boolean) {
    val p = P.c
    val color = if (done) p.green else if (active) p.active else p.dim
    Row(Modifier.padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(16.dp).then(if (done) Modifier.background(color, CircleShape) else Modifier.border(2.dp, color, CircleShape)),
            contentAlignment = Alignment.Center,
        ) { if (done) Icon(Ic.check, null, tint = p.background, modifier = Modifier.size(11.dp)) }
        Spacer(Modifier.width(10.dp))
        Txt(label, size = 13, color = color)
    }
}

/** Green with a check or red with a warning; [onDetails] adds the red button that opens what happened. */
@Composable
private fun ResultLine(ok: Boolean, text: String, onDetails: (() -> Unit)? = null) {
    val p = P.c
    val color = if (ok) p.green else p.red
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Ic.check else Ic.alert, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Txt(text, size = 13, color = color, modifier = Modifier.weight(1f))
        if (onDetails != null) {
            Spacer(Modifier.width(8.dp))
            app.plumen.ui.DetailsButton(onDetails)
        }
    }
}

// ---------------- cloud data (raw API answers) ----------------

@Composable
private fun CloudPage(vm: MainViewModel, open: (SettingsPage) -> Unit) {
    Txt(stringResource(R.string.cloud_explain), size = 13, color = P.c.muted)
    Spacer(Modifier.height(12.dp))
    RawDays(vm)
    Card(padding = 8.dp) {
        val counts = rawCounts(vm)
        RawKind.entries.forEachIndexed { i, k ->
            if (i > 0) Divider()
            ListRow(k.icon, stringResource(k.title), value = counts[k]?.toString() ?: "0") { vm.openRaw(k); open(SettingsPage.RAW) }
        }
    }
    Spacer(Modifier.height(12.dp))
    val importing by vm.refreshing.collectAsStateWithLifecycle()
    PButton(stringResource(R.string.import_history), Modifier.fillMaxWidth(), icon = Ic.download, enabled = !importing) { vm.importTrips() }
}

internal fun pretty(raw: String): String = runCatching {
    val el = app.plumen.core.AppJson.parseToJsonElement(raw)
    kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), el)
}.getOrDefault(raw).take(20000)

// ---------------- vehicle image & logo ----------------

@Composable
private fun VehiclePage(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val pictures = vehicles.firstOrNull { it.id == s.selectedVehicleId }?.pictures.orEmpty()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.saveLogo(uri) }

    SectionLabel(stringResource(R.string.vehicle_image))
    if (pictures.isEmpty()) Txt(stringResource(R.string.no_pictures), color = p.muted)
    pictures.chunked(2).forEachIndexed { row, pair ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEachIndexed { col, url ->
                val idx = row * 2 + col
                val on = idx == s.imageIndex
                AsyncImage(
                    app.plumen.ui.carPictureUrl(url), null,
                    Modifier.weight(1f).height(90.dp).clip(RoundedCornerShape(12.dp))
                        .border(1.5.dp, if (on) p.gold else p.border, RoundedCornerShape(12.dp))
                        .clickable { vm.update { it.copy(imageIndex = idx) } },
                    contentScale = ContentScale.Fit,
                )
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Txt(stringResource(R.string.pictures_note), size = 12, color = p.dim)
    Spacer(Modifier.height(16.dp))
    // Picture while plugged in: chosen separately, then the charging flap is marked once by a tap.
    SectionLabel(stringResource(R.string.charge_image))
    if (pictures.isNotEmpty()) {
        Txt(stringResource(R.string.charge_image_hint), size = 12, color = p.dim)
        Spacer(Modifier.height(8.dp))
        pictures.chunked(2).forEachIndexed { row, pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { col, url ->
                    val idx = row * 2 + col
                    val on = idx == s.chargeImageIndex
                    AsyncImage(
                        app.plumen.ui.carPictureUrl(url), null,
                        Modifier.weight(1f).height(90.dp).clip(RoundedCornerShape(12.dp))
                            .border(1.5.dp, if (on) p.gold else p.border, RoundedCornerShape(12.dp))
                            .clickable { vm.update { it.copy(chargeImageIndex = if (on) -1 else idx, chargePortX = -1f, chargePortY = -1f, chargeFlap = "") } },
                        contentScale = ContentScale.Fit,
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (s.chargeImageIndex in pictures.indices) {
            Spacer(Modifier.height(8.dp))
            Card(padding = 12.dp) {
                app.plumen.ui.FlapEditor(pictures[s.chargeImageIndex], s.chargeFlap) { f ->
                    val c = app.plumen.ui.flapCentre(app.plumen.ui.parseFlap(f))
                    vm.update { it.copy(chargeFlap = f, chargePortX = c.x, chargePortY = c.y) }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    SectionLabel(stringResource(R.string.logo))
    Card {
        if (s.logoPath.isNotEmpty()) {
            AsyncImage(File(s.logoPath.substringBefore("?")), null, Modifier.height(48.dp).fillMaxWidth(), contentScale = ContentScale.Fit)
            Spacer(Modifier.height(10.dp))
        } else {
            Txt(stringResource(R.string.logo_text_default, vm.repo.auth.brand.label), size = 13, color = p.muted)
            Spacer(Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.logo_upload), Modifier.weight(1f), icon = Ic.image) { pick.launch("image/*") }
            if (s.logoPath.isNotEmpty()) PButton(stringResource(R.string.remove), Modifier.weight(1f)) { vm.saveLogo(null) }
        }
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(R.string.logo_note), size = 12, color = p.dim)
    }
    // Horn and lights hidden because the car did not respond (or refused them): show them again.
    val missing by vm.repo.missing.collectAsStateWithLifecycle()
    val hiddenHl = MainViewModel.hidden(s, missing).intersect(MainViewModel.HORN_LIGHTS)
    if (hiddenHl.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Card(padding = 8.dp) {
            ListRow(Ic.horn, stringResource(R.string.horn_lights), value = stringResource(R.string.hidden), sub = stringResource(if (s.unsupported.none { it in hiddenHl }) R.string.horn_lights_missing else R.string.horn_lights_sub), chevron = false)
            PButton(stringResource(R.string.show_again), Modifier.fillMaxWidth().padding(bottom = 6.dp), icon = Ic.refresh) { vm.showHornAndLights() }
        }
    }
    Spacer(Modifier.height(20.dp))
    SectionLabel(stringResource(R.string.weather))
    WeatherSettings(vm, s)
}

// ---------------- prices ----------------

private enum class PriceSheet { HOME, ROAD, FUEL, NETWORKS, DRIVE }

/** The prices that count right now; each line opens its own sheet with the details. */
@Composable
private fun PricesPage(vm: MainViewModel, open: (SettingsPage) -> Unit) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val ev by vm.repo.evcc.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(s.priceMode, s.electricityPrice, s.lowPrice, s.lowFrom, s.lowTo, s.dynamicMarkup, s.country, s.evccOn, ev.price) {
        now = runCatching { vm.repo.priceNow() }.getOrNull()
    }
    val places by vm.places.collectAsStateWithLifecycle()
    val homeSet = app.plumen.domain.MyPlaces.home(places) != null
    // Which prices matter depends on the powertrain: preset from the car, changeable here.
    val status by vm.status.collectAsStateWithLifecycle()
    val reported = status?.powertrain ?: Powertrain.ELECTRIC
    val drive = s.priceDrive ?: reported
    val electric = drive != Powertrain.COMBUSTION
    val fuelled = drive != Powertrain.ELECTRIC
    val drives = listOf(Powertrain.ELECTRIC to stringResource(R.string.drive_ev), Powertrain.PLUGIN_HYBRID to stringResource(R.string.drive_phev), Powertrain.COMBUSTION to stringResource(R.string.drive_ice))
    var sheet by remember { mutableStateOf<PriceSheet?>(null) }

    Card(padding = 8.dp) {
        if (electric) {
            PriceRow(
                Ic.home, stringResource(R.string.price_at_home),
                if (s.evccOn) "evcc" else when (s.priceMode) {
                    PriceMode.FIXED -> stringResource(R.string.price_fixed)
                    PriceMode.TARIFF -> stringResource(R.string.price_tariff_sub, Fmt.n(s.lowPrice, 2), Fmt.n(s.electricityPrice, 2))
                    PriceMode.DYNAMIC -> stringResource(R.string.price_dynamic)
                }, now,
            ) { sheet = PriceSheet.HOME }
            Divider()
            PriceRow(Ic.bolt, stringResource(R.string.on_the_road), "AC " + Fmt.n(s.acPrice, 2) + " · DC " + Fmt.n(s.dcPrice, 2), s.acPrice) { sheet = PriceSheet.ROAD }
        }
        if (electric && fuelled) Divider()
        if (fuelled) PriceRow(Ic.fuel, stringResource(R.string.fuel_kind), null, s.fuelPrice) { sheet = PriceSheet.FUEL }
    }
    Txt(
        listOfNotNull("€/kWh".takeIf { electric }, "€/L".takeIf { fuelled }).joinToString(" · "), size = 12, color = p.dim,
        align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 6.dp),
    )
    Spacer(Modifier.height(12.dp))
    Card(padding = 8.dp) {
        if (electric) {
            ListRow(
                Ic.pin, stringResource(R.string.pref_networks), sub = stringResource(R.string.pref_networks_sub),
                value = if (s.preferredNetworks.isEmpty()) stringResource(R.string.off) else s.preferredNetworks.size.toString(),
            ) { sheet = PriceSheet.NETWORKS }
            Divider()
        }
        ListRow(Ic.car, stringResource(R.string.your_car), value = drives.first { it.first == drive }.second) { sheet = PriceSheet.DRIVE }
    }

    when (sheet) {
        PriceSheet.HOME -> Sheet(stringResource(R.string.price_at_home), { sheet = null }) { HomePrice(vm, s, now, homeSet) { sheet = null; open(SettingsPage.MAP) } }
        PriceSheet.ROAD -> Sheet(stringResource(R.string.on_the_road), { sheet = null }) {
            var ac by remember { mutableStateOf(Fmt.n(s.acPrice, 2)) }
            var dc by remember { mutableStateOf(Fmt.n(s.dcPrice, 2)) }
            Field(ac, { v -> ac = v; num(v)?.let { d -> vm.update { it.copy(acPrice = d) } } }, stringResource(R.string.price_ac_road), number = true)
            Spacer(Modifier.height(10.dp))
            Field(dc, { v -> dc = v; num(v)?.let { d -> vm.update { it.copy(dcPrice = d) } } }, stringResource(R.string.price_dc), number = true)
            SheetNote(stringResource(if (homeSet) R.string.price_road_note else R.string.price_road_no_home))
        }
        PriceSheet.FUEL -> Sheet(stringResource(R.string.fuel_kind), { sheet = null }) {
            var fuel by remember { mutableStateOf(Fmt.n(s.fuelPrice, 2)) }
            Field(fuel, { v -> fuel = v; num(v)?.let { d -> vm.update { it.copy(fuelPrice = d) } } }, stringResource(R.string.price_fuel), number = true)
            SheetNote(stringResource(R.string.prices_note))
        }
        PriceSheet.NETWORKS -> Sheet(stringResource(R.string.pref_networks), { sheet = null }) {
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                app.plumen.car.Chargers.NETWORKS.forEach { n ->
                    val on = n in s.preferredNetworks
                    Chip(n, on) { vm.update { it.copy(preferredNetworks = if (on) it.preferredNetworks - n else it.preferredNetworks + n) } }
                }
            }
        }
        PriceSheet.DRIVE -> Sheet(stringResource(R.string.your_car), { sheet = null }) {
            Segmented(drives, drive) { v -> vm.update { it.copy(priceDrive = v.takeIf { d -> d != reported }) } }
        }
        null -> Unit
    }
}

/** One price to read at a glance; its unit stands once below the card. */
@Composable
private fun PriceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String?, price: Double?, onClick: () -> Unit) {
    val p = P.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 16)
            if (sub != null) Txt(sub, size = 13, color = p.dim)
        }
        Spacer(Modifier.width(8.dp))
        Txt(Fmt.n(price, 2), size = 20, weight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.width(6.dp))
        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp))
    }
}

/** The electricity price at home: typed in, by time of day, from the exchange or from evcc. */
@Composable
private fun HomePrice(vm: MainViewModel, s: app.plumen.data.AppSettings, now: Double?, homeSet: Boolean, setHome: () -> Unit) {
    val p = P.c
    var el by remember { mutableStateOf(Fmt.n(s.electricityPrice, 2)) }
    var low by remember { mutableStateOf(Fmt.n(s.lowPrice, 2)) }
    var markup by remember { mutableStateOf(Fmt.n(s.dynamicMarkup, 2)) }
    fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
    var picking by remember { mutableStateOf<Triple<String, Int, (Int) -> Unit>?>(null) }
    picking?.let { (title, start, set) ->
        app.plumen.ui.TimeWheelDialog(title, start / 60, start % 60, onDismiss = { picking = null }) { h, m, _ -> picking = null; set(h * 60 + m) }
    }
    val fromTitle = stringResource(R.string.low_from_title)
    val toTitle = stringResource(R.string.low_to_title)

    // Source: manual prices or evcc (home Wi-Fi only; manual prices stay as the fallback)
    Segmented(listOf(false to stringResource(R.string.source_manual), true to "evcc"), s.evccOn) { v -> vm.update { it.copy(evccOn = v) } }
    Spacer(Modifier.height(10.dp))
    if (s.evccOn) EvccCard(vm, s) else {
        Segmented(
            listOf(PriceMode.FIXED to stringResource(R.string.price_fixed), PriceMode.TARIFF to stringResource(R.string.price_tariff), PriceMode.DYNAMIC to stringResource(R.string.price_dynamic)),
            s.priceMode,
        ) { v -> vm.update { it.copy(priceMode = v) } }
        Spacer(Modifier.height(14.dp))
        when (s.priceMode) {
            PriceMode.FIXED ->
                Field(el, { v -> el = v; num(v)?.let { d -> vm.update { it.copy(electricityPrice = d) } } }, stringResource(R.string.price_electricity), number = true)
            PriceMode.TARIFF -> {
                Field(el, { v -> el = v; num(v)?.let { d -> vm.update { it.copy(electricityPrice = d) } } }, stringResource(R.string.price_high), number = true)
                Spacer(Modifier.height(10.dp))
                Field(low, { v -> low = v; num(v)?.let { d -> vm.update { it.copy(lowPrice = d) } } }, stringResource(R.string.price_low), number = true)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PButton(stringResource(R.string.low_from, hm(s.lowFrom)), Modifier.weight(1f), icon = Ic.clock) { picking = Triple(fromTitle, s.lowFrom) { m: Int -> vm.update { it.copy(lowFrom = m) } } }
                    PButton(stringResource(R.string.low_to, hm(s.lowTo)), Modifier.weight(1f), icon = Ic.clock) { picking = Triple(toTitle, s.lowTo) { m: Int -> vm.update { it.copy(lowTo = m) } } }
                }
            }
            PriceMode.DYNAMIC -> {
                Field(markup, { v -> markup = v; num(v)?.let { d -> vm.update { it.copy(dynamicMarkup = d) } } }, stringResource(R.string.price_markup), number = true)
                if (s.country !in setOf("de", "at")) {
                    Txt(stringResource(R.string.price_dynamic_country), size = 12, color = p.yellow, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(R.string.price_now), size = 14, color = p.muted, modifier = Modifier.weight(1f))
            Txt(now?.let { Fmt.n(it * 100, 1) + " ct/kWh" } ?: "–", size = 14, weight = FontWeight.Medium)
        }
    }
    // One note: what is special about the source, otherwise where the price counts.
    if (s.evccOn) SheetNote(stringResource(R.string.evcc_hint))
    else if (s.priceMode == PriceMode.DYNAMIC) SheetNote(stringResource(R.string.price_dynamic_note))
    else if (homeSet) SheetNote(stringResource(R.string.price_home_note))
    // Home price and evcc count only at Home; without Home they count everywhere.
    if (!homeSet) {
        Spacer(Modifier.height(12.dp))
        SheetCard { row { ListRow(Ic.home, stringResource(R.string.price_set_home)) { setHome() } } }
    }
}

// ---------------- advanced ----------------

private enum class AdvSheet { KWH, BATTERY, MERGE }

/** Everything that hardly anyone changes: energy values, cloud data, help. */
@Composable
private fun AdvancedPage(vm: MainViewModel, open: (SettingsPage) -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val busy by vm.refreshing.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<AdvSheet?>(null) }
    val measured by vm.repo.usable.collectAsStateWithLifecycle()
    val usable = measured.takeIf { !s.demo }

    SectionLabel(stringResource(R.string.energy))
    Card(padding = 8.dp) {
        ListRow(Ic.bolt, stringResource(R.string.kwh_correction), value = stringResource(when (s.kwhCorrection) {
            KwhCorrection.AUTOMATIC -> R.string.automatic; KwhCorrection.ON -> R.string.on; KwhCorrection.OFF -> R.string.off
        })) { sheet = AdvSheet.KWH }
        Divider()
        ListRow(Ic.battery, stringResource(R.string.battery_size), value = Fmt.kwh(s.batteryKwh.takeIf { it > 0 } ?: usable?.kwh ?: status?.energyCapacityKwh)) { sheet = AdvSheet.BATTERY }
        Divider()
        ListRow(Ic.trips, stringResource(R.string.merge_trips), value = if (s.mergePauseMinutes == 0) stringResource(R.string.off) else s.mergePauseMinutes.toString()) { sheet = AdvSheet.MERGE }
    }
    Spacer(Modifier.height(14.dp))
    SectionLabel(stringResource(R.string.adv_data))
    Card(padding = 8.dp) {
        ListRow(Ic.cloud, stringResource(R.string.set_cloud)) { open(SettingsPage.CLOUD) }
        // Only while there is something it can remove.
        val trips by vm.trips.collectAsStateWithLifecycle()
        val doubles = remember(trips) { app.plumen.domain.TripCleanup.plan(trips).delete.size }
        if (doubles > 0) {
            Divider()
            ListRow(Ic.layers, stringResource(R.string.dup_title), value = doubles.toString()) { if (!busy) vm.startCleanup() }
        }
        if (s.evccOn && s.evccImport && s.evccUrl.isNotBlank() && !s.demo) {
            Divider()
            ListRow(Ic.plug, stringResource(R.string.match_title), sub = stringResource(R.string.match_sub)) { vm.startMatch() }
        }
        // Only with a measured size and trips it changes.
        val energy by vm.tripEnergy.collectAsStateWithLifecycle()
        val again = remember(trips, energy, status) { app.plumen.domain.TripRecalc.plan(trips, energy, vm.repo.nominalKwh) }
        if (again != null) {
            Divider()
            ListRow(Ic.trips, stringResource(R.string.recalc_title), sub = stringResource(R.string.recalc_sub, Fmt.kwh(again.usableKwh))) { vm.startRecalc() }
        }
    }
    val recalculated by vm.recalculated.collectAsStateWithLifecycle()
    recalculated?.let { ResultLine(true, if (it == 1) stringResource(R.string.recalc_done_one) else stringResource(R.string.recalc_done, it)) }
    val recalc by vm.recalc.collectAsStateWithLifecycle()
    recalc?.let { RecalcSheet(it, vm) }
    val matched by vm.matched.collectAsStateWithLifecycle()
    matched?.let { ResultLine(true, if (it == 1) stringResource(R.string.match_done_one) else stringResource(R.string.match_done, it)) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.leaveMatch(); vm.leaveRecalc() } }
    val match by vm.match.collectAsStateWithLifecycle()
    match?.let { MatchSheet(it, vm) }
    val cleanup by vm.cleanup.collectAsStateWithLifecycle()
    cleanup?.let { CleanupSheet(it, vm) }
    Spacer(Modifier.height(14.dp))
    SectionLabel(stringResource(R.string.adv_help))
    Card(padding = 8.dp) {
        val log by app.plumen.core.AppLog.version.collectAsStateWithLifecycle()
        var crashed by remember { mutableStateOf(false) }
        LaunchedEffect(log) {
            crashed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.plumen.core.AppLog.read().any { it.event == app.plumen.core.LogEvent.CRASH } }
        }
        if (crashed) {
            ListRow(Ic.bug, stringResource(R.string.last_crash), sub = stringResource(R.string.last_crash_sub)) { vm.appLog.value = app.plumen.core.LogLevel.ERROR }
            Divider()
        }
        ToggleRow(stringResource(R.string.demo_mode), stringResource(R.string.demo_mode_sub), s.demo) { vm.setDemo(it) }
    }

    when (sheet) {
        AdvSheet.KWH -> Sheet(stringResource(R.string.kwh_correction), { sheet = null }) {
            Segmented(
                listOf(KwhCorrection.AUTOMATIC to stringResource(R.string.automatic), KwhCorrection.ON to stringResource(R.string.on), KwhCorrection.OFF to stringResource(R.string.off)),
                s.kwhCorrection,
            ) { v -> vm.update { it.copy(kwhCorrection = v) } }
            SheetNote(stringResource(R.string.kwh_correction_note))
        }
        AdvSheet.BATTERY -> Sheet(stringResource(R.string.battery_size), { sheet = null }) {
            var kwh by remember { mutableStateOf(if (s.batteryKwh > 0) Fmt.n(s.batteryKwh, 1) else "") }
            Field(kwh, { v -> kwh = v; vm.update { it.copy(batteryKwh = num(v) ?: 0.0) } }, stringResource(R.string.battery_size_field), number = true)
            SheetNote(stringResource(R.string.battery_size_note, Fmt.kwh(status?.energyCapacityKwh)))
            usable?.let { SheetNote(stringResource(R.string.battery_usable_note, Fmt.kwh(it.kwh))) }
        }
        AdvSheet.MERGE -> Sheet(stringResource(R.string.merge_trips), { sheet = null }) {
            Segmented(listOf(0 to stringResource(R.string.off), 5 to "5", 15 to "15", 30 to "30", 45 to "45"), s.mergePauseMinutes, fit = true) { v -> vm.update { it.copy(mergePauseMinutes = v) } }
            SheetNote(stringResource(R.string.merge_trips_note))
        }
        null -> Unit
    }
}

@Composable
private fun SheetNote(text: String) = Txt(text, size = 12, color = P.c.dim, modifier = Modifier.padding(start = 4.dp, top = 10.dp, end = 4.dp))

// ---------------- notifications ----------------

@Composable
private fun NotificationsPage(vm: MainViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    Card(padding = 8.dp) {
        ToggleRow(stringResource(R.string.live_charging), stringResource(R.string.live_charging_sub), s.liveCharging) { v -> vm.update { it.copy(liveCharging = v) } }
        Divider()
        ToggleRow(stringResource(R.string.notify_charging), stringResource(R.string.notify_charging_sub), s.notifyCharging) { v -> vm.update { it.copy(notifyCharging = v) } }
        Divider()
        ToggleRow(stringResource(R.string.notify_alerts), stringResource(R.string.notify_alerts_sub), s.notifyAlerts) { v -> vm.update { it.copy(notifyAlerts = v) } }
        Divider()
        ToggleRow(stringResource(R.string.auto_wake), stringResource(R.string.auto_wake_sub), s.autoWake) { v -> vm.update { it.copy(autoWake = v) } }
    }
    Spacer(Modifier.height(14.dp))
    SectionLabel(stringResource(R.string.reminders))
    Card(padding = 8.dp) {
        ToggleRow(stringResource(R.string.rem_low), stringResource(R.string.rem_low_sub, s.remindLowPct, s.remindLowHour), s.remindLow) { v -> vm.update { it.copy(remindLow = v) } }
        if (s.remindLow) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                StepSlider(stringResource(R.string.rem_low_limit), s.remindLowPct, remember { (10..50 step 5).toList() }, { "$it %" }) { v -> vm.update { it.copy(remindLowPct = v) } }
                StepSlider(stringResource(R.string.rem_low_from), s.remindLowHour, remember { (16..23).toList() }, { "$it:00" }) { v -> vm.update { it.copy(remindLowHour = v) } }
            }
            ToggleRow(stringResource(R.string.rem_low_home), stringResource(R.string.rem_low_home_sub), s.remindLowHome) { v -> vm.update { it.copy(remindLowHome = v) } }
        }
        Divider()
        ToggleRow(stringResource(R.string.rem_limit), stringResource(R.string.rem_limit_sub), s.remindLimit) { v -> vm.update { it.copy(remindLimit = v) } }
        Divider()
        ToggleRow(stringResource(R.string.rem_interrupted), stringResource(R.string.rem_interrupted_sub), s.remindInterrupted) { v -> vm.update { it.copy(remindInterrupted = v) } }
        Divider()
        ToggleRow(stringResource(R.string.rem_unlocked), stringResource(R.string.rem_unlocked_sub), s.remindUnlocked) { v -> vm.update { it.copy(remindUnlocked = v) } }
        Divider()
        ToggleRow(stringResource(R.string.notify_service), stringResource(R.string.notify_service_sub), s.notifyService) { v -> vm.update { it.copy(notifyService = v) } }
        Divider()
        ToggleRow(stringResource(R.string.rem_frost), stringResource(R.string.rem_frost_sub), s.remindFrost) { v -> vm.update { it.copy(remindFrost = v) } }
    }
    Spacer(Modifier.height(14.dp))
    fun readExempt() = ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    var exempt by remember { mutableStateOf(readExempt()) }
    // Changed in the Android settings: right again as soon as the app is back in front.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { exempt = readExempt() }
    Card(padding = 8.dp) {
        ListRow(
            Ic.battery, stringResource(R.string.battery_optimisation),
            sub = stringResource(if (exempt) R.string.battery_opt_off else R.string.battery_opt_on),
            subColor = if (exempt) P.c.green else P.c.red,
        ) {
            runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }
}

// ---------------- Android Auto ----------------

@Composable
private fun AndroidAutoPage(vm: MainViewModel, open: (SettingsPage) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val navApps = remember { app.plumen.car.NavApps.installed(ctx) }
    Card(padding = 8.dp) {
        ToggleRow(stringResource(R.string.aa_remote_on), stringResource(R.string.aa_remote_on_sub), s.aaRemote) { v -> vm.update { it.copy(aaRemote = v) } }
        if (s.aaRemote) {
            Divider()
            ToggleRow(stringResource(R.string.aa_confirm), stringResource(R.string.aa_confirm_sub), s.aaConfirm) { v -> vm.update { it.copy(aaConfirm = v) } }
        }
    }
    Spacer(Modifier.height(16.dp))
    SectionLabel(stringResource(R.string.aa_chargers_section))
    Card {
        StepSlider(stringResource(R.string.aa_radius), s.aaRadiusKm, remember { listOf(10, 25, 50) }, { "$it km" }) { v -> vm.update { it.copy(aaRadiusKm = v) } }
        Spacer(Modifier.height(12.dp))
        val all = stringResource(R.string.aa_all)
        StepSlider(stringResource(R.string.aa_min_kw), s.aaMinKw, remember { listOf(0, 11, 22, 50, 100, 150) }, { if (it == 0) all else "$it kW" }) { v -> vm.update { it.copy(aaMinKw = v) } }
        Spacer(Modifier.height(12.dp))
        StepSlider(stringResource(R.string.aa_count), s.aaCount, remember { listOf(3, 6, 10, 15) }, { "$it" }) { v -> vm.update { it.copy(aaCount = v) } }
    }
    Spacer(Modifier.height(12.dp))
    SectionLabel(stringResource(R.string.aa_plug))
    Segmented(
        listOf(PlugFilter.ANY to stringResource(R.string.aa_plug_any), PlugFilter.CCS to "CCS", PlugFilter.TYPE2 to stringResource(R.string.plug_type2)),
        s.aaPlug,
    ) { v -> vm.update { it.copy(aaPlug = v) } }
    Txt(stringResource(R.string.aa_chargers_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
    Spacer(Modifier.height(12.dp))
    Card(padding = 8.dp) {
        ListRow(
            Ic.plug, stringResource(R.string.pref_networks),
            value = if (s.preferredNetworks.isEmpty()) stringResource(R.string.off) else s.preferredNetworks.size.toString(),
        ) { open(SettingsPage.PRICES) }
    }
    Spacer(Modifier.height(16.dp))
    SectionLabel(stringResource(R.string.nav_app))
    Card {
        app.plumen.ui.ChipFlow {
            Chip(stringResource(R.string.nav_app_default), s.navApp.isEmpty()) { vm.update { it.copy(navApp = "") } }
            navApps.forEach { (pkg, label) -> Chip(label, s.navApp == pkg) { vm.update { it.copy(navApp = pkg) } } }
        }
    }
    Txt(stringResource(R.string.nav_app_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
    Spacer(Modifier.height(16.dp))
    SectionLabel(stringResource(R.string.aa_setup_title))
    Card {
        Txt(stringResource(R.string.aa_setup_text), size = 13, color = p.muted)
    }
}

// ---------------- security ----------------

@Composable
private fun SecurityPage(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val on = s.lockMode != LockMode.OFF
    Card(padding = 8.dp) {
        ToggleRow(stringResource(R.string.lock_title), stringResource(R.string.lock_title_sub), on) { v ->
            val a = ctx as? androidx.fragment.app.FragmentActivity
            if (v) vm.update { it.copy(lockMode = LockMode.COMMANDS) }
            else if (a != null) AppLock.prompt(a, a.getString(R.string.lock_off_title), a.getString(R.string.lock_sub)) { vm.update { it.copy(lockMode = LockMode.OFF) } }
        }
        if (on) {
            Spacer(Modifier.height(6.dp))
            Segmented(
                listOf(LockMode.OPEN to stringResource(R.string.lock_on_open), LockMode.COMMANDS to stringResource(R.string.lock_on_commands), LockMode.BOTH to stringResource(R.string.lock_both)),
                s.lockMode,
            ) { v -> vm.update { it.copy(lockMode = v) } }
            Txt(stringResource(when (s.lockMode) { LockMode.OPEN -> R.string.lock_on_open_sub; LockMode.BOTH -> R.string.lock_both_sub; else -> R.string.lock_on_commands_sub }),
                size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
            val ctxM = LocalContext.current
            Column(Modifier.padding(horizontal = 4.dp)) {
                StepSlider(stringResource(R.string.lock_grace), s.lockGraceMin, remember { listOf(1, 2, 5, 10, 15, 30) }, { ctxM.getString(R.string.minutes_n, it) }) { v -> vm.update { it.copy(lockGraceMin = v) } }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Txt(stringResource(R.string.lock_note), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp))
}

// ---------------- backup ----------------

@Composable
private fun BackupPage(vm: MainViewModel) {
    val p = P.c
    val b by vm.backupUi.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadBackupUi() }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) vm.backupTo(uri) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.pickRestore(uri) }
    val ctx = LocalContext.current
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBackupFolder(uri, uri.lastPathSegment?.substringAfterLast(':')?.ifEmpty { null } ?: uri.lastPathSegment)
    }
    Card(padding = 8.dp) {
        ListRow(Ic.archive, stringResource(R.string.backup_last), sub = if (b.last > 0) Fmt.dateTime(b.last) else stringResource(R.string.backup_never), chevron = false)
    }
    Spacer(Modifier.height(12.dp))
    PButton(stringResource(R.string.backup_create), Modifier.fillMaxWidth(), icon = Ic.upload, selected = true, busy = b.busy) { create.launch(vm.backupFileName()) }
    Spacer(Modifier.height(8.dp))
    PButton(stringResource(R.string.backup_restore), Modifier.fillMaxWidth(), icon = Ic.download, enabled = !b.busy) { open.launch(arrayOf("*/*")) }
    Spacer(Modifier.height(14.dp))
    Card(padding = 8.dp) {
        ToggleRow(stringResource(R.string.backup_auto), stringResource(R.string.backup_auto_sub), b.auto) { v ->
            if (v && b.folderName == null) folder.launch(null) else vm.setBackupAuto(v)
        }
        Divider()
        ListRow(Ic.archive, stringResource(R.string.backup_folder), value = b.folderName ?: stringResource(R.string.choose)) { folder.launch(null) }
    }
    Spacer(Modifier.height(10.dp))
    Txt(stringResource(R.string.backup_note), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp))

    b.pending?.let { (_, info) ->
        Sheet(stringResource(R.string.backup_restore), { vm.cancelRestore() }) {
            SheetCard {
                row { SheetLine(stringResource(R.string.backup_created), Fmt.dateTime(info.created), icon = Ic.calendar) }
                row { SheetLine(stringResource(R.string.tab_trips), info.trips.toString(), icon = Ic.trips) }
                row { SheetLine(stringResource(R.string.charges), info.charges.toString(), icon = Ic.bolt) }
                row { SheetLine(stringResource(R.string.version), info.appVersion, icon = Ic.app) }
            }
            Spacer(Modifier.height(12.dp))
            PButton(stringResource(R.string.backup_merge), Modifier.fillMaxWidth(), selected = true) { vm.restore(replace = false) }
            Spacer(Modifier.height(8.dp))
            PButton(stringResource(R.string.backup_replace), Modifier.fillMaxWidth()) { vm.restore(replace = true) }
            Txt(stringResource(R.string.backup_replace_note), size = 12, color = p.dim, modifier = Modifier.padding(4.dp))
        }
    }
}

// ---------------- app settings: language + design ----------------

@Composable
private fun AppPage(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    SectionLabel(stringResource(R.string.language))
    Segmented(
        listOf(Language.SYSTEM to stringResource(R.string.system), Language.ENGLISH to "English", Language.GERMAN to "Deutsch", Language.FRENCH to "Français"),
        s.language,
    ) { v -> vm.update { it.copy(language = v) }; MainActivity.applyLanguage(v) }
    Spacer(Modifier.height(16.dp))
    SectionLabel(stringResource(R.string.design))
    Segmented(
        listOf(ThemeMode.SYSTEM to stringResource(R.string.system), ThemeMode.DARK to stringResource(R.string.dark), ThemeMode.LIGHT to stringResource(R.string.light)),
        s.theme,
    ) { v -> vm.update { it.copy(theme = v) } }
    Spacer(Modifier.height(16.dp))
    // Runs the setup assistant again; sign-in, trips and charges stay as they are.
    Card(padding = 8.dp) { ListRow(Ic.refresh, stringResource(R.string.run_setup_again)) { vm.update { it.copy(setupDone = false) } } }
}

@Composable
private fun SupportSheet(onDismiss: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    Sheet(stringResource(R.string.support), onDismiss) {
        Icon(Ic.heart, null, tint = p.gold, modifier = Modifier.size(36.dp).align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(R.string.support_text), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(14.dp))
        PButton(stringResource(R.string.support_button), Modifier.fillMaxWidth(), icon = Ic.heart, selected = true) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(BuildConfig.DONATE_URL))) }
        }
    }
}

// ---------------- updates ----------------

@Composable
private fun UpdatesPage(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val u by vm.updateUi.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (u.release == null && !u.upToDate) vm.checkUpdate() }

    Card(padding = 8.dp) {
        ListRow(null, stringResource(R.string.version), value = BuildConfig.VERSION_NAME, chevron = false)
        Divider()
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(R.string.channel), size = 15, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(R.string.stable), !s.betaUpdates) { vm.update { it.copy(betaUpdates = false) } }
                Chip(stringResource(R.string.beta), s.betaUpdates) { vm.update { it.copy(betaUpdates = true) } }
            }
        }
        Divider()
        ToggleRow(stringResource(R.string.check_automatically), stringResource(R.string.check_automatically_sub), s.autoUpdate) { vm.setAutoUpdate(it) }
        Divider()
        ListRow(null, stringResource(R.string.last_check), value = u.lastCheck?.let { Fmt.dateTime(it) } ?: "–", chevron = false)
    }

    u.release?.let { r ->
        Spacer(Modifier.height(14.dp))
        Card(Modifier.border(1.5.dp, p.gold, RoundedCornerShape(18.dp))) {
            Txt(stringResource(R.string.update_available).uppercase(), size = 11, color = p.gold, weight = FontWeight.SemiBold, letter = 1f)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Txt(stringResource(R.string.version_n, r.version), size = 20, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Txt(listOfNotNull(Fmt.n(r.sizeBytes / 1_048_576.0) + " MB", r.publishedAt?.let { Fmt.date(app.plumen.domain.Stats.date(it)) }).joinToString(" · "), size = 13, color = p.muted)
            }
            if (r.prerelease) Txt(stringResource(R.string.beta), size = 12, color = p.gold)
            if (r.notes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Txt(r.notes.take(1200), size = 13, color = p.muted)
            }
            Spacer(Modifier.height(12.dp))
            val prog = u.progress
            PButton(stringResource(if (prog != null) R.string.downloading else R.string.download_install), Modifier.fillMaxWidth(), icon = Ic.download, enabled = prog == null) { vm.installUpdate() }
            if (prog != null) {
                Spacer(Modifier.height(10.dp))
                app.plumen.ui.LevelBar(prog, p.blue)
                Txt(stringResource(R.string.downloading_pct, (prog * 100).toInt()), size = 12, color = p.dim, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
    if (u.upToDate) {
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(R.string.up_to_date), size = 13, color = p.green, modifier = Modifier.padding(horizontal = 4.dp))
    }

    Spacer(Modifier.height(14.dp))
    PButton(stringResource(if (u.checking) R.string.checking else R.string.check_updates), Modifier.fillMaxWidth(), icon = Ic.refresh, busy = u.checking) { vm.checkUpdate(manual = true) }

    Spacer(Modifier.height(10.dp))
    Txt(stringResource(R.string.update_note), size = 12, color = p.dim, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun AboutPage(vm: MainViewModel) {
    val p = P.c
    Card {
        Icon(painterResource(R.drawable.logo_mark), null, tint = p.text, modifier = Modifier.size(96.dp).align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(12.dp))
        Txt(stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME, size = 16, weight = FontWeight.SemiBold)
        Txt(stringResource(R.string.about_author), size = 13, color = P.c.text)
        Spacer(Modifier.height(6.dp))
        Txt(stringResource(R.string.unofficial), size = 13, color = p.muted)
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(R.string.about_license), size = 13, color = p.muted)
    }
    Spacer(Modifier.height(20.dp))
    SectionLabel(stringResource(R.string.set_updates))
    UpdatesPage(vm)
    Spacer(Modifier.height(20.dp))
    SectionLabel(stringResource(R.string.set_support))
    val ctxR = LocalContext.current
    var legal by remember { mutableStateOf(false) }
    // The report lists the car's contract services (which remote functions it has); read them once here.
    LaunchedEffect(Unit) { if (!vm.repo.demo) vm.repo.rightsIfStale() }
    Card(padding = 8.dp) {
        ListRow(Ic.bug, stringResource(R.string.report_problem), sub = stringResource(R.string.report_problem_sub)) {
            val text = vm.problemReport()
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "P.Lumen " + BuildConfig.VERSION_NAME + " – problem report")
                .putExtra(Intent.EXTRA_TEXT, text)
            runCatching { ctxR.startActivity(Intent.createChooser(send, ctxR.getString(R.string.report_problem))) }
        }
        Divider()
        ListRow(Ic.doc, stringResource(R.string.terms_title)) { legal = true }
    }
    if (legal) LegalSheet { legal = false }
}

private fun num(v: String): Double? = v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }

/** evcc as the price source: address, status, current price, import of home charges, connection test. */
@Composable
private fun EvccCard(vm: MainViewModel, s: app.plumen.data.AppSettings) {
    val p = P.c
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ev by vm.repo.evcc.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf(s.evccUrl) }
    var testing by remember { mutableStateOf(false) }
    fun test() {
        vm.update { it.copy(evccUrl = vm.repo.normaliseEvcc(url)) }
        url = vm.repo.normaliseEvcc(url)
        scope.launch {
            testing = true
            kotlinx.coroutines.delay(150) // let the new address be saved first
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.refreshEvcc() }
            testing = false
        }
    }
    LaunchedEffect(Unit) { if (s.evccUrl.isNotBlank()) test() }
    Card {
        Field(url, { url = it }, stringResource(R.string.evcc_address))
        Spacer(Modifier.height(6.dp))
        SheetCard {
            row {
                SheetLine(
                    stringResource(R.string.state),
                    when {
                        testing -> stringResource(R.string.updating)
                        ev.ok -> stringResource(R.string.evcc_connected, Fmt.time(ev.tried))
                        ev.tried > 0 -> stringResource(R.string.evcc_unreachable)
                        else -> "–"
                    },
                    valueColor = if (ev.ok) p.green else p.muted, icon = Ic.wifi,
                )
            }
            row { SheetLine(stringResource(R.string.price_now), ev.price?.let { Fmt.n(it * 100, 1) + " ct/kWh" } ?: "–", icon = Ic.bolt) }
            if (ev.price != null && !ev.ok) row { SheetLine(stringResource(R.string.evcc_last_price), Fmt.dateTime(ev.at), icon = Ic.clock) }
            row { ToggleRow(stringResource(R.string.evcc_import), stringResource(R.string.evcc_import_sub), s.evccImport) { v -> vm.update { it.copy(evccImport = v) } } }
        }
        Spacer(Modifier.height(10.dp))
        PButton(stringResource(R.string.evcc_test), Modifier.fillMaxWidth(), busy = testing) { test() }
    }
}
