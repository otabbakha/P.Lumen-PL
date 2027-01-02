package app.plumen.ui.screens

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import app.plumen.ui.ValueWheel
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.AppLock
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.StepSlider
import app.plumen.data.LockMode
import app.plumen.data.PlugFilter

/** [parent]: the page that going back leads to (null = the menu). */
enum class SettingsPage(val title: Int, val parent: SettingsPage? = null) {
    // Named after what they held first: an update installed while one was open restores it by name.
    CONNECTION(R.string.set_connection), VEHICLE(R.string.set_vehicle), PRICES(R.string.set_prices),
    MAP(R.string.set_map), ANDROID_AUTO(R.string.set_android_auto),
    NOTIFICATIONS(R.string.set_notifications), APP(R.string.set_app), SECURITY(R.string.set_security_backup), ABOUT(R.string.set_about),
    ADVANCED(R.string.set_advanced),
    UPDATES(R.string.set_updates, ABOUT),
    CLOUD(R.string.set_cloud, ADVANCED),
    DATA(R.string.data_title, SECURITY),
    /** The stored answers of one kind; its title is the kind (see [MainViewModel.rawKind]). */
    RAW(R.string.set_cloud, CLOUD),

    // Pages of older versions.
    REMOTE(R.string.set_remote), WEATHER(R.string.weather), BATTERY(R.string.set_advanced),
    BACKUP(R.string.set_backup), PLACES(R.string.set_places), CLOUD_TRIPS(R.string.tab_trips);

    /** The page that has the content of an old one now, otherwise the page itself. */
    val current: SettingsPage get() = when (this) {
        REMOTE -> CONNECTION; WEATHER -> APP; BATTERY -> ADVANCED
        BACKUP -> SECURITY; PLACES -> MAP; CLOUD_TRIPS -> CLOUD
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
    // The heart of the support card beats once per visit of the settings, not again after each sub-page.
    var beaten by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) beaten = false }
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
                SettingsMenu(vm, active, navigate, beaten, { beaten = true })
                BottomBarSpace()
            }
        }
        if (current != null) {
            val corner = (k * 4f).coerceAtMost(1f) * 28f
            val playTest by vm.playTest.collectAsStateWithLifecycle()
            var joining by remember { mutableStateOf(false) }
            val veiled = current == SettingsPage.ANDROID_AUTO && playTest != null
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
                    .then(if (veiled) Modifier else Modifier.verticalScroll(scrolls.getOrPut(current) { androidx.compose.foundation.ScrollState(0) }).padding(horizontal = 8.dp)),
            ) {
                if (veiled) {
                    PageHead(vm, current, Modifier.padding(horizontal = 8.dp), navigate)
                    PlayTestVeil(Modifier.weight(1f), { joining = true }) { AndroidAutoPage(vm) { } }
                } else PageContent(vm, current, navigate)
            }
            playTest?.takeIf { joining }?.let { PlayTestSheet(vm, it) { joining = false } }
        }
    }
}

@Composable
private fun PageHead(vm: MainViewModel, current: SettingsPage, modifier: Modifier = Modifier, navigate: (SettingsPage?) -> Unit) {
    val p = P.c
    Row(modifier.padding(top = 18.dp, bottom = 14.dp).clickable { navigate(current.parent) }, verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.back, stringResource(R.string.back), tint = p.muted, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        val kind by vm.rawKind.collectAsStateWithLifecycle()
        Txt(stringResource(if (current == SettingsPage.RAW) kind.title else current.title), size = 22, weight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun PageContent(vm: MainViewModel, current: SettingsPage, navigate: (SettingsPage?) -> Unit) {
    PageHead(vm, current, navigate = navigate)
    when (current) {
        SettingsPage.CONNECTION -> ConnectionPage(vm)
        SettingsPage.VEHICLE -> VehiclePage(vm)
        SettingsPage.PRICES -> PricesPage(vm) { navigate(it) }
        SettingsPage.NOTIFICATIONS -> NotificationsPage(vm)
        SettingsPage.MAP -> NavigationPage(vm)
        SettingsPage.ANDROID_AUTO -> AndroidAutoPage(vm) { navigate(it) }
        SettingsPage.APP -> DisplayPage(vm)
        SettingsPage.SECURITY -> SecurityAndData(vm) { navigate(it) }
        SettingsPage.ABOUT -> HelpPage(vm) { navigate(it) }
        SettingsPage.UPDATES -> UpdatesPage(vm)
        SettingsPage.ADVANCED -> AdvancedPage(vm) { navigate(it) }
        SettingsPage.CLOUD -> CloudPage(vm) { navigate(it) }
        SettingsPage.RAW -> RawPage(vm)
        SettingsPage.DATA -> SavedDataPage(vm)
        else -> Unit // never shown, see SettingsPage.current
    }
    BottomBarSpace()
}

/** One part of a page: its name, then the card (or cards) of [content], and the space to the next part. */
@Composable
private fun Part(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Column {
    SectionLabel(title)
    content()
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun SettingsMenu(vm: MainViewModel, active: Boolean, navigate: (SettingsPage) -> Unit, beaten: Boolean, onBeat: () -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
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
    Part(stringResource(R.string.set_group_car)) {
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
            val electric = shownDrive(vm) != Powertrain.COMBUSTION
            ListRow(
                Ic.bolt, stringResource(R.string.set_prices), sub = stringResource(if (electric) R.string.set_prices_sub else R.string.fuel_kind),
                value = if (!electric) Fmt.price(s.fuelPrice) else if (s.evccOn) {
                    // evcc is the price source: show it with its current price
                    "evcc" + (ev.price?.let { " · " + Fmt.cents(it) } ?: "")
                } else when (s.priceMode) {
                    PriceMode.FIXED -> Fmt.price(s.electricityPrice)
                    PriceMode.TARIFF -> stringResource(R.string.price_tariff)
                    PriceMode.DYNAMIC -> stringResource(R.string.price_dynamic)
                },
            ) { navigate(SettingsPage.PRICES) }
        }
    }
    Part(stringResource(R.string.set_group_driving)) {
        Card(padding = 8.dp) {
            ListRow(Ic.nav, stringResource(R.string.set_map), sub = stringResource(R.string.set_map_sub), value = navAppName(ctx, s.navApp)) { navigate(SettingsPage.MAP) }
            Divider()
            ListRow(Ic.car, stringResource(R.string.set_android_auto), sub = stringResource(R.string.aa_chargers_section)) { navigate(SettingsPage.ANDROID_AUTO) }
        }
    }
    Part(stringResource(R.string.set_group_app)) {
        Card(padding = 8.dp) {
            ListRow(Ic.bell, stringResource(R.string.set_notifications), sub = stringResource(R.string.set_notifications_sub)) { navigate(SettingsPage.NOTIFICATIONS) }
            Divider()
            ListRow(Ic.sliders, stringResource(R.string.set_app), sub = stringResource(R.string.set_app_sub)) { navigate(SettingsPage.APP) }
            Divider()
            ListRow(Ic.shield, stringResource(R.string.set_security_backup), sub = stringResource(R.string.set_security_sub)) { navigate(SettingsPage.SECURITY) }
            Divider()
            val upd by vm.updateUi.collectAsStateWithLifecycle()
            ListRow(
                Ic.help, stringResource(R.string.set_about), sub = stringResource(if (BuildConfig.PLAY) R.string.set_about_sub_play else R.string.set_about_sub),
                value = if (upd.release != null) stringResource(R.string.update_available) else null, valueColor = p.gold,
            ) { navigate(SettingsPage.ABOUT) }
        }
    }
    Card(padding = 8.dp) {
        ListRow(Ic.wrench, stringResource(R.string.set_advanced), sub = stringResource(R.string.set_advanced_sub)) { navigate(SettingsPage.ADVANCED) }
    }
    if (BuildConfig.DONATE_URL.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        SupportCard(active && !beaten, onBeat)
    }
}

/** The chosen navigation app, or "Default". */
@Composable
private fun navAppName(ctx: android.content.Context, pkg: String): String =
    remember(pkg) { app.plumen.car.NavApps.label(ctx, pkg) } ?: stringResource(R.string.nav_app_default)

/** The drive the prices are shown for: preset from the car, changeable under Vehicle. */
@Composable
internal fun shownDrive(vm: MainViewModel): Powertrain {
    val s by vm.settings.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    return s.priceDrive ?: status?.powertrain ?: Powertrain.ELECTRIC
}

/**
 * The last card of the settings, in the active colour. Its heart beats twice when the card comes into view,
 * if it still [mayBeat]. It only opens the sheet; the donation page opens from the button in there.
 */
@Composable
internal fun SupportCard(mayBeat: Boolean, onBeat: () -> Unit) {
    val p = P.c
    var open by remember { mutableStateOf(false) }
    val still = app.plumen.ui.rememberAnimationsOff()
    val bar = app.plumen.ui.BottomBarHeight + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var seen by remember { mutableStateOf(0) }
    val beat = remember { Animatable(1f) }
    LaunchedEffect(seen, still) {
        if (seen == 0 || still) return@LaunchedEffect
        repeat(2) {
            beat.animateTo(1.25f, tween(240, easing = FastOutSlowInEasing)); beat.animateTo(1.1f, tween(240, easing = FastOutSlowInEasing))
            beat.animateTo(1f, tween(160, easing = FastOutSlowInEasing)); kotlinx.coroutines.delay(700)
        }
    }
    Card(
        Modifier.onGloballyPositioned { c ->
            val end = c.findRootCoordinates().size.height - with(density) { bar.toPx() }
            if (mayBeat && c.positionInRoot().y + c.size.height * 0.9f <= end) { seen++; onBeat() }
        }.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { open = true },
        padding = 8.dp, background = p.active.copy(alpha = 0.16f).compositeOver(p.card), borderColor = p.active,
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.heart, null, tint = p.active, modifier = Modifier.size(20.dp).graphicsLayer { scaleX = beat.value; scaleY = beat.value })
            Spacer(Modifier.width(14.dp))
            Txt(stringResource(R.string.support), size = 15, modifier = Modifier.weight(1f))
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
    if (open) CountrySheet(vm) { open = false }
}

@Composable
internal fun CountrySheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val brand = app.plumen.api.Brands.byId(s.brandId)
    val current = brand.countryOrDefault(s.country)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val list = remember(brand, locale) { brand.countries.keys.map { it to Countries.name(it, locale) }.sortedBy { it.second } }
    Sheet(stringResource(R.string.country), onDismiss) {
        list.forEach { (code, name) ->
            ListRow(null, name, value = if (code == current) stringResource(R.string.selected) else null, valueColor = P.c.active, chevron = false) {
                vm.update { it.copy(country = code) }; onDismiss()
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
        runCatching { app.plumen.SignInReturn.open(ctx); ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vm.repo.auth.startSignIn()))) }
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
    val missing by vm.repo.missing.collectAsStateWithLifecycle()
    val hidden = app.plumen.domain.HiddenFunctions.hidden(st, missing)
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
                ServicesFirst()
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
        // What was brought back stays in the list, so that it can be hidden again.
        val back = app.plumen.domain.HiddenFunctions.shownAgain(st, missing)
        val rows = listOf(
            Triple(Ic.horn, R.string.horn_lights, (hidden + back) intersect MainViewModel.HORN_LIGHTS),
            Triple(Ic.lock, R.string.door_locks, (hidden + back) - MainViewModel.HORN_LIGHTS),
        ).filter { it.third.isNotEmpty() }
        if (login == LoginState.OK && rows.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FoldButton(stringResource(R.string.conn_hidden), hiddenOpen, list = true, value = rows.size.toString()) { hiddenOpen = !hiddenOpen }
            Unfold(hiddenOpen) {
                Spacer(Modifier.height(10.dp))
                rows.forEach { (icon, title, keys) ->
                    ListRow(icon, stringResource(title), sub = stringResource(if ((st.unsupported + st.unsupportedBefore).none { it in keys }) R.string.hidden_missing else R.string.hidden_refused), chevron = false)
                }
                Spacer(Modifier.height(8.dp))
                if (back.isEmpty()) PButton(stringResource(R.string.show_hidden_functions), Modifier.fillMaxWidth()) { vm.showHidden() }
                else PButton(stringResource(R.string.hide_again), Modifier.fillMaxWidth()) { vm.hideAgain() }
            }
        }
    }
}

/** Seconds until another SMS can be asked for, after the one at [okAt]. */
@Composable
internal fun smsWait(okAt: Long?): Int {
    fun left() = okAt?.let { ((it + SMS_PAUSE_MS - android.os.SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtLeast(0) } ?: 0
    var wait by remember(okAt) { mutableStateOf(left()) }
    LaunchedEffect(okAt) { while (wait > 0) { kotlinx.coroutines.delay(500); wait = left() } }
    return wait
}

internal fun minutes(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

/** Requests the SMS code: working at once, then what came of it. Again only after a minute, so no second code makes the first invalid. */
@Composable
private fun SmsButton(s: SmsUi, locked: Boolean, onClick: () -> Unit) {
    val wait = smsWait(s.okAt)
    PButton(
        if (wait > 0) stringResource(R.string.sms_again_in, minutes(wait)) else stringResource(R.string.request_sms),
        Modifier.fillMaxWidth(), enabled = s.busy || wait <= 0 && !locked, busy = s.busy, onClick = onClick,
    )
    if (s.okAt != null) ResultLine(true, stringResource(R.string.sms_requested))
    s.error?.let { ResultLine(false, stringResource(R.string.sms_failed, stringResource(it, s.brand))) }
}

internal const val CODES_PER_DAY = app.plumen.remote.DAILY_CODES
private const val SMS_PAUSE_MS = 60_000L

/** Under "Activate": the two steps while it works, then the result. */
@Composable
internal fun SetupResult(s: SetupUi, onRetry: (() -> Unit)?) {
    var details by remember { mutableStateOf(false) }
    when (s.phase) {
        SetupPhase.IDLE -> Unit
        SetupPhase.ACTIVATING, SetupPhase.CHECKING -> {
            Spacer(Modifier.height(6.dp))
            SetupStep(stringResource(R.string.setup_activating), done = s.phase == SetupPhase.CHECKING, active = s.phase == SetupPhase.ACTIVATING)
            SetupStep(stringResource(R.string.setup_checking), done = false, active = s.phase == SetupPhase.CHECKING)
        }
        SetupPhase.WORKS -> ResultLine(true, stringResource(R.string.setup_works))
        SetupPhase.FAILED -> s.error?.let { ResultLine(false, stringResource(it, s.report?.brand.orEmpty()), s.report?.let { { details = true } }) }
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
internal fun ResultLine(ok: Boolean, text: String, onDetails: (() -> Unit)? = null, more: String? = null) {
    val p = P.c
    val color = if (ok) p.green else p.red
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Ic.check else Ic.alert, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        androidx.compose.material3.Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(text)
                if (more != null) { pushStyle(androidx.compose.ui.text.SpanStyle(p.muted)); append(" · $more"); pop() }
            },
            color = color, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f),
        )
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
}

private val PrettyJson = kotlinx.serialization.json.Json { prettyPrint = true }

internal fun pretty(raw: String): String = runCatching {
    val el = app.plumen.core.AppJson.parseToJsonElement(raw)
    PrettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), el)
}.getOrDefault(raw).take(20000)

// ---------------- prices ----------------

private enum class PriceSheet { HOME, ROAD, FUEL, NETWORKS }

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
    // Which prices matter depends on the powertrain.
    val drive = shownDrive(vm)
    val electric = drive != Powertrain.COMBUSTION
    val fuelled = drive != Powertrain.ELECTRIC
    var sheet by remember { mutableStateOf<PriceSheet?>(null) }

    SectionLabel(stringResource(R.string.set_prices_section))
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
        listOfNotNull(Fmt.priceUnit().takeIf { electric }, Fmt.priceUnit("L").takeIf { fuelled }).joinToString(" · "), size = 12, color = p.dim,
        align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 6.dp),
    )
    if (electric) {
        Spacer(Modifier.height(8.dp))
        Part(stringResource(R.string.charging_section)) {
            Card(padding = 8.dp) {
                ListRow(
                    Ic.pin, stringResource(R.string.pref_networks), sub = stringResource(R.string.pref_networks_sub),
                    value = if (s.preferredNetworks.isEmpty()) stringResource(R.string.off) else s.preferredNetworks.size.toString(),
                ) { sheet = PriceSheet.NETWORKS }
                Divider()
                ToggleRow(stringResource(R.string.auto_wake), stringResource(R.string.auto_wake_sub), s.autoWake, icon = Ic.bolt, inset = 0.dp) { v -> vm.update { it.copy(autoWake = v) } }
            }
        }
    }

    when (sheet) {
        PriceSheet.HOME -> Sheet(stringResource(R.string.price_at_home), { sheet = null }) { HomePrice(vm, s, now, homeSet) { sheet = null; open(SettingsPage.MAP) } }
        PriceSheet.ROAD -> Sheet(stringResource(R.string.on_the_road), { sheet = null }) {
            var ac by remember { mutableStateOf(Fmt.n(s.acPrice, 2)) }
            var dc by remember { mutableStateOf(Fmt.n(s.dcPrice, 2)) }
            Field(ac, { v -> ac = v; num(v)?.let { d -> vm.update { it.copy(acPrice = d) } } }, stringResource(R.string.price_ac_road, Fmt.priceUnit()), number = true)
            Spacer(Modifier.height(10.dp))
            Field(dc, { v -> dc = v; num(v)?.let { d -> vm.update { it.copy(dcPrice = d) } } }, stringResource(R.string.price_dc, Fmt.priceUnit()), number = true)
            SheetNote(stringResource(if (homeSet) R.string.price_road_note else R.string.price_road_no_home))
        }
        PriceSheet.FUEL -> Sheet(stringResource(R.string.fuel_kind), { sheet = null }) {
            var fuel by remember { mutableStateOf(Fmt.n(s.fuelPrice, 2)) }
            Field(fuel, { v -> fuel = v; num(v)?.let { d -> vm.update { it.copy(fuelPrice = d) } } }, stringResource(R.string.price_fuel, Fmt.priceUnit("L")), number = true)
            SheetNote(stringResource(R.string.prices_note))
        }
        PriceSheet.NETWORKS -> NetworkSheet(s.preferredNetworks, { v -> vm.update { it.copy(preferredNetworks = v) } }) { sheet = null }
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
internal fun HomePrice(vm: MainViewModel, s: app.plumen.data.AppSettings, now: Double?, homeSet: Boolean, setHome: () -> Unit) {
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
            // The exchange price is in euros.
            listOfNotNull(
                PriceMode.FIXED to stringResource(R.string.price_fixed), PriceMode.TARIFF to stringResource(R.string.price_tariff),
                (PriceMode.DYNAMIC to stringResource(R.string.price_dynamic)).takeIf { s.currency == app.plumen.data.Currency.EUR },
            ),
            s.priceMode,
        ) { v -> vm.update { it.copy(priceMode = v) } }
        Spacer(Modifier.height(14.dp))
        when (s.priceMode) {
            PriceMode.FIXED ->
                Field(el, { v -> el = v; num(v)?.let { d -> vm.update { it.copy(electricityPrice = d) } } }, stringResource(R.string.price_electricity, Fmt.priceUnit()), number = true)
            PriceMode.TARIFF -> {
                Field(el, { v -> el = v; num(v)?.let { d -> vm.update { it.copy(electricityPrice = d) } } }, stringResource(R.string.price_high, Fmt.priceUnit()), number = true)
                Spacer(Modifier.height(10.dp))
                Field(low, { v -> low = v; num(v)?.let { d -> vm.update { it.copy(lowPrice = d) } } }, stringResource(R.string.price_low, Fmt.priceUnit()), number = true)
                Spacer(Modifier.height(10.dp))
                val from = stringResource(R.string.low_from, hm(s.lowFrom))
                val to = stringResource(R.string.low_to, hm(s.lowTo))
                app.plumen.ui.ButtonPair(listOf(from, to), icons = true) { m ->
                    PButton(from, m, icon = Ic.clock, lines = 2) { picking = Triple(fromTitle, s.lowFrom) { t: Int -> vm.update { it.copy(lowFrom = t) } } }
                    PButton(to, m, icon = Ic.clock, lines = 2) { picking = Triple(toTitle, s.lowTo) { t: Int -> vm.update { it.copy(lowTo = t) } } }
                }
            }
            PriceMode.DYNAMIC -> {
                Field(markup, { v -> markup = v; num(v)?.let { d -> vm.update { it.copy(dynamicMarkup = d) } } }, stringResource(R.string.price_markup, Fmt.priceUnit()), number = true)
                if (s.country !in setOf("de", "at")) {
                    Txt(stringResource(R.string.price_dynamic_country), size = 12, color = p.yellow, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(R.string.price_now), size = 14, color = p.muted, modifier = Modifier.weight(1f))
            Txt(now?.let { Fmt.cents(it) } ?: "–", size = 14, weight = FontWeight.Medium)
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
    val fromCharges by vm.repo.capacity.collectAsStateWithLifecycle()
    val usable = measured.takeIf { !s.demo }
    val capacity = fromCharges.takeIf { !s.demo }

    SectionLabel(stringResource(R.string.energy))
    Card(padding = 8.dp) {
        ListRow(Ic.bolt, stringResource(R.string.kwh_correction), value = stringResource(when (s.kwhCorrection) {
            KwhCorrection.AUTOMATIC -> R.string.automatic; KwhCorrection.ON -> R.string.on; KwhCorrection.OFF -> R.string.off
        })) { sheet = AdvSheet.KWH }
        Divider()
        ListRow(Ic.battery, stringResource(R.string.battery_size), value = capacity?.takeIf { s.batteryKwh <= 0 }?.let { Fmt.aboutKwh(it.kwh) } ?: Fmt.kwh(s.batteryKwh.takeIf { it > 0 } ?: usable?.kwh ?: status?.energyCapacityKwh)) { sheet = AdvSheet.BATTERY }
        Divider()
        ListRow(Ic.trips, stringResource(R.string.merge_trips), value = if (s.mergePauseMinutes == 0) stringResource(R.string.off) else stringResource(R.string.minutes_n, s.mergePauseMinutes)) { sheet = AdvSheet.MERGE }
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
        // Only while there is one that can be completed.
        val completed by vm.completed.collectAsStateWithLifecycle()
        val starts by androidx.compose.runtime.produceState(0, completed, s.selectedVehicleId) { value = runCatching { vm.repo.completePlan().size }.getOrDefault(0) }
        if (starts > 0) {
            Divider()
            ListRow(Ic.bolt, stringResource(R.string.starts_title), sub = stringResource(R.string.starts_sub), value = starts.toString()) { vm.startComplete() }
        }
        // Only while a saved trip does not fit the battery, and its readings are still there.
        val done by vm.recalculated.collectAsStateWithLifecycle()
        val off by androidx.compose.runtime.produceState(0, trips, done, s.selectedVehicleId) { value = runCatching { vm.repo.proofPlan()?.months?.sumOf { it.changes.size } }.getOrNull() ?: 0 }
        if (off > 0) {
            Divider()
            ListRow(Ic.bolt, stringResource(R.string.proof_title), sub = stringResource(R.string.proof_sub), value = off.toString()) { vm.startRecalc(proof = true) }
        }
        // Only with a measured size and trips it changes.
        val energy by vm.tripEnergy.collectAsStateWithLifecycle()
        val charges by vm.charges.collectAsStateWithLifecycle()
        val again = remember(trips, energy, status, charges) { app.plumen.domain.TripRecalc.plan(trips, energy, vm.repo.nominalKwh, charges) }
        if (again != null) {
            Divider()
            ListRow(Ic.trips, stringResource(R.string.recalc_title), sub = stringResource(R.string.recalc_sub, Fmt.aboutKwh(again.usableKwh))) { vm.startRecalc() }
        }
    }
    val recalculated by vm.recalculated.collectAsStateWithLifecycle()
    recalculated?.let { ResultLine(true, if (it == 1) stringResource(R.string.recalc_done_one) else stringResource(R.string.recalc_done, it)) }
    val recalc by vm.recalc.collectAsStateWithLifecycle()
    recalc?.let { if (!it.plan.byLevel) RecalcSheet(it, vm) }
    val matched by vm.matched.collectAsStateWithLifecycle()
    matched?.let { ResultLine(true, if (it == 1) stringResource(R.string.match_done_one) else stringResource(R.string.match_done, it)) }
    val completed by vm.completed.collectAsStateWithLifecycle()
    completed?.let { ResultLine(true, if (it == 1) stringResource(R.string.starts_done_one) else stringResource(R.string.starts_done, it)) }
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
            if (capacity != null) SheetNote(stringResource(R.string.battery_charges_note, chargesText(capacity.charges), Fmt.aboutKwh(capacity.kwh)))
            else usable?.let { SheetNote(stringResource(R.string.battery_usable_note, Fmt.kwh(it.kwh))) }
        }
        AdvSheet.MERGE -> Sheet(stringResource(R.string.merge_trips), { sheet = null }) {
            MergeWheel(s.mergePauseMinutes) { v -> vm.update { it.copy(mergePauseMinutes = v) } }
        }
        null -> Unit
    }
}

@Composable
internal fun SheetNote(text: String, color: androidx.compose.ui.graphics.Color = P.c.dim) = Txt(text, size = 12, color = color, modifier = Modifier.padding(start = 4.dp, top = 10.dp, end = 4.dp))

// ---------------- notifications ----------------

@Composable
private fun NotificationsPage(vm: MainViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(true) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        allowed = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    if (!allowed) {
        Card(padding = 8.dp) {
            ListRow(Ic.bell, stringResource(R.string.notes_off), sub = stringResource(R.string.notes_off_sub)) {
                runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
    Part(stringResource(R.string.notes_charging)) {
        Card(padding = 8.dp) {
            ToggleRow(stringResource(R.string.live_charging), stringResource(R.string.live_charging_sub), s.liveCharging) { v -> vm.update { it.copy(liveCharging = v) } }
            Divider()
            ToggleRow(stringResource(R.string.notify_charging), stringResource(R.string.notify_charging_sub), s.notifyCharging) { v -> vm.update { it.copy(notifyCharging = v) } }
        }
    }
    Part(stringResource(R.string.set_group_car)) {
        Card(padding = 8.dp) {
            ToggleRow(stringResource(R.string.notify_alerts), stringResource(R.string.notify_alerts_sub), s.notifyAlerts) { v -> vm.update { it.copy(notifyAlerts = v) } }
        }
    }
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
        ToggleRow(stringResource(R.string.price_ask_set), stringResource(R.string.price_ask_set_sub), s.askPrice) { v -> vm.update { it.copy(askPrice = v) } }
        Divider()
        ToggleRow(stringResource(R.string.rem_unlocked), stringResource(R.string.rem_unlocked_sub), s.remindUnlocked) { v -> vm.update { it.copy(remindUnlocked = v) } }
        Divider()
        ToggleRow(stringResource(R.string.notify_service), stringResource(R.string.notify_service_sub, Fmt.km(1000.0)), s.notifyService) { v -> vm.update { it.copy(notifyService = v) } }
        Divider()
        ToggleRow(stringResource(R.string.rem_frost), stringResource(R.string.rem_frost_sub), s.remindFrost) { v -> vm.update { it.copy(remindFrost = v) } }
    }
    Spacer(Modifier.height(14.dp))
    fun readExempt() = ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    var exempt by remember { mutableStateOf(readExempt()) }
    // Changed in the Android settings: right again as soon as the app is back in front.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { exempt = readExempt() }
    SectionLabel("Android")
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

// ---------------- navigation and map ----------------

@Composable
private fun NavigationPage(vm: MainViewModel) {
    val p = P.c
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val navApps = remember { app.plumen.car.NavApps.installed(ctx) }
    Part(stringResource(R.string.nav_section)) {
        Card(padding = 14.dp) {
            Txt(stringResource(R.string.nav_app), size = 15)
            Txt(stringResource(R.string.nav_app_sub), size = 12, color = p.dim)
            Spacer(Modifier.height(10.dp))
            app.plumen.ui.ChipFlow {
                Chip(stringResource(R.string.nav_app_default), s.navApp.isEmpty()) { vm.update { it.copy(navApp = "") } }
                navApps.forEach { (pkg, label) -> Chip(label, s.navApp == pkg) { vm.update { it.copy(navApp = pkg) } } }
            }
        }
    }
    Part(stringResource(R.string.set_places)) { PlacesList(vm) }
    var mark by remember { mutableStateOf(false) }
    val small = remember { ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true }
    Part(stringResource(R.string.data_map)) {
        Card(padding = 8.dp) {
            ToggleRow(stringResource(R.string.show_roads), stringResource(R.string.show_roads_sub), s.dayRoads, icon = Ic.map, inset = 0.dp) { v -> vm.update { it.copy(dayRoads = v, dayRoadsAsked = true) } }
            Divider()
            ListRow(Ic.car, stringResource(R.string.map_mark), sub = markText(s)) { mark = true }
            // Phones with little memory never draw them.
            if (!small) {
                Divider()
                ToggleRow(stringResource(R.string.map_houses), stringResource(R.string.map_houses_sub), s.ownHouses, icon = Ic.layers, inset = 0.dp) { v -> vm.update { it.copy(ownHouses = v) } }
                // Only to look at: the line above says it all.
                androidx.compose.foundation.Image(
                    painterResource(if (P.c.dark) R.drawable.houses_dark else R.drawable.houses_light), null,
                    Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp).height(150.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
        }
    }
    if (mark) Sheet(stringResource(R.string.map_mark), { mark = false }) { MarkSettings(vm) }
}

// ---------------- Android Auto ----------------

private enum class AutoSheet { RADIUS, POWER, COUNT, PLUG, SETUP }

@Composable
private fun AndroidAutoPage(vm: MainViewModel, open: (SettingsPage) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<AutoSheet?>(null) }
    val all = stringResource(R.string.aa_all)
    fun power(kw: Int) = if (kw == 0) all else "$kw kW"
    val plugs = listOf(PlugFilter.ANY to stringResource(R.string.aa_plug_any), PlugFilter.CCS to "CCS", PlugFilter.TYPE2 to stringResource(R.string.plug_type2))
    Part(stringResource(R.string.aa_chargers_section)) {
        Card(padding = 8.dp) {
            ListRow(Ic.locate, stringResource(R.string.aa_radius), sub = Fmt.km(s.aaRadiusKm.toDouble())) { sheet = AutoSheet.RADIUS }
            Divider()
            ListRow(Ic.bolt, stringResource(R.string.aa_min_kw), sub = power(s.aaMinKw)) { sheet = AutoSheet.POWER }
            Divider()
            ListRow(Ic.layers, stringResource(R.string.aa_count), sub = s.aaCount.toString()) { sheet = AutoSheet.COUNT }
            Divider()
            ListRow(Ic.plug, stringResource(R.string.aa_plug), sub = plugs.first { it.first == s.aaPlug }.second) { sheet = AutoSheet.PLUG }
            Divider()
            ListRow(Ic.pin, stringResource(R.string.pref_networks), sub = stringResource(R.string.pref_networks_same)) { open(SettingsPage.PRICES) }
        }
    }
    Part(stringResource(R.string.nav_section)) {
        Card(padding = 8.dp) {
            ListRow(Ic.nav, stringResource(R.string.nav_app), sub = stringResource(R.string.nav_app_same, navAppName(ctx, s.navApp))) { open(SettingsPage.MAP) }
        }
        SheetNote(stringResource(R.string.nav_app_note))
    }
    Part(stringResource(R.string.aa_setup_section)) {
        Card(padding = 8.dp) { ListRow(Ic.info, stringResource(R.string.aa_setup_title)) { sheet = AutoSheet.SETUP } }
    }
    when (sheet) {
        AutoSheet.RADIUS -> Sheet(stringResource(R.string.aa_radius), { sheet = null }) {
            StepSlider(stringResource(R.string.aa_radius), s.aaRadiusKm, remember { listOf(10, 25, 50) }, { Fmt.km(it.toDouble()) }) { v -> vm.update { it.copy(aaRadiusKm = v) } }
        }
        AutoSheet.POWER -> Sheet(stringResource(R.string.aa_min_kw), { sheet = null }) {
            StepSlider(stringResource(R.string.aa_min_kw), s.aaMinKw, remember { listOf(0, 11, 22, 50, 100, 150) }, ::power) { v -> vm.update { it.copy(aaMinKw = v) } }
            SheetNote(stringResource(R.string.aa_chargers_note))
        }
        AutoSheet.COUNT -> Sheet(stringResource(R.string.aa_count), { sheet = null }) {
            StepSlider(stringResource(R.string.aa_count), s.aaCount, remember { listOf(3, 6, 10, 15) }, { "$it" }) { v -> vm.update { it.copy(aaCount = v) } }
        }
        AutoSheet.PLUG -> Sheet(stringResource(R.string.aa_plug), { sheet = null }) {
            Segmented(plugs, s.aaPlug) { v -> vm.update { it.copy(aaPlug = v) } }
        }
        AutoSheet.SETUP -> Sheet(stringResource(R.string.aa_setup_title), { sheet = null }) {
            Txt(stringResource(if (BuildConfig.PLAY) R.string.aa_setup_play else R.string.aa_setup_text), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        }
        null -> Unit
    }
}

// ---------------- security and data ----------------

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SecurityAndData(vm: MainViewModel, open: (SettingsPage) -> Unit) {
    Part(stringResource(R.string.set_security)) { SecurityPage(vm) }
    val request by vm.openRequest.collectAsStateWithLifecycle()
    val backups = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(request) { if (request == "backup") { kotlinx.coroutines.delay(400); backups.bringIntoView(); vm.consumeOpen() } }
    Column(Modifier.bringIntoViewRequester(backups)) { Part(stringResource(R.string.set_backup)) { BackupPage(vm) } }
    Part(stringResource(R.string.trips_elsewhere)) { TripSources(vm) }
    Part(stringResource(R.string.data_on_phone)) {
        Card(padding = 8.dp) {
            ListRow(Ic.storage, stringResource(R.string.data_title), sub = stringResource(R.string.data_sub), value = savedSize(vm)?.let { Fmt.size(it) }) { open(SettingsPage.DATA) }
        }
    }
}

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
    LaunchedEffect(Unit) { vm.backupsChanged.collect { vm.loadBackupUi() } }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) vm.backupTo(uri) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.pickRestore(uri) }
    val ctx = LocalContext.current
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBackupFolder(uri, uri.lastPathSegment?.substringAfterLast(':')?.ifEmpty { null } ?: uri.lastPathSegment)
    }
    Card(padding = 8.dp) {
        ListRow(Ic.archive, stringResource(R.string.backup_last), sub = if (b.last > 0) Fmt.dateTime(b.last) else stringResource(R.string.backup_never), chevron = false)
        if (b.auto && b.failedAt > 0) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(R.string.backup_auto_failed, Fmt.day(app.plumen.domain.Stats.date(b.failedAt)).replace(' ', '\u00a0')), size = 13, color = p.red, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            PButton(stringResource(R.string.backup_choose_folder), accent = p.red, compact = true) { folder.launch(null) }
        }
        Divider()
        ToggleRow(stringResource(R.string.backup_auto), stringResource(R.string.backup_auto_sub), b.auto, inset = 0.dp) { v ->
            if (v && b.place == null) folder.launch(null) else vm.setBackupAuto(v)
        }
        Divider()
        Spacer(Modifier.height(10.dp))
        PButton(stringResource(R.string.backup_create), Modifier.fillMaxWidth(), icon = Ic.upload, selected = true, busy = b.busy) { create.launch(vm.backupFileName()) }
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.backup_restore), Modifier.fillMaxWidth(), icon = Ic.download, enabled = !b.busy) { open.launch(arrayOf("*/*")) }
        Spacer(Modifier.height(10.dp))
        Divider()
        ListRow(Ic.archive, stringResource(R.string.backup_folder), value = b.place ?: stringResource(R.string.choose)) { folder.launch(null) }
        if (b.auto) {
            Divider()
            Choice(stringResource(R.string.backup_keep)) {
                Segmented(app.plumen.data.AutoBackups.CHOICES.map { it to if (it == app.plumen.data.AutoBackups.ALL) stringResource(R.string.backup_keep_all) else "$it" }, b.keep) { vm.keepBackups(it) }
            }
            if (b.keep != app.plumen.data.AutoBackups.ALL) Txt(stringResource(R.string.backup_keep_note), size = 12, color = p.dim, modifier = Modifier.padding(bottom = 8.dp))
        }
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

// ---------------- display and units ----------------

@Composable
private fun DisplayPage(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    // Read again after coming back from Android's settings, where it can be changed too.
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val language = remember(configuration) { MainActivity.language() }
    val ctx = LocalContext.current
    val phone = remember(configuration) { MainActivity.phoneLanguage(ctx) }
    var languages by remember { mutableStateOf(false) }
    if (languages) LanguageSheet(language, phone, { languages = false }) { v ->
        languages = false
        vm.update { it.copy(language = v) }
        if (v != language) MainActivity.applyLanguage(v)
    }
    Part(stringResource(R.string.set_group_app)) {
        Card(padding = 10.dp) {
            val system = stringResource(R.string.system) + " · " + phone.label
            ListRow(null, stringResource(R.string.language), value = if (language == Language.SYSTEM) system else language.label) { languages = true }
            Divider()
            Choice(stringResource(R.string.design)) {
                Segmented(
                    listOf(ThemeMode.SYSTEM to stringResource(R.string.system), ThemeMode.DARK to stringResource(R.string.dark), ThemeMode.LIGHT to stringResource(R.string.light)),
                    s.theme,
                ) { v -> vm.update { it.copy(theme = v) } }
            }
        }
    }
    Part(stringResource(R.string.units)) { UnitsChoice(vm) }
    var place by remember { mutableStateOf(false) }
    Part(stringResource(R.string.weather)) {
        Card(padding = 10.dp) {
            ToggleRow(stringResource(R.string.weather_show), checked = s.weatherOn, inset = 0.dp) { v -> vm.update { it.copy(weatherOn = v) }; vm.refreshWeather() }
            if (s.weatherOn) {
                Divider()
                ListRow(null, stringResource(R.string.weather_place), sub = if (s.weatherHere) stringResource(R.string.weather_here) else s.weatherPlace.ifEmpty { stringResource(R.string.weather_choose_place) }) { place = true }
            }
            Divider()
            // Also without the weather on the vehicle page: the climate hint and the route planner show it.
            Choice(stringResource(R.string.temperature_unit)) {
                Segmented(listOf(false to "°C", true to "°F"), s.fahrenheit) { v -> vm.update { it.copy(fahrenheit = v) } }
            }
        }
    }
    if (place) Sheet(stringResource(R.string.weather_place), { place = false }) {
        WeatherPlace(vm, s) { place = false }
        SheetNote(stringResource(R.string.weather_hint))
    }
}

@Composable
private fun LanguageSheet(chosen: Language, phone: Language, onDismiss: () -> Unit, onPick: (Language) -> Unit) =
    Sheet(stringResource(R.string.language), onDismiss) { LanguageList(chosen, phone, onPick) }

/** Every language in its own words; the chosen one with a tick. */
@Composable
internal fun LanguageList(chosen: Language, phone: Language, onPick: (Language) -> Unit) {
    val p = P.c
    SheetCard(Modifier.selectableGroup()) {
        Language.entries.forEach { l ->
            row {
                val on = l == chosen
                Row(
                    Modifier.fillMaxWidth().selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { onPick(l) }.heightIn(min = 52.dp).padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(l.label.ifEmpty { stringResource(R.string.system) }, size = 15, weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                        if (l == Language.SYSTEM) Txt(stringResource(R.string.language_follows, phone.label), size = 12, color = p.muted)
                    }
                    if (on) Icon(Ic.check, null, tint = p.active, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** A choice inside a card: its name above, the options below. */
@Composable
internal fun Choice(title: String, content: @Composable () -> Unit) = Column(Modifier.padding(vertical = 10.dp)) {
    Txt(title, size = 15)
    Spacer(Modifier.height(8.dp))
    content()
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
        UpdateCard(r, u.progress) { vm.installUpdate() }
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
private fun HelpPage(vm: MainViewModel, open: (SettingsPage) -> Unit) {
    val p = P.c
    var legal by remember { mutableStateOf(false) }
    var whatsNew by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val news = remember { NewsStore(context) }
    var setup by remember { mutableStateOf(false) }
    var report by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val playTest by vm.playTest.collectAsStateWithLifecycle()
    var joining by remember { mutableStateOf(false) }
    playTest?.takeIf { joining }?.let { PlayTestSheet(vm, it) { joining = false } }
    // The report lists the car's contract services (which remote functions it has); read them once here.
    LaunchedEffect(Unit) { if (!vm.repo.demo) vm.repo.rightsIfStale() }
    Part(stringResource(R.string.adv_help)) {
        Card(padding = 8.dp) {
            ListRow(Ic.bug, stringResource(R.string.report_problem), sub = stringResource(R.string.report_problem_sub)) { report = true }
            if (playTest != null) {
                Divider()
                ListRow(Ic.car, stringResource(R.string.play_sheet_title), sub = stringResource(R.string.play_row_sub)) { joining = true }
            }
            Divider()
            ListRow(Ic.refresh, stringResource(R.string.run_setup_again)) { setup = true }
        }
    }
    Part(stringResource(R.string.about)) {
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
        Spacer(Modifier.height(10.dp))
        Card(padding = 8.dp) {
            val s by vm.settings.collectAsStateWithLifecycle()
            if (BuildConfig.PLAY) {
                ListRow(null, stringResource(R.string.version), sub = stringResource(R.string.updates_play), value = BuildConfig.VERSION_NAME, chevron = false)
                Divider()
                ToggleRow(stringResource(R.string.updates_look), stringResource(R.string.check_automatically_sub), s.autoUpdate) { vm.setAutoUpdate(it) }
            } else {
                val u by vm.updateUi.collectAsStateWithLifecycle()
                ListRow(
                    Ic.download, stringResource(R.string.set_updates),
                    sub = stringResource(if (s.betaUpdates) R.string.beta else R.string.stable) + if (s.autoUpdate) " · " + stringResource(R.string.updates_auto) else "",
                    value = if (u.release != null) stringResource(R.string.update_available) else null, valueColor = p.gold,
                ) { open(SettingsPage.UPDATES) }
            }
            if (news.all.isNotEmpty()) {
                Divider()
                ListRow(Ic.info, stringResource(R.string.news_row)) { whatsNew = true }
            }
            Divider()
            ListRow(Ic.doc, stringResource(R.string.terms_title)) { legal = true }
        }
    }
    if (legal) LegalSheet { legal = false }
    if (whatsNew) NewsSheet(news.all) { whatsNew = false }
    if (report) ReportSheet(vm) { report = false }
    // Runs the setup assistant again; sign-in, trips and charges stay as they are.
    if (setup) Sheet(stringResource(R.string.run_setup_ask), { setup = false }) { RunSetup({ setup = false }) { setup = false; vm.update { it.copy(setupDone = false) } } }
}

@Composable
internal fun RunSetup(onCancel: () -> Unit, onStart: () -> Unit) {
    Txt(stringResource(R.string.run_setup_text), size = 14, color = P.c.muted, modifier = Modifier.padding(horizontal = 4.dp))
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PButton(stringResource(R.string.cancel), Modifier.weight(1f), onClick = onCancel)
        PButton(stringResource(R.string.run_setup_start), Modifier.weight(1f), main = true, onClick = onStart)
    }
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
            row { SheetLine(stringResource(R.string.price_now), ev.price?.let { Fmt.cents(it) } ?: "–", icon = Ic.bolt) }
            if (ev.price != null && !ev.ok) row { SheetLine(stringResource(R.string.evcc_last_price), Fmt.dateTime(ev.at), icon = Ic.clock) }
            row { ToggleRow(stringResource(R.string.evcc_import), stringResource(R.string.evcc_import_sub), s.evccImport) { v -> vm.update { it.copy(evccImport = v) } } }
        }
        Spacer(Modifier.height(10.dp))
        PButton(stringResource(R.string.evcc_test), Modifier.fillMaxWidth(), busy = testing) { test() }
    }
}

/** The pause up to which trips count as one: off, or 15 minutes to 2 hours. A value from before stays in it. */
@Composable
internal fun MergeWheel(minutes: Int, onChange: (Int) -> Unit) {
    val values = remember { ((0..120 step 15) + minutes).distinct().sorted() }
    var shown by remember { mutableStateOf(minutes) }
    ValueWheel(values, minutes, { if (it == 0) stringResource(R.string.off) else stringResource(R.string.minutes_n, it) }, onShown = { shown = it }) { onChange(it) }
    SheetNote(stringResource(if (shown == 0) R.string.merge_trips_off else R.string.merge_trips_note))
}
