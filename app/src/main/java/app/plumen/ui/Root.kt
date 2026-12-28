package app.plumen.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.launch
import kotlin.math.sin
import kotlin.math.PI
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.delay
import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.ui.screens.SettingsPage
import app.plumen.ui.screens.SettingsScreen
import app.plumen.ui.screens.StatsScreen
import app.plumen.ui.screens.TripsScreen
import app.plumen.ui.screens.VehicleScreen

enum class Tab(val icon: ImageVector, val label: Int) {
    VEHICLE(Ic.car, R.string.tab_vehicle),
    MAP(Ic.map, R.string.tab_map),
    STATS(Ic.stats, R.string.tab_stats),
    TRIPS(Ic.trips, R.string.tab_trips),
    SETTINGS(Ic.settings, R.string.tab_settings),
}

/** Height reserved at the end of every screen so content can scroll under the glass bar. */
val BottomBarHeight = 76.dp

@Composable
fun BottomBarSpace() = Spacer(Modifier.navigationBarsPadding().height(BottomBarHeight + 16.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PLumenRoot(vm: MainViewModel) {
    val p = P.c
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = app.plumen.ui.tmpTab(), pageCount = { Tab.entries.size })
    val tab = Tab.entries[pager.currentPage]
    var settingsPage by rememberSaveable { mutableStateOf<SettingsPage?>(when (app.plumen.tmpPage) { "inv_aa" -> SettingsPage.ANDROID_AUTO; "inv_help", "inv_sheet" -> SettingsPage.ABOUT; else -> null }) }
    // A tap on the tab that is already open: its screen goes back to the top (the map to the car).
    val reselected = remember { kotlinx.coroutines.flow.MutableSharedFlow<Tab>(extraBufferCapacity = 1) }
    val snack = remember { SnackbarHostState() }
    val haze = remember { HazeState() }
    val ctx = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        // With another app in front a message waits until the user is back.
        showMessages(vm.message.flowWithLifecycle(lifecycle), vm::consumeMessage) { m ->
            snack.showSnackbar(
                ctx.getString(m.res, m.argRes?.let(ctx::getString) ?: m.arg ?: "", m.arg2 ?: "", *m.more.toTypedArray()),
                duration = if (m.long) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short,
            )
        }
    }
    // Status bar icons follow the app theme: white on dark, black on light.
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !p.dark
                isAppearanceLightNavigationBars = !p.dark
            }
        }
    }
    val toast by vm.toast.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val pullState = rememberPullToRefreshState()
    val go: (Tab) -> Unit = { t -> scope.launch { pager.animateScrollToPage(t.ordinal) } }
    // A settings sub-page on the settings tab handles back itself (predictive slide).
    BackHandler(enabled = !(tab == Tab.SETTINGS && settingsPage != null) && (settingsPage != null || tab != Tab.VEHICLE)) {
        if (settingsPage != null) settingsPage = null else go(Tab.VEHICLE)
    }
    val openSettings: (SettingsPage) -> Unit = { settingsPage = it; go(Tab.SETTINGS) }
    val openReq by vm.openRequest.collectAsStateWithLifecycle()
    LaunchedEffect(openReq) {
        if (openReq?.startsWith(app.plumen.sync.Live.PRICE_TAB) == true) go(Tab.VEHICLE)   // the vehicle screen opens the charge and consumes it
        else when (openReq) {
            "stats" -> { go(Tab.STATS); vm.consumeOpen() }
            "map" -> { go(Tab.MAP); vm.consumeOpen() }
            "places" -> { openSettings(SettingsPage.MAP); vm.consumeOpen() }
            "backup" -> openSettings(SettingsPage.SECURITY)   // the page scrolls to the backups and consumes it
            "location" -> go(Tab.VEHICLE)   // the vehicle screen opens the location sheet and consumes it
        }
    }
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Loading screen for 2 s each time the app is opened fresh (logo, "Made by Omar Tabbakha").
    var splash by rememberSaveable { mutableStateOf(true) }
    val news = remember { app.plumen.ui.screens.NewsStore(ctx) }
    if (!settings.setupDone) {
        LaunchedEffect(Unit) { news.firstStart() }
        // The setup begins with it; once is enough.
        LaunchedEffect(Unit) { splash = false }
        Box(Modifier.fillMaxSize()) {
            app.plumen.ui.screens.SetupScreen(vm)
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp).navigationBarsPadding())
        }
        return
    }
    var unseen by remember { mutableStateOf(news.unseen()) }
    val plain by vm.openedPlainly.collectAsStateWithLifecycle()
    if (splash) {
        Box(Modifier.fillMaxSize().background(p.background)) { app.plumen.ui.screens.Splash { splash = false } }
        return
    }

    Box(Modifier.fillMaxSize().background(p.background).logGesture(consume = tab != Tab.MAP) { vm.appLog.value = app.plumen.core.LogLevel.JOB }) {
        // Tabs are pages: swipe left/right or tap the bar, both animate.
        HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            // The map takes every swipe itself; leave it through the bar.
            userScrollEnabled = tab != Tab.MAP,
            modifier = Modifier.fillMaxSize().haze(haze).background(p.background).statusBarsPadding(),
        ) { page ->
            val current = pager.currentPage == page || pager.targetPage == page
            val away = pager.settledPage != page && !current
            val again = remember(page) { reselected.filter { it.ordinal == page } }
            TabEnter(current, away) {
                // The map has no pull-to-refresh: a drag there moves the map.
                if (Tab.entries[page] == Tab.MAP) app.plumen.ui.screens.MapScreen(vm, active = tab == Tab.MAP, again)
                // Pull down to refresh; besides that the app only refreshes once when it is opened.
                else PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { vm.refresh() },
                    state = pullState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        // Same gold dots as everywhere else (refresh, buttons), in a round card with a gold border.
                        val f = if (refreshing) 1f else pullState.distanceFraction.coerceIn(0f, 1f)
                        if (f > 0f) {
                            Box(
                                Modifier.align(Alignment.TopCenter)
                                    .graphicsLayer { alpha = f; translationY = (f * 64.dp.toPx()) - 40.dp.toPx(); scaleX = 0.6f + 0.4f * f; scaleY = 0.6f + 0.4f * f }
                                    .size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(p.card)
                                    .border(1.5.dp, p.gold, androidx.compose.foundation.shape.CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { DotSpinner(26.dp, p.gold) }
                        }
                    },
                ) {
                    when (Tab.entries[page]) {
                        Tab.VEHICLE -> VehicleScreen(vm, active = tab == Tab.VEHICLE, again, openSettings)
                        Tab.MAP -> Unit
                        Tab.STATS -> StatsScreen(vm, again)
                        Tab.TRIPS -> TripsScreen(vm, active = tab == Tab.TRIPS, again, openSettings)
                        Tab.SETTINGS -> SettingsScreen(vm, settingsPage?.current, active = tab == Tab.SETTINGS, again) { settingsPage = it }
                    }
                }
            }
        }
        app.plumen.ui.screens.AppLogPage(vm, Modifier.fillMaxSize())
        BottomBar(tab, haze, Modifier.align(Alignment.BottomCenter)) { t ->
            // First back to the tab's main page, the next tap scrolls to the top.
            if (vm.appLog.value != null) vm.appLog.value = null
            else if (t == tab) { if (t == Tab.SETTINGS && settingsPage != null) settingsPage = null else reselected.tryEmit(t) }
            go(t)
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = BottomBarHeight + 12.dp).navigationBarsPadding())
        ToastPopup(toast, Modifier.align(Alignment.BottomEnd), onDone = { vm.consumeToast(it) }) { t ->
            if (t.good == true) openSettings(SettingsPage.UPDATES)
        }
        if (app.plumen.tmpPage == "inv_sheet") app.plumen.ui.screens.TmpTesterSheet {}
        if (app.plumen.tmpPage.startsWith("news")) app.plumen.ui.screens.NewsSheet(app.plumen.ui.screens.tmpNews(ctx)) {}
        if (locked) LockCover()
        // Changed terms: shown once to people who accepted an older version.
        // In the demo nothing was accepted yet; the setup asks for it.
        else if (!settings.demo && settings.termsAccepted < app.plumen.ui.screens.TERMS_VERSION) app.plumen.ui.screens.TermsUpdateDialog(vm)
        // After an update, once. Not over what somebody opened the app for: then the next time.
        else if (!settings.demo && plain && unseen.isNotEmpty()) app.plumen.ui.screens.NewsSheet(unseen) { news.seen(); unseen = emptyList() }
        else if (tab == Tab.VEHICLE && !settings.demo && !settings.notesAsked) app.plumen.ui.screens.NotesQuestion { vm.update { it.copy(notesAsked = true) } }
    }
}

/**
 * Five taps with two fingers on the title area open the app log. [consume]: keep the touch away
 * from what lies below; the map still gets it, for zooming with two fingers.
 */
@Composable
private fun Modifier.logGesture(consume: Boolean, onOpen: () -> Unit): Modifier {
    val open by androidx.compose.runtime.rememberUpdatedState(onOpen)
    val top = androidx.compose.foundation.layout.WindowInsets.statusBars
    val density = androidx.compose.ui.platform.LocalDensity.current
    return pointerInput(consume) {
        val taps = app.plumen.core.TwoFingerTaps()
        val height = top.getTop(density) + 84.dp.toPx()
        awaitPointerEventScope {
            while (true) {
                val first = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                if (first.position.y > height) continue
                val start = mutableMapOf(first.id to first.position)
                var ok = true
                var last = first.uptimeMillis
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    e.changes.forEach { c ->
                        val from = start.getOrPut(c.id) { c.position }
                        if (from.y > height || (c.position - from).getDistance() > viewConfiguration.touchSlop) ok = false
                        last = c.uptimeMillis
                    }
                    if (ok && consume && start.size == 2) e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
                if (ok && start.size == 2 && last - first.uptimeMillis <= app.plumen.core.TwoFingerTaps.TAP_MS && taps.tap(last)) open()
            }
        }
    }
}

/** Scrolls to the top when the open tab is tapped again; at once when the system animations are off. */
@Composable
internal fun ScrollUpOn(again: Flow<*>, scroll: ScrollState) {
    val still = rememberAnimationsOff()
    LaunchedEffect(again, scroll, still) { again.collectLatest { if (still) scroll.scrollTo(0) else scroll.animateScrollTo(0) } }
}

@Composable
internal fun ScrollUpOn(again: Flow<*>, list: LazyListState) {
    val still = rememberAnimationsOff()
    LaunchedEffect(again, list, still) { again.collectLatest { if (still) list.scrollToItem(0) else list.animateScrollToItem(0) } }
}

/**
 * A tab's content appears from top to bottom each time the tab is opened: a soft edge moves down
 * and reveals it, with a small slide. [away]: the tab is out of sight and is reset for next time.
 */
@Composable
private fun TabEnter(current: Boolean, away: Boolean, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(current, away) {
        when {
            current -> a.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
            away -> a.snapTo(0f)
        }
    }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                translationY = (1f - a.value) * 18.dp.toPx()
            }
            .drawWithContent {
                drawContent()
                val v = a.value
                if (v < 1f) {
                    val h = size.height
                    val edge = (v * 1.35f).coerceIn(0f, 1.35f)
                    val from = (edge - 0.35f).coerceIn(0f, 1f)
                    val to = edge.coerceIn(from, 1f)
                    drawRect(
                        Brush.verticalGradient(0f to Color.Black, from to Color.Black, to to Color.Transparent, startY = 0f, endY = h),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) { content() }
}

/** Small pop-up at the bottom right, above the bar; disappears by itself. */
@Composable
private fun ToastPopup(toast: Toast?, modifier: Modifier, onDone: (Toast) -> Unit, onClick: (Toast) -> Unit) {
    val p = P.c
    var shown by remember { mutableStateOf<Toast?>(null) }
    LaunchedEffect(toast) {
        if (toast != null) { shown = toast; delay(3500); onDone(toast) }
    }
    AnimatedVisibility(
        visible = toast != null,
        modifier = modifier.navigationBarsPadding().padding(end = 16.dp, bottom = BottomBarHeight + 14.dp),
        enter = slideInHorizontally { it / 2 } + fadeIn(),
        exit = slideOutHorizontally { it / 2 } + fadeOut(),
    ) {
        val t = shown ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier.widthIn(max = 280.dp).glow(p.silver, shape, strength = 0.12f).clip(shape).background(p.card)
                .border(1.dp, p.border, shape)
                .clickable { onClick(t); onDone(t) }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (icon, tint) = when {
                t.error -> Ic.alert to p.red
                else -> when (t.good) {
                true -> Ic.download to p.gold
                false -> Ic.check to p.green
                null -> Ic.alert to p.muted
                }
            }
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Txt(stringResource(t.res, t.argRes?.let { stringResource(it) } ?: t.arg ?: ""), size = 13)
        }
    }
}

/** Frosted-glass bar: the content behind it shows through, blurred and tinted. */
@Composable
private fun BottomBar(selected: Tab, haze: HazeState, modifier: Modifier, onSelect: (Tab) -> Unit) {
    val p = P.c
    val style = HazeStyle(
        backgroundColor = p.background,
        tint = HazeTint(p.card.copy(alpha = if (p.dark) 0.72f else 0.80f)),
        blurRadius = 24.dp,
        noiseFactor = 0.04f,
    )
    // Each tap on a tab plays that tab's little animation once.
    val taps = remember { mutableStateMapOf<Tab, Int>() }
    Column(modifier.fillMaxWidth().hazeChild(haze, style).navigationBarsPadding()) {
        Divider()
        Row(Modifier.fillMaxWidth().height(BottomBarHeight - 1.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { t ->
                val on = t == selected
                val gold = p.gold
                val iconColor by animateColorAsState(if (on) gold else p.muted, label = "tabIcon")
                val pill by animateColorAsState(
                    if (on) p.gold.copy(alpha = if (p.dark) 0.20f else 0.16f) else Color.Transparent, label = "tabPill",
                )
                val anim = remember { Animatable(1f) }
                val count = taps[t] ?: 0
                LaunchedEffect(count) {
                    if (count > 0) { anim.snapTo(0f); anim.animateTo(1f, tween(900, easing = LinearEasing)) }
                }
                val a = anim.value
                val pop = if (a < 0.3f) 1f + 0.10f * sin(PI.toFloat() * a / 0.3f) else 1f
                Column(
                    Modifier.weight(1f).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        taps[t] = (taps[t] ?: 0) + 1
                        onSelect(t)
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(width = 60.dp, height = 32.dp).scale(pop).clip(RoundedCornerShape(16.dp)).background(pill),
                        contentAlignment = Alignment.Center,
                    ) {
                        TabIcon(t, iconColor, a)
                    }
                    Spacer(Modifier.height(4.dp))
                    FitTxt(
                        stringResource(t.label), size = 11,
                        color = if (on) (if (p.dark) gold else p.text) else p.muted,
                        weight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** Tab icon; Statistics and Trips are drawn here so their parts can move on their own. */
@Composable
private fun TabIcon(t: Tab, tint: Color, a: Float) {
    when (t) {
        Tab.STATS -> androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
            val u = size.width / 24f
            val st = androidx.compose.ui.graphics.drawscope.Stroke(2f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            fun bar(x: Float, top: Float, delay: Float) {
                val h = (20f - top) * barBounce(((a - delay) / (1f - delay)).coerceIn(0f, 1f), a >= 1f)
                drawLine(tint, androidx.compose.ui.geometry.Offset(x * u, 20f * u), androidx.compose.ui.geometry.Offset(x * u, (20f - h) * u), st.width, st.cap)
            }
            drawLine(tint, androidx.compose.ui.geometry.Offset(2f * u, 20f * u), androidx.compose.ui.geometry.Offset(22f * u, 20f * u), st.width, st.cap)
            bar(4f, 10f, 0f); bar(10f, 4f, 0.08f); bar(16f, 13f, 0.16f)
        }
        Tab.TRIPS -> {
            val route = androidx.compose.runtime.remember {
                androidx.compose.ui.graphics.vector.PathParser().parsePathString("M8 19h7.5a3.5 3.5 0 0 0 0-7h-7a3.5 3.5 0 0 1 0-7H16").toPath()
            }
            androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
                val u = size.width / 24f
                val st = androidx.compose.ui.graphics.drawscope.Stroke(2f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                // The route paints itself from the start (bottom) to the destination (top).
                val prog = if (a >= 1f) 1f else FastOutSlowInEasing.transform((a / 0.85f).coerceIn(0f, 1f))
                val startDot = if (a >= 1f) 1f else (a / 0.15f).coerceIn(0f, 1f)
                val endDot = if (a >= 1f) 1f else ((a - 0.8f) / 0.2f).coerceIn(0f, 1f)
                scale(u, u, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                    val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(route, false) }
                    val seg = androidx.compose.ui.graphics.Path()
                    if (prog > 0f) m.getSegment(0f, m.length * prog, seg, true)
                    val thin = androidx.compose.ui.graphics.drawscope.Stroke(2f, cap = st.cap, join = st.join)
                    drawPath(seg, tint, style = thin)
                    if (startDot > 0f) drawCircle(tint, 2f * startDot, androidx.compose.ui.geometry.Offset(6f, 19f), style = thin)
                    if (endDot > 0f) drawCircle(tint, 2f * endDot, androidx.compose.ui.geometry.Offset(18f, 5f), style = thin)
                }
            }
        }
        Tab.VEHICLE -> {
            val car = androidx.compose.runtime.remember {
                androidx.compose.ui.graphics.vector.PathParser().parsePathString(Ic.CAR_BODY + Ic.CAR_LINES).toPath()
            }
            androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
                val u = size.width / 24f
                // On tap the wheels turn once and the body bounces softly on its springs.
                val turn = if (a >= 1f) 0f else FastOutSlowInEasing.transform(a) * 360f
                val bob = if (a >= 1f) 0f else (-kotlin.math.sin(a * Math.PI * 2).toFloat() * 0.8f * (1f - a))
                scale(u, u, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                    val thin = androidx.compose.ui.graphics.drawscope.Stroke(2f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                    translate(0f, bob) { drawPath(car, tint, style = thin) }
                    for (x in listOf(7f, 17f)) {
                        val c = androidx.compose.ui.geometry.Offset(x, 17f)
                        drawCircle(tint, 2f, c, style = thin)
                        if (a < 1f) rotate(turn, pivot = c) { drawLine(tint, androidx.compose.ui.geometry.Offset(x, 15.9f), androidx.compose.ui.geometry.Offset(x, 17.6f), 1.4f, androidx.compose.ui.graphics.StrokeCap.Round) }
                    }
                }
            }
        }
        Tab.MAP -> {
            val parser = { d: String -> androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toPath() }
            val sheet = androidx.compose.runtime.remember { parser(MAP_SHEET) }
            val pin = androidx.compose.runtime.remember { parser(MAP_PIN) }
            val still = rememberAnimationsOff()
            androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
                val u = size.width / 24f
                val m = if (still) MapMotion.REST else mapMotion(a)
                scale(u, u, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                    val thin = androidx.compose.ui.graphics.drawscope.Stroke(2f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                    val pinNow = androidx.compose.ui.graphics.Path().apply { addPath(pin, androidx.compose.ui.geometry.Offset(0f, m.pinY)) }
                    // The pin hides the map lines behind it, whatever the bar or pill colour is.
                    clipPath(pinNow, androidx.compose.ui.graphics.ClipOp.Difference) {
                        translate(0f, m.mapY) {
                            scale(1f, m.mapScaleY, pivot = androidx.compose.ui.geometry.Offset(12f, 21f)) { drawPath(sheet, tint, style = thin) }
                        }
                    }
                    if (m.pinAlpha > 0f) {
                        drawPath(pinNow, tint, alpha = m.pinAlpha, style = thin)
                        drawCircle(tint, 1.5f, androidx.compose.ui.geometry.Offset(12f, 7.6f + m.pinY), alpha = m.pinAlpha, style = thin)
                    }
                }
            }
        }
        // The gear turns.
        Tab.SETTINGS -> Icon(t.icon, null, tint = tint, modifier = Modifier.size(22.dp).graphicsLayer { if (a < 1f) rotationZ = 180f * FastOutSlowInEasing.transform(a) })
    }
}

private const val MAP_SHEET = "M3 11l5-2 6 2 5-2v10l-5 2-6-2-5 2zM8 9v10M14 11v10"
private const val MAP_PIN = "M12 14.5s-4.2-3.6-4.2-6.8a4.2 4.2 0 0 1 8.4 0c0 3.2-4.2 6.8-4.2 6.8z"

/** Map tab: the pin drops onto the map, which gives way under it and springs back. */
internal data class MapMotion(val pinY: Float, val pinAlpha: Float, val mapY: Float, val mapScaleY: Float) {
    companion object { val REST = MapMotion(0f, 1f, 0f, 1f) }
}

/** Keyframes of the map tab at progress [a] (0..1 of 900 ms, 1 = at rest). */
internal fun mapMotion(a: Float): MapMotion {
    if (a >= 1f) return MapMotion.REST
    fun seg(from: Float, to: Float) = FastOutSlowInEasing.transform(((a - from) / (to - from)).coerceIn(0f, 1f))
    fun lerp(x: Float, y: Float, t: Float) = x + (y - x) * t
    return when {
        a < 0.47f -> {
            val t = androidx.compose.animation.core.EaseIn.transform(a / 0.47f)
            MapMotion(lerp(-15f, 0f, t), t, 0f, 1f)
        }
        a < 0.64f -> { val t = seg(0.47f, 0.64f); MapMotion(lerp(0f, 2f, t), 1f, lerp(0f, 1.5f, t), lerp(1f, 0.92f, t)) }
        a < 0.80f -> { val t = seg(0.64f, 0.80f); MapMotion(lerp(2f, -1.5f, t), 1f, lerp(1.5f, -1f, t), lerp(0.92f, 1.02f, t)) }
        else -> { val t = seg(0.80f, 1f); MapMotion(lerp(-1.5f, 0f, t), 1f, lerp(-1f, 0f, t), lerp(1.02f, 1f, t)) }
    }
}

/** Bar height over the tap animation: up, half back down, up again. */
private fun barBounce(x: Float, rest: Boolean): Float = when {
    rest -> 1f
    x < 0.4f -> 0.05f + 0.95f * FastOutSlowInEasing.transform(x / 0.4f)
    x < 0.65f -> 1f - 0.5f * FastOutSlowInEasing.transform((x - 0.4f) / 0.25f)
    else -> 0.5f + 0.5f * FastOutSlowInEasing.transform((x - 0.65f) / 0.35f)
}

/** Covers the app while it is locked (app lock on opening); tapping the ring asks again. */
@Composable
private fun LockCover() {
    val p = P.c
    val ctx = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(p.background).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(84.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .border(1.5.dp, p.gold, androidx.compose.foundation.shape.CircleShape)
                    .clickable {
                        (ctx as? androidx.fragment.app.FragmentActivity)?.let { a ->
                            AppLock.prompt(a, a.getString(R.string.lock_open_title), a.getString(R.string.lock_sub)) { }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.fingerprint, stringResource(R.string.lock_open_title), tint = p.gold, modifier = Modifier.size(40.dp)) }
            Spacer(Modifier.height(16.dp))
            Txt(stringResource(R.string.lock_open_title), size = 18, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Txt(stringResource(R.string.lock_sub), size = 14, color = p.muted)
        }
    }
}
