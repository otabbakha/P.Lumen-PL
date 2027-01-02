package app.plumen.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import app.plumen.domain.BatteryHealth
import app.plumen.domain.CarAlerts
import app.plumen.domain.CarState
import app.plumen.domain.ClimateProgram
import app.plumen.domain.Programs
import app.plumen.weather.WeatherClient
import app.plumen.ui.Chip
import app.plumen.ui.CommandCard
import app.plumen.ui.LastCommandFailed
import app.plumen.ui.ChipFlow
import app.plumen.ui.VehicleImage
import app.plumen.ui.WeatherGlyph
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.plumen.BuildConfig
import app.plumen.R
import app.plumen.api.LoginState
import app.plumen.domain.Powertrain
import app.plumen.domain.Stats
import app.plumen.domain.VehicleStatus
import app.plumen.remote.Command
import app.plumen.remote.RemoteBlock
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.BottomBarSpace
import app.plumen.ui.DotSpinner
import app.plumen.ui.SheetCard
import app.plumen.ui.SheetLine
import app.plumen.ui.ToggleRow
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.FitTxt
import app.plumen.ui.LevelBar
import app.plumen.ui.SectionLabel
import app.plumen.ui.Unfold
import app.plumen.ui.rememberFill
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.RoundAction
import app.plumen.ui.RoundButton
import app.plumen.ui.RoundLook
import app.plumen.ui.RoundRow
import app.plumen.ui.Segmented
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import coil.compose.AsyncImage
import java.io.File

/** Which picture of the car stands on the page. */
private enum class Scene { STANDARD, CHARGING, DRIVING }

private enum class VSheet { VEHICLES, LOCATION, CLIMATE, CHARGING, SERVICE, ALERTS, WEATHER, HEALTH }

@Composable
fun VehicleScreen(vm: MainViewModel, active: Boolean, again: kotlinx.coroutines.flow.Flow<*>, openSettings: (SettingsPage) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val status by vm.status.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val settings0 by vm.settings.collectAsStateWithLifecycle()
    val settings = Regex("lim(\\d+)").find(app.plumen.tmpPage)?.let { settings0.copy(chargeLimit = it.groupValues[1].toInt()) } ?: settings0
    val login by vm.loginState.collectAsStateWithLifecycle()
    val missing by vm.repo.missing.collectAsStateWithLifecycle()
    val hidden = app.plumen.domain.HiddenFunctions.hidden(settings, missing)
    val hold by vm.repo.limitHold.collectAsStateWithLifecycle()
    val charges by vm.charges.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val command by vm.command.collectAsStateWithLifecycle()
    val fault by vm.commandFault.collectAsStateWithLifecycle(null)
    val faultSeen by vm.repo.faultSeen.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val remote by vm.remote.collectAsStateWithLifecycle()
    val maint by vm.maintenance.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val alertsUnread by vm.repo.alertsUnread.collectAsStateWithLifecycle()
    val activeAlerts = alerts.count { it.active }
    val trips by vm.comparableTrips.collectAsStateWithLifecycle()
    val weather by vm.weather.collectAsStateWithLifecycle()
    val here by vm.repo.weatherHere.collectAsStateWithLifecycle()
    val hereTown by vm.repo.hereTown.name.collectAsStateWithLifecycle()
    // The phone's place is only read while this page is seen, and again after some minutes: the weather may be another one by then.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.LaunchedEffect(life, active, settings.weatherOn, settings.weatherHere, settings.termsAccepted) {
        if (active) life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            do { runCatching { vm.repo.refreshHere() }; kotlinx.coroutines.delay(HERE_EVERY_MS) } while (settings.weatherHere)
        }
    }
    var sheet by remember { mutableStateOf<VSheet?>(null) }
    var priced by remember { mutableStateOf<app.plumen.db.Charge?>(null) }
    val ask by vm.repo.priceAsk.collectAsStateWithLifecycle()
    val openReq by vm.openRequest.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(openReq) {
        if (openReq == "location") { sheet = VSheet.LOCATION; vm.consumeOpen() }
        openReq?.removePrefix(app.plumen.sync.Live.PRICE_TAB)?.takeIf { it != openReq }?.toLongOrNull()?.let { priced = vm.repo.chargeOf(it); vm.consumeOpen() }
    }
    priced?.let { c -> ChargeSheet(c, vm, atPrice = true) { priced = null } }

    val due = remember(maint, trips) {
        app.plumen.domain.ServiceDue.of(maint?.km, maint?.days, app.plumen.domain.ServiceDue.kmPerDay(trips, System.currentTimeMillis() / 1000))
    }
    val vehicle = vehicles.firstOrNull { it.id == settings.selectedVehicleId } ?: vehicles.firstOrNull()
    val s = status?.let { r ->
        val pg = app.plumen.tmpPage; val n = System.currentTimeMillis() / 1000
        when {
            pg.startsWith("lade") -> r.copy(charging = true, plugged = true, soc = 54.0, updatedAt = n - 60, chargingMode = "Slow", remainingChargeSec = 5400, chargeTo = null).let {
                when { "care" in pg -> it.copy(chargeTo = 80); "voll" in pg -> it.copy(chargeTo = 100); "nacht" in pg -> it.copy(remainingChargeSec = 0, chargeSpeed = 2.4); "null" in pg -> it.copy(remainingChargeSec = 0); else -> it }
            }
            pg.startsWith("soc") -> r.copy(soc = null, rangeElectricKm = null, charging = false, plugged = false, chargingRate = null, remainingChargeSec = null).let {
                if ("hybrid" in pg) it.copy(powertrain = Powertrain.PLUGIN_HYBRID, fuelLevel = 58.0, rangeFuelKm = 390.0, soh = null) else it
            }
            else -> r
        }
    }
    var tmpClosed by remember { mutableStateOf(false) }
    if (app.plumen.tmpPage.startsWith("proof")) {
        val plan = remember {
            fun t(d: Int, km: Double, kwh: Double, a: Double, b: Double) = app.plumen.db.Trip(vehicleId = "x", startTs = 1_798_000_000L + d * 86400, endTs = 1_798_003_600L + d * 86400, distanceKm = km, kwh = kwh, startSoc = a, endSoc = b)
            val b = t(0, 84.0, 4.1, 90.0, 55.0)
            app.plumen.domain.TripRecalc.Plan(47.0, 47.0, listOf(app.plumen.domain.TripRecalc.Month(java.time.YearMonth.of(2026, 12), listOf(app.plumen.domain.TripRecalc.Change(b, b.copy(kwh = 16.4, reportedOff = true), false)))), 0, 0, proof = true)
        }
        RecalcSheet(app.plumen.ui.RecalcUi(plan), vm)
    }
    // Average power of the charge under way; nothing in its first minutes.
    val kw by androidx.compose.runtime.produceState<Double?>(null, charges, s) {
        val c = charges.firstOrNull { it.endTs == null }
        value = if (s == null || c == null || !s.charging) null else app.plumen.domain.ChargeCalc.runningKw(c, s, System.currentTimeMillis() / 1000, vm.repo.chargeCourse(c).pauses)
    }
    val electric = s?.powertrain != Powertrain.COMBUSTION
    // The last value the car sent, also when its newest answer has none.
    val kept by vm.repo.health.collectAsStateWithLifecycle()
    val unsureCar by vm.unsureCar.collectAsStateWithLifecycle()
    val health = if (settings.demo) s?.soh?.let { BatteryHealth(it, s.updatedAt ?: System.currentTimeMillis() / 1000) } else kept
    val online by vm.online.collectAsStateWithLifecycle()
    // Car buttons need the network; offline they are grey like before setup.
    val ready = remote.block == RemoteBlock.NONE
    val net = online || settings.demo
    val needSetup: () -> Unit = { openSettings(SettingsPage.CONNECTION) }

    val scroll = rememberScrollState()
    app.plumen.ui.ScrollUpOn(again, scroll)
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 8.dp)) {
        // ---- header: logo, name (+ arrow when several vehicles) and state line; right the battery health, below it the weather.
        val badge = health?.takeIf { s != null && electric }
        val weatherLine: @Composable () -> Unit = {
            if (settings.weatherOn) {
                // Weather where the phone is, otherwise of the chosen town (not the car).
                val mine = settings.weatherHere && !here.failed
                val w = if (mine) here.weather else weather?.takeIf { settings.weatherPlace.isNotEmpty() }
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { sheet = VSheet.WEATHER }.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (w != null) WeatherGlyph(w.code, w.day, size = 28.dp, description = stringResource(R.string.weather))
                    else Icon(Ic.cloud, stringResource(R.string.weather), tint = p.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    val place = if (mine) hereTown ?: stringResource(R.string.weather_here) else settings.weatherPlace.ifEmpty { stringResource(R.string.weather_choose_place) }
                    Txt(listOfNotNull(w?.let { WeatherClient.format(it.tempC, settings.fahrenheit) }, place).joinToString(" · "), size = 13, color = p.muted, maxLines = 1, modifier = Modifier.widthIn(max = 150.dp))
                }
            }
        }
        val (dot, state) = when {
            s == null -> p.dim to stringResource(R.string.state_unknown)
            else -> s.state().let { st ->
                val c = when (st) { CarState.CHARGING -> p.blue; CarState.DRIVING, CarState.IGNITION_ON -> p.gold; else -> p.green }
                c to stringResource(st.text)
            }
        }
        val offline = !online && !settings.demo
        // Signed in, but no car is known: a card says why and what to do, instead of an empty car.
        val lookup by vm.repo.carLookup.collectAsStateWithLifecycle()
        val noCar = if (settings.demo || login != LoginState.OK || s != null || vehicles.isNotEmpty()) null else app.plumen.domain.CarLookup.problem(lookup, refreshing)
        VehicleHeader(
            // The demo is nobody's car: no brand above it, also when a logo is kept from a real account.
            logo = settings.logoPath.takeIf { it.isNotEmpty() && !settings.demo }?.let { File(it.substringBefore("?")) },
            brand = if (settings.demo) "" else vm.repo.auth.brand.label,
            name = vehicle?.label ?: stringResource(R.string.app_name),
            state = if (offline) stringResource(R.string.offline_since, (s?.fetchedAt ?: s?.updatedAt)?.let { Fmt.time(it) } ?: "–")
                else if (noCar != null) ""
                else if (refreshing) stringResource(R.string.updating)
                else (if (settings.demo) stringResource(R.string.demo) + " · " else "") +
                    listOfNotNull(state, Fmt.updated(s?.updatedAt ?: s?.fetchedAt, stringResource(R.string.updated_now)) { ctx.getString(R.string.updated_ago, it) }).joinToString(" · "),
            dot = dot.takeIf { !offline },
            health = badge,
            onVehicles = if (vehicles.size > 1) ({ sheet = VSheet.VEHICLES }) else null,
            onHealth = { sheet = VSheet.HEALTH },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            // ---- range directly under the state line (no empty space above the car)
            Column(Modifier.weight(1f)) {
                if (s != null) {
                    val cap = vm.repo.capacityKwh
                    // The time only decides which trips are recent enough: by the day is enough.
                    val own = if (electric) remember(trips, s.soc, cap, s.outsideTemp, java.time.LocalDate.now(Stats.zone)) {
                        Stats.ownRange(trips, s.soc, cap, s.outsideTemp, System.currentTimeMillis() / 1000)?.first
                    } else null
                    Spacer(Modifier.height(10.dp))
                    // The own calculation is the large number, what the car shows stands below. Without one, only the car's.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(stringResource(R.string.range).uppercase(), size = 12, color = p.dim, weight = FontWeight.SemiBold, letter = 1f)
                        Spacer(Modifier.width(6.dp))
                        Icon(if (own != null) Ic.road else if (s.powertrain == Powertrain.PLUGIN_HYBRID && s.rangeElectricKm == null && s.rangeFuelKm != null) Ic.fuel else Ic.cockpit, null, tint = p.muted, modifier = Modifier.size(20.dp))
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Txt(Fmt.dist(own ?: s.rangeTotalKm), size = 34, weight = FontWeight.SemiBold, letter = -1f)
                        if ((own ?: s.rangeTotalKm) != null) Txt(" " + app.plumen.data.Units.distance.short, size = 14, color = p.muted, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    if (own != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.cockpit, null, tint = p.muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Txt(stringResource(R.string.range_display) + " " + Fmt.km(s.rangeTotalKm), size = 13, color = p.muted, maxLines = 1)
                    }
                }
            }
            Column(Modifier.padding(top = 6.dp), horizontalAlignment = Alignment.End) { weatherLine() }
        }

        if (login != LoginState.OK && s == null) {
            Spacer(Modifier.height(40.dp))
            ConnectCard(login == LoginState.EXPIRED, vm.repo.auth.chosenBrand.appName, onDemo = { vm.setDemo(true) }) { openSettings(SettingsPage.CONNECTION) }
            return@Column
        }
        noCar?.let { why ->
            Spacer(Modifier.height(24.dp))
            NoCarCard(why, vm.repo.auth.brand.label, refreshing, onRetry = { vm.refresh() }) { openSettings(SettingsPage.CONNECTION) }
            return@Column
        }
        if (login == LoginState.EXPIRED) {
            Spacer(Modifier.height(12.dp))
            ListRow(Ic.alert, stringResource(R.string.login_expired), sub = stringResource(R.string.login_expired_sub), valueColor = p.red) {
                openSettings(SettingsPage.CONNECTION)
            }
        }

        // ---- vehicle image, trimmed, from screen edge to screen edge; its bottom edge sits in the
        // middle of the level bar below, so the bar stands "in the picture".
        val pictures = vehicle?.pictures.orEmpty()
        val plugged = s?.connected == true
        val barHalf = when {
            s == null -> 0.dp
            s.powertrain != Powertrain.COMBUSTION && s.soc != null -> if (settings.chargeLimit > 0) 10.dp else 5.dp
            else -> 5.dp
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().layout { m, c ->
                val extra = 16.dp.roundToPx() // the screen's side padding, both sides
                val w = c.maxWidth + extra
                val pl = m.measure(c.copy(minWidth = w, maxWidth = w))
                val h = (pl.height - barHalf.roundToPx()).coerceAtLeast(0)
                layout(c.maxWidth, h) { pl.place(-extra / 2, 0) }
            },
        ) {
            if (pictures.isNotEmpty()) {
                // A report from the road counts only for a while, also when no new one comes.
                val driving by androidx.compose.runtime.produceState(s?.state() == CarState.DRIVING, s) {
                    while (true) { value = s?.state() == CarState.DRIVING; if (!value) break; kotlinx.coroutines.delay(30_000) }
                }
                val standard = settings.imageIndex.coerceIn(0, pictures.size - 1)
                val now = when {
                    // First: the cable state can lag behind when the car drives off.
                    driving && settings.driveImageIndex in pictures.indices -> Scene.DRIVING to settings.driveImageIndex
                    plugged && !driving && settings.chargeImageIndex in pictures.indices -> Scene.CHARGING to settings.chargeImageIndex
                    else -> Scene.STANDARD to standard
                }
                val ms = if (app.plumen.ui.rememberAnimationsOff()) 0 else 600
                AnimatedContent(
                    now, contentAlignment = Alignment.BottomCenter, label = "scene",
                    transitionSpec = { (fadeIn(tween(ms)) + scaleIn(tween(ms), 0.97f)) togetherWith fadeOut(tween(ms)) using SizeTransform(clip = false) { _, _ -> tween(ms) } },
                ) { (scene, i) ->
                    val url = pictures.getOrNull(i) ?: return@AnimatedContent
                    val name = stringResource(R.string.vehicle_image)
                    when (scene) {
                        Scene.CHARGING -> VehicleImage(
                            url, name, sharp = true, plugged = true, charging = s?.charging == true, dc = s?.dcCharging == true, rate = s?.chargingRate,
                            portX = settings.chargePortX, portY = settings.chargePortY, flap = remember(settings.chargeFlap) { app.plumen.ui.parseFlap(settings.chargeFlap) },
                        )
                        Scene.DRIVING -> VehicleImage(url, name, sharp = true, driving = driving, wheels = remember(settings.driveWheels) { app.plumen.domain.Wheel.parse(settings.driveWheels) }, visible = active, turned = settings.driveTurned)
                        Scene.STANDARD -> VehicleImage(url, name, sharp = true)
                    }
                }
            } else {
                Icon(Ic.car, stringResource(R.string.vehicle_image), tint = p.vehicleLine, modifier = Modifier.size(150.dp).align(Alignment.Center))
            }
        }

        // No battery level for days: a card says why, until it is closed; then the line below the car asks for it again.
        val noLevel by vm.repo.noLevel.collectAsStateWithLifecycle()
        val missing = app.plumen.domain.NoLevel(0, 9, closed = tmpClosed).takeIf { s != null && s.soc == null }
        if (s != null) LevelBlock(s, settings.chargeLimit, kw, if (missing != null) ({ tmpClosed = false }) else null)
        if (missing?.closed == false && command == null) {
            NoLevelCard(if ("lang" in app.plumen.tmpPage) "MyCitroën" else "MyPeugeot", s?.powertrain == Powertrain.PLUGIN_HYBRID) { tmpClosed = true }
        }

        // ---- round actions (kept separate, below the card)
        Spacer(Modifier.height(20.dp))
        // Remote buttons are greyed out until remote control works (set up, logged in, not rejected).
        // Refreshing is pull-down only. Optional functions appear only when the vehicle has them
        // (doors: it reports a lock state; horn/lights: until it refuses them).
        val climateOff = stringResource(R.string.action_climate); val climateOn = stringResource(R.string.action_climate_running)
        val charge = stringResource(R.string.action_charge); val charges = stringResource(R.string.state_charging)
        val wake = stringResource(R.string.action_wake); val horn = stringResource(R.string.action_horn); val lights = stringResource(R.string.action_lights)
        val shut = stringResource(R.string.action_locked_short); val open = stringResource(R.string.action_unlocked_short)
        val actions = buildList<RoundButton> {
            fun button(vararg words: String, show: @Composable (RoundLook) -> Unit) = add(RoundButton(words.toList(), show))
            if (electric) {
                val on = s?.preconditioning == true
                button(climateOn, climateOff) { RoundAction(Ic.fan, if (on) climateOn else climateOff, it, selected = on, enabled = ready && net, busy = busy == Command.CLIMATE_ON || busy == Command.CLIMATE_OFF, blocked = busy != null, anim = app.plumen.ui.ActionAnim.SPIN) {
                    vm.send(if (on) Command.CLIMATE_OFF else Command.CLIMATE_ON)
                } }
                val charging = s?.charging == true
                button(charges, charge) { RoundAction(Ic.bolt, if (charging) charges else charge, it, selected = charging, enabled = ready && net && (s?.plugged == true || charging), busy = busy == Command.CHARGE_START || busy == Command.CHARGE_STOP, blocked = busy != null, anim = app.plumen.ui.ActionAnim.BREATHE) {
                    vm.send(if (charging) Command.CHARGE_STOP else Command.CHARGE_START)
                } }
                button(wake) { RoundAction(Ic.remote, wake, it, enabled = ready && net, busy = busy == Command.WAKE, blocked = busy != null, anim = app.plumen.ui.ActionAnim.RISE) { vm.send(Command.WAKE) } }
            }
            if (s?.doorsLocked != null && "DOORS" !in hidden) {
                val locked = s.doorsLocked == true
                button(shut, open) { RoundAction(if (locked) Ic.lock else Ic.unlock, if (locked) shut else open, it, spoken = stringResource(if (locked) R.string.action_locked else R.string.action_unlocked), selected = !locked, enabled = ready && net, busy = busy == Command.LOCK || busy == Command.UNLOCK, blocked = busy != null) {
                    vm.send(if (locked) Command.UNLOCK else Command.LOCK)
                } }
            }
            if (s != null && "HORN" !in hidden) button(horn) { RoundAction(Ic.horn, horn, it, enabled = ready && net, busy = busy == Command.HORN, blocked = busy != null, anim = app.plumen.ui.ActionAnim.SOUND) { vm.send(Command.HORN) } }
            if (s != null && "LIGHTS" !in hidden) button(lights) { RoundAction(Ic.lights, lights, it, enabled = ready && net, busy = busy == Command.LIGHTS, blocked = busy != null, anim = app.plumen.ui.ActionAnim.BEAM) { vm.send(Command.LIGHTS) } }
        }
        RoundRow(actions)
        // How far the last command is, so a tap never looks like nothing happened.
        command?.let { c ->
            CommandCard(c, canSend = ready && net, onRetry = { vm.retryCommand() }, onClimateOff = { vm.send(Command.CLIMATE_OFF) }, onClose = { vm.closeCommand(c.id) })
        }
        val failed = fault?.takeIf { command == null && ready && it.atMs != faultSeen }
        failed?.let { f ->
            LastCommandFailed(f, onClose = { vm.closeFault(f) })
        }
        ask?.takeIf { it.onPage && settings.askPrice }?.let { a ->
            PriceAskCard(a, onClose = { vm.closePriceAsk(a) }, onOther = { vm.requestOpen(app.plumen.sync.Live.PRICE_TAB + a.startTs) }) { vm.answerPrice(a, it) }
        }
        if (BuildConfig.PLAY) {
            val newest by vm.playUpdate.card.collectAsStateWithLifecycle()
            // One thing at a time: a question or a failed command goes first.
            newest?.takeIf { settings.autoUpdate && !settings.demo && command == null && failed == null && ask == null }?.let { PlayUpdateCard(it) { vm.playUpdate.close() } }
        } else {
            val playTest by vm.playTest.collectAsStateWithLifecycle()
            val playCard by vm.playCard.collectAsStateWithLifecycle()
            var joining by remember { mutableStateOf(false) }
            if (playTest != null && playCard && !settings.demo && command == null && failed == null && ask == null) PlayTestCard({ vm.playTestLater() }) { joining = true }
            playTest?.takeIf { joining }?.let { PlayTestSheet(vm, it) { joining = false } }
        }
        if (remote.block != RemoteBlock.NONE && login == LoginState.OK) {
            Spacer(Modifier.height(8.dp))
            Txt(
                stringResource(if (remote.block == RemoteBlock.REJECTED) R.string.remote_rejected_hint else R.string.remote_setup_hint),
                size = 12, color = p.dim, modifier = Modifier.fillMaxWidth().clickable(onClick = needSetup).padding(4.dp),
            )
        }

        // ---- quiet list; rows with › open a sheet
        Spacer(Modifier.height(18.dp))
        Card(padding = 8.dp) {
            // Seen from Home (Settings › Navigation and map › My places): null when Home is not set.
            val places by vm.places.collectAsStateWithLifecycle()
            val atHome = app.plumen.domain.MyPlaces.atHome(app.plumen.domain.MyPlaces.home(places), s?.latitude, s?.longitude)
            if (s?.latitude != null) {
                // Only a name that is on the phone already: nothing is asked for it here.
                val about = remember(unsureCar) { unsureCar?.let { app.plumen.ui.Places.saved(ctx, it.lat, it.lon) }?.let(app.plumen.domain.DayPlan::aboutTown) }
                ListRow(Ic.pin, stringResource(R.string.row_location), value = about ?: stringResource(if (atHome == true) R.string.place_home else R.string.show)) { sheet = VSheet.LOCATION }
                Divider()
            }
            if (electric) {
                val programs = app.plumen.domain.StatusParser.activePrograms(s?.programsJson)
                ListRow(Ic.clock, stringResource(R.string.row_climate_schedule), value = if (programs > 0) stringResource(R.string.n_active, programs) else stringResource(R.string.off)) { sheet = VSheet.CLIMATE }
                val quiet by vm.repo.climateQuiet.collectAsStateWithLifecycle()
                var now by remember { mutableStateOf(System.currentTimeMillis() / 1000) }
                androidx.compose.runtime.LaunchedEffect(active) { while (active) { now = System.currentTimeMillis() / 1000; kotlinx.coroutines.delay(60_000) } }
                val hint = remember(s, weather, settings.weatherOn, settings.demo, quiet, now) {
                    val forecast = if (settings.demo) app.plumen.domain.DemoData.forecast(now) else weather
                    app.plumen.domain.ClimateHint.of(
                        Programs.parse(s?.programsJson), forecast.takeIf { settings.weatherOn }, s?.latitude, s?.longitude,
                        now, app.plumen.domain.Stats.zone, quiet,
                    )
                }
                ClimateHintCard(hint, settings.fahrenheit, onKeep = vm::keepClimateOn, onOpen = { sheet = VSheet.CLIMATE })
                Divider()
                ListRow(Ic.plug, stringResource(R.string.row_charging), value = if (settings.chargeLimit > 0) stringResource(R.string.limit_value, settings.chargeLimit) else stringResource(R.string.no_limit)) { sheet = VSheet.CHARGING }
                Divider()
            }
            ListRow(
                Ic.wrench, stringResource(R.string.row_service),
                value = maint?.let { m -> listOfNotNull(m.km?.let { Fmt.km(it) }, m.days?.let { daysText(it.toInt()) }).joinToString(" · ") }?.ifEmpty { null } ?: "–",
                valueColor = serviceColor(due?.left),
            ) { sheet = VSheet.SERVICE }
            Divider()
            ListRow(Ic.alert, stringResource(R.string.row_alerts), value = activeAlerts.let { if (it == 0 && alertsUnread) "–" else if (it == 0) stringResource(R.string.none) else it.toString() }, valueColor = if (activeAlerts == 0) p.muted else p.red) { sheet = VSheet.ALERTS }
            Divider()
            ListRow(Ic.gauge, stringResource(R.string.row_odometer), value = Fmt.km(s?.odometerKm), chevron = false)
            // With a value it stands at the top.
            if (s != null && electric && health == null) {
                Divider()
                ListRow(Ic.batteryHeart, stringResource(R.string.row_battery_health), value = stringResource(R.string.soh_none)) { sheet = VSheet.HEALTH }
            }
        }
        Spacer(Modifier.height(10.dp))
        Txt(stringResource(R.string.unofficial), size = 11, color = p.dim, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
        BottomBarSpace()
    }

    when (sheet) {
        VSheet.VEHICLES -> Sheet(stringResource(R.string.switch_vehicle), { sheet = null }) {
            SheetCard {
                vehicles.forEach { v ->
                    row {
                        ListRow(Ic.car, v.label, sub = v.vin.takeLast(6).padStart(9, '•'), value = if (v.id == settings.selectedVehicleId) stringResource(R.string.selected) else null, chevron = false) {
                            vm.selectVehicle(v.id); sheet = null
                        }
                    }
                }
            }
        }
        VSheet.LOCATION -> Sheet(stringResource(R.string.row_location), { sheet = null }) {
            SheetCard {
                row { SheetLine(stringResource(R.string.coordinates), (if (unsureCar != null) "≈ " else "") + "${Fmt.n(s?.latitude, 5)}, ${Fmt.n(s?.longitude, 5)}", icon = Ic.pin) }
                s?.altitude?.let { alt -> row { SheetLine(stringResource(R.string.altitude), Fmt.n(alt) + " m", icon = Ic.mountain) } }
            }
            if (unsureCar != null) DrivenOnNote(Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp))
            Spacer(Modifier.height(14.dp))
            PButton(stringResource(R.string.open_in_maps), Modifier.fillMaxWidth(), icon = Ic.pin) {
                val uri = Uri.parse("geo:${s?.latitude},${s?.longitude}?q=${s?.latitude},${s?.longitude}")
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }
        }
        VSheet.CLIMATE -> Sheet(stringResource(R.string.row_climate_schedule), { sheet = null }) {
            ProgramsEditor(
                saved = Programs.parse(s?.programsJson), ready = ready, busy = busy == Command.PROGRAMS,
                onSetup = { sheet = null; needSetup() },
            ) { list -> vm.savePrograms(Programs.toJson(list)) { } }
        }
        VSheet.WEATHER -> Sheet(stringResource(R.string.weather), { sheet = null }) {
            WeatherSettings(vm, settings)
        }
        VSheet.CHARGING -> Sheet(stringResource(R.string.row_charging), { sheet = null }) {
            // The car reports "PT0S" (00:00) even when nothing is set, so only a real time counts as on.
            // While the charge limit holds, the car has another start time: show the user's own setting.
            val delayed = hold?.delayed ?: settings.delayedStart ?: app.plumen.remote.RemoteControl.hasDelayedTime(s)
            val limit = settings.chargeLimit
            val times = s?.chargeTimes(limit).orEmpty()
            if (times.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    times.forEachIndexed { i, t ->
                        BigTime(if (t.level < 100) stringResource(R.string.limit_at, t.level) else stringResource(R.string.full_at), Fmt.clock(t), if (t.level == limit) p.active else p.text, i > 0, Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            s?.soc?.let { soc ->
                LevelBar(rememberFill((soc / 100).toFloat()), p.green, marker = if (limit > 0) limit / 100f else null)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Txt(Fmt.pct(soc), size = 12, color = p.muted, modifier = Modifier.weight(1f))
                    if (limit > 0) Txt(stringResource(R.string.limit_value, limit), size = 12, color = p.active)
                }
                Spacer(Modifier.height(14.dp))
            }
            val (dh, dm) = hold?.let { h -> (h.hour ?: 23) to (h.minute ?: 0) } ?: app.plumen.remote.RemoteControl.delayedTime(s)
            var pickDelayed by remember { mutableStateOf(false) }
            if (pickDelayed) {
                app.plumen.ui.TimeWheelDialog(stringResource(R.string.start_time), dh, dm, onDismiss = { pickDelayed = false }) { h, m, _ ->
                    pickDelayed = false; vm.setDelayedTime(h, m)
                }
            }
            var limitOpen by remember { mutableStateOf(false) }
            val sending = busy == Command.CHARGE_START || busy == Command.CHARGE_STOP
            SheetCard {
                row {
                    // State, type and speed in one line. The car reports the speed as range per hour, not as power.
                    val on = s?.charging == true
                    val state = stringResource(if (on) R.string.state_charging else if (s?.cable == true) R.string.state_plugged else R.string.not_plugged)
                    ChargingRow(
                        listOfNotNull(state, s?.chargingType.takeIf { on }).joinToString(" · "),
                        listOfNotNull(s?.chargingRate?.takeIf { on }?.let { Fmt.speed(it) }, kw?.let { Fmt.aboutKw(it) }), dimmed = s?.connected != true,
                    )
                }
                row {
                    Column {
                        ListRow(Ic.flag, stringResource(R.string.charge_limit), value = if (limit > 0) "$limit %" else stringResource(R.string.off)) { limitOpen = !limitOpen }
                        Unfold(limitOpen) {
                            app.plumen.ui.LimitSlider(stringResource(R.string.charge_limit), limit) { v -> vm.update { it.copy(chargeLimit = v) } }
                            Spacer(Modifier.height(6.dp))
                            Txt(stringResource(R.string.charge_limit_hint), size = 12, color = p.dim)
                            Spacer(Modifier.height(6.dp))
                            Txt(stringResource(R.string.charge_limit_phones), size = 12, color = p.dim)
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
                row {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.clock, null, tint = p.muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(14.dp))
                        Txt(stringResource(R.string.delayed_start), size = 15, modifier = Modifier.weight(1f))
                        if (sending) { DotSpinner(18.dp, p.gold); Spacer(Modifier.width(10.dp)) }
                        if (delayed) {
                            val shape = RoundedCornerShape(12.dp)
                            Box(
                                Modifier.heightIn(min = 40.dp).clip(shape).background(p.surface).border(1.5.dp, p.active, shape)
                                    .clickable(onClickLabel = stringResource(R.string.start_time), role = androidx.compose.ui.semantics.Role.Button) { if (ready) pickDelayed = true else needSetup() }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) { Txt("%02d:%02d".format(java.util.Locale.ROOT, dh, dm), size = 14, weight = FontWeight.SemiBold, color = p.active) }
                            Spacer(Modifier.width(10.dp))
                        }
                        app.plumen.ui.PSwitch(delayed) { on -> if (ready) vm.setDelayedStart(on) else needSetup() }
                    }
                }
            }
        }
        VSheet.SERVICE -> Sheet(stringResource(R.string.row_service), { sheet = null }) {
            val capacity by vm.repo.capacity.collectAsStateWithLifecycle()
            var capacityOpen by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Txt(stringResource(if (due?.overdue == true) R.string.service_overdue else R.string.service_next), size = 13, color = p.muted)
                val days = due?.days?.toInt()
                FitTxt(
                    when {
                        due == null -> "–"
                        due.kmFirst -> Fmt.km(due.km?.let { kotlin.math.abs(it) })
                        due.overdue -> daysText(kotlin.math.abs(days ?: 0))
                        else -> daysText(days ?: 0, after = true)
                    },
                    size = 34, weight = FontWeight.SemiBold, at = Alignment.CenterStart, modifier = Modifier.fillMaxWidth(),
                )
                if (due != null && !due.overdue && due.km != null && days != null) Txt(
                    stringResource(R.string.service_or, if (due.kmFirst) daysText(days, after = true) else Fmt.km(due.km)), size = 13, color = p.dim,
                )
            }
            val unknown by androidx.compose.runtime.produceState(false, maint) { value = vm.repo.serviceNotReported() }
            if (due == null && unknown) Txt(stringResource(R.string.service_unknown), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            if (due != null) {
                Spacer(Modifier.height(12.dp))
                LevelBar(rememberFill((due.left / SERVICE_BAR_KM).toFloat().coerceIn(0f, 1f)), serviceColor(due.left, p.silver))
            }
            val b12 = s?.battery12v; val adBlue = s?.adBlueKm
            if (electric || b12 != null || adBlue != null) {
                Spacer(Modifier.height(16.dp))
                SectionLabel(stringResource(R.string.service_also))
                SheetCard {
                    if (electric) row { CapacityRow(settings.batteryKwh, capacity) { capacityOpen = true } }
                    if (b12 != null) row { SheetLine(stringResource(R.string.battery_12v), if (s.volts12v) Fmt.n(b12, 1) + " V" else Fmt.pct(b12), icon = Ic.battery12v) }
                    if (adBlue != null) row { SheetLine(stringResource(R.string.adblue), Fmt.km(adBlue), icon = Ic.fuel) }
                }
            }
            val log by vm.serviceLog.collectAsStateWithLifecycle()
            val reset by vm.serviceReset.collectAsStateWithLifecycle()
            val vid = settings.selectedVehicleId
            if (vid.isNotEmpty()) androidx.compose.runtime.key(vid) {
                ServiceLogPart(log, reset, s?.powertrain, s?.odometerKm, trips, { vm.saveService(vid, it) }, { vm.deleteService(vid, it) }, { vm.answerServiceReset(vid) })
            }
            if (capacityOpen) CapacitySheet(settings.batteryKwh, capacity) { capacityOpen = false }
        }
        VSheet.HEALTH -> {
            val shown = health
            if (shown == null) HealthMissingSheet { sheet = null }
            else {
                val years by vm.repo.carYears.collectAsStateWithLifecycle()
                HealthDialog(shown, years, onYears = { vm.setCarYears(it) }) { sheet = null }
            }
        }
        VSheet.ALERTS -> Sheet(stringResource(R.string.row_alerts), { sheet = null }) {
            if (alertsUnread) Txt(stringResource(R.string.alerts_unread), color = p.muted, modifier = Modifier.padding(bottom = if (alerts.isEmpty()) 0.dp else 12.dp))
            else if (alerts.isEmpty()) Txt(stringResource(R.string.no_alerts_today), color = p.muted)
            if (alerts.isNotEmpty()) SheetCard {
                alerts.forEach { a ->
                    row {
                        val name = CarAlerts.name(a.type)?.let { stringResource(it) } ?: CarAlerts.plain(a.text)
                        val over = if (a.active) null else stringResource(R.string.alert_over)
                        ListRow(Ic.alert, name, sub = listOfNotNull(a.since?.let { Fmt.dateTime(it) }, over).joinToString(" · ").ifEmpty { null }, chevron = false)
                    }
                }
            }
        }
        null -> Unit
    }
}

/** Logo, name and state line, the battery health on the right. [dot] is null while offline, [onVehicles] with only one vehicle. */
@Composable
internal fun VehicleHeader(
    logo: File?, brand: String, name: String, state: String, dot: Color?, health: BatteryHealth?,
    onVehicles: (() -> Unit)?, onHealth: () -> Unit,
) {
    val p = P.c
    Row(Modifier.fillMaxWidth().padding(top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        if (logo != null) {
            AsyncImage(logo, null, Modifier.size(40.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f).then(if (onVehicles != null) Modifier.clickable(onClick = onVehicles) else Modifier)) {
            if (logo == null && brand.isNotEmpty()) Txt(brand.uppercase(), size = 11, color = p.dim, weight = FontWeight.SemiBold, letter = 2f, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(name, size = 26, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (onVehicles != null) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Ic.down, stringResource(R.string.switch_vehicle), tint = p.muted, modifier = Modifier.size(18.dp))
                }
            }
            if (state.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                if (dot == null) Icon(Ic.cloudOff, null, tint = p.muted, modifier = Modifier.size(15.dp))
                else Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(6.dp))
                FitTxt(state, size = 13, color = p.muted, at = Alignment.CenterStart)
            }
        }
        if (health != null) {
            Spacer(Modifier.width(10.dp))
            HealthBadge(health, onHealth)
        }
    }
}

/** Distance to the service from which its bar is full. */
private const val SERVICE_BAR_KM = 10_000.0

/** State of the charge and, on the right, its speed and power: in one line, or one below the other when the state would be cut. */
@Composable
private fun ChargingRow(title: String, values: List<String>, dimmed: Boolean) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val line = values.joinToString(" · ")
        val fits = remember(title, line, maxWidth, density, style) {
            fun px(text: String, sp: Int) = measurer.measure(text, style.copy(fontSize = sp.sp), maxLines = 1, softWrap = false).size.width
            // Beside them: the icon with its gap and some room between the two texts.
            px(title, 15) + px(line, 14) + with(density) { 46.dp.toPx() } <= constraints.maxWidth
        }
        ListRow(
            Ic.plug, title, value = (if (fits) line else values.joinToString("\n")).ifEmpty { null }, valueColor = P.c.green, valueLines = values.size.coerceAtLeast(1),
            chevron = false, dimmed = dimmed,
        )
    }
}

/** A time to read at a glance, with its name above. */
@Composable
private fun BigTime(label: String, time: String, color: Color, end: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        Txt(label, size = 13, color = P.c.muted, maxLines = 1)
        FitTxt(time, size = 34, color = color, weight = FontWeight.SemiBold, at = if (end) Alignment.CenterEnd else Alignment.CenterStart, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * Level bars directly under the car (the tyres stand on the first one). Below, as in the dashboard:
 * level, outside temperature, state and the charge limit.
 */
@Composable
private fun LevelBlock(s: VehicleStatus, limit: Int, kw: Double?, onNoLevel: (() -> Unit)?) {
    val p = P.c
    val ctx = LocalContext.current
    val state = stringResource(s.state().text)
    val temp = s.outsideTemp?.let { Fmt.n(it, 1) to "°C" }
    if (s.powertrain != Powertrain.COMBUSTION && s.soc != null) {
        val color = if (s.charging) p.blue else p.green
        LevelBar((s.soc / 100).toFloat(), color, marker = if (limit > 0) limit / 100f else null)
        Spacer(Modifier.height(if (limit > 0) 5.dp else 10.dp))
        InfoRow(stringResource(R.string.battery), Fmt.n(s.soc), "%", color, temp, state, if (limit > 0) "$limit" else null)
        if (s.charging) {
            // Breaks only between the values, never inside one.
            val line = buildList {
                kw?.let { add(Fmt.aboutKw(it)) }
                s.chargeTimes(limit).forEach { add(Fmt.chargeAt(ctx, it)) }
            }.joinToString("\u00a0· ") { it.replace(' ', '\u00a0') }
            if (line.isNotEmpty()) { Spacer(Modifier.height(4.dp)); Txt(line, size = 12, color = p.blue) }
        }
        Spacer(Modifier.height(12.dp))
    }
    if (onNoLevel != null) {
        val why = stringResource(R.string.no_level_why)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = why, role = androidx.compose.ui.semantics.Role.Button, onClick = onNoLevel), contentAlignment = Alignment.CenterStart) {
            InfoRow(stringResource(R.string.battery), "–", null, p.muted, temp, state, null, why)
        }
        Spacer(Modifier.height(12.dp))
    }
    if (s.powertrain != Powertrain.ELECTRIC && s.fuelLevel != null) {
        LevelBar((s.fuelLevel / 100).toFloat(), p.yellow)
        Spacer(Modifier.height(10.dp))
        // The plug-in hybrid shows temperature and state once, in the battery row.
        val first = s.powertrain == Powertrain.COMBUSTION
        InfoRow(stringResource(R.string.fuel), Fmt.n(s.fuelLevel), "%", p.yellow, if (first) temp else null, if (first) state else null, null)
        Spacer(Modifier.height(12.dp))
    }
}

/** One value of the row under the level bar; [unit] is shown smaller behind it. */
private class InfoItem(val label: String, val value: String, val unit: String? = null, val color: Color? = null, val asks: String? = null)

/**
 * "Battery 65 % · Outside 4,0 °C · Status plugged in … Limit 90 %": the labels on one line, the
 * values below on one line and in one size. When they do not fit (long state, large system font),
 * all values get smaller together.
 */
@Composable
private fun InfoRow(label: String, value: String, unit: String?, color: Color, temp: Pair<String, String>?, state: String?, limit: String?, asks: String? = null) {
    val left = listOfNotNull(
        InfoItem(label, value, unit, color, asks),
        temp?.let { InfoItem(stringResource(R.string.outside), it.first, it.second) },
        state?.let { InfoItem(stringResource(R.string.status), it) },
    )
    val right = limit?.let { InfoItem(stringResource(R.string.charge_limit_short), it, "%") }
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val all = left + listOfNotNull(right)
        val size = remember(all.map { listOf(it.label, it.value, it.unit) }, maxWidth, density, style) {
            fun px(text: String, sp: Int, weight: FontWeight = FontWeight.Normal) =
                measurer.measure(text, style.copy(fontSize = sp.sp, fontWeight = weight), maxLines = 1, softWrap = false).size.width
            val free = with(density) { (maxWidth - INFO_GAP * (all.size - 1)).toPx() }
            INFO_SIZES.firstOrNull { sp ->
                all.sumOf { maxOf(px(it.label, 12), px(it.value, sp, FontWeight.SemiBold) + (it.unit?.let { u -> px(" $u", 13) } ?: 0)) } <= free
            } ?: INFO_SIZES.last
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(INFO_GAP)) { left.forEach { InfoCell(it, size) } }
            if (right != null) {
                Spacer(Modifier.width(INFO_GAP))
                InfoCell(right, size, end = true)
            }
        }
    }
}

private val INFO_GAP = 16.dp
private val INFO_SIZES = 24 downTo 14

@Composable
private fun InfoCell(item: InfoItem, size: Int, end: Boolean = false) {
    val p = P.c
    Column(horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        Txt(item.label, size = 12, color = p.muted, maxLines = 1)
        Row {
            Txt(item.value, size = size, weight = FontWeight.SemiBold, color = item.color ?: p.text, maxLines = 1, modifier = Modifier.alignByBaseline())
            if (item.unit != null) Txt(" ${item.unit}", size = 13, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
            if (item.asks != null) Icon(Ic.info, item.asks, tint = p.muted, modifier = Modifier.align(Alignment.CenterVertically).padding(start = 5.dp).size(15.dp))
        }
    }
}

/** The car answers, but sends no battery level. [appName]: the app of the brand, where to look for it. */
@Composable
internal fun NoLevelCard(appName: String, hybrid: Boolean, onClose: () -> Unit) {
    val p = P.c
    app.plumen.ui.Dismissible("no level", true, onClose) { close ->
        Card(Modifier.padding(top = 4.dp), padding = 14.dp) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Ic.info, null, tint = p.muted, modifier = Modifier.padding(top = 1.dp).size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(stringResource(R.string.no_level_title), size = 15, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Txt(stringResource(if (hybrid) R.string.no_level_text_hybrid else R.string.no_level_text, appName), size = 13, color = p.muted)
                }
                Spacer(Modifier.width(10.dp))
                app.plumen.ui.CloseButton(close)
            }
        }
    }
}

/** Signed in without a car: the account has none, or loading it failed. Same words as in the setup. */
@Composable
internal fun NoCarCard(why: app.plumen.domain.CarLookup.Problem, brand: String, busy: Boolean, onRetry: () -> Unit, onSignIn: () -> Unit) {
    val p = P.c
    val none = why == app.plumen.domain.CarLookup.Problem.NONE
    Card {
        Icon(Ic.noCar, null, tint = p.active, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(12.dp))
        Txt(stringResource(if (none) R.string.st_e_none else R.string.st_e_car), size = 18, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Txt(if (none) stringResource(R.string.st_e_none_text, brand) else stringResource(R.string.st_e_car_text), size = 14, color = p.muted)
        if (none) Txt(stringResource(R.string.st_e_none_other), size = 14, color = p.muted, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(14.dp))
        PButton(stringResource(R.string.try_again), Modifier.fillMaxWidth(), busy = busy, main = true, onClick = onRetry)
        if (none) {
            Spacer(Modifier.height(8.dp))
            PButton(stringResource(R.string.st_signin_again), Modifier.fillMaxWidth(), onClick = onSignIn)
        }
    }
}

@Composable
private fun ConnectCard(expired: Boolean, appName: String, onDemo: () -> Unit, onClick: () -> Unit) {
    Card {
        Icon(painterResource(R.drawable.logo_mark), null, tint = P.c.text, modifier = Modifier.size(88.dp).align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(14.dp))
        Txt(stringResource(if (expired) R.string.login_expired else R.string.connect_title), size = 18, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Txt(stringResource(R.string.connect_text, appName), size = 14, color = P.c.muted)
        Spacer(Modifier.height(14.dp))
        PButton(stringResource(R.string.connect_button), Modifier.fillMaxWidth(), icon = Ic.link, onClick = onClick)
        Spacer(Modifier.height(8.dp))
        PButton(stringResource(R.string.try_demo), Modifier.fillMaxWidth(), icon = Ic.car, onClick = onDemo)
    }
}

/** Edits the vehicle's four climate programs locally; "Save to vehicle" sends all four at once. */
@Composable
private fun ProgramsEditor(saved: List<ClimateProgram>, ready: Boolean, busy: Boolean, onSetup: () -> Unit, onSave: (List<ClimateProgram>) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    var edit by remember(saved) { mutableStateOf(saved) }
    val dayNames = remember { java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, app.plumen.core.wordLocale()).take(2) } }
    fun set(i: Int, f: (ClimateProgram) -> ClimateProgram) { edit = edit.map { if (it.slot == i) f(it) else it } }
    var picking by remember { mutableStateOf<ClimateProgram?>(null) }
    fun pickTime(pr: ClimateProgram) { picking = pr }
    picking?.let { pr ->
        app.plumen.ui.TimeWheelDialog(
            stringResource(R.string.program_time),
            hour = if (pr.empty) 7 else pr.hour, minute = if (pr.empty) 0 else pr.minute,
            days = if (pr.days.any { d -> d }) pr.days else List(7) { d -> d < 5 },
            onDismiss = { picking = null },
        ) { hh, mm, days ->
            picking = null
            set(pr.slot) { it.copy(hour = hh, minute = mm, on = true, days = days ?: it.days) }
        }
    }

    edit.filter { !it.empty }.forEach { pr ->
        Card(padding = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { pickTime(pr) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.clock, null, tint = if (pr.on) p.gold else p.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Txt("%02d:%02d".format(pr.hour, pr.minute), size = 22, weight = FontWeight.Light)
                }
                androidx.compose.material3.Switch(
                    pr.on, { v -> set(pr.slot) { it.copy(on = v) } },
                    colors = androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = p.gold, checkedTrackColor = p.surface, checkedBorderColor = p.gold,
                        uncheckedThumbColor = p.muted, uncheckedTrackColor = p.surface, uncheckedBorderColor = p.border,
                    ),
                )
            }
            Spacer(Modifier.height(8.dp))
            ChipFlow {
                dayNames.forEachIndexed { d, name ->
                    Chip(name, pr.days[d]) { set(pr.slot) { it.copy(days = it.days.mapIndexed { k, v -> if (k == d) !v else v }) } }
                }
            }
            Spacer(Modifier.height(4.dp))
            Txt(
                stringResource(R.string.delete_program), size = 12, color = p.dim,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { set(pr.slot) { ClimateProgram.empty(it.slot) } }.padding(4.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
    }
    val free = edit.firstOrNull { it.empty }
    if (free != null) {
        PButton(stringResource(R.string.add_program), Modifier.fillMaxWidth(), icon = Ic.clock) { pickTime(free) }
        Spacer(Modifier.height(10.dp))
    }
    val changed = Programs.toJson(edit) != Programs.toJson(saved)
    if (ready) {
        PButton(stringResource(R.string.save_to_vehicle), Modifier.fillMaxWidth(), selected = changed, enabled = changed, busy = busy) { onSave(edit) }
    } else {
        Txt(stringResource(R.string.remote_setup_hint), size = 12, color = p.dim, modifier = Modifier.fillMaxWidth().clickable(onClick = onSetup).padding(4.dp))
    }
    Spacer(Modifier.height(10.dp))
    Txt(stringResource(R.string.programs_hint), size = 12, color = p.dim)
}

/** The weather in its sheet on the vehicle page: on or off, the place and the unit. */
@Composable
fun WeatherSettings(vm: MainViewModel, settings: app.plumen.data.AppSettings) {
    val p = P.c
    SheetCard {
        row { ToggleRow(stringResource(R.string.weather_show), checked = settings.weatherOn) { v -> vm.update { it.copy(weatherOn = v) }; vm.refreshWeather() } }
    }
    if (!settings.weatherOn) return
    Spacer(Modifier.height(14.dp))
    WeatherPlace(vm, settings)
    Spacer(Modifier.height(14.dp))
    Txt(stringResource(R.string.weather_unit), size = 13, color = p.muted)
    Spacer(Modifier.height(8.dp))
    Segmented(listOf(false to "°C", true to "°F"), settings.fahrenheit) { v -> vm.update { it.copy(fahrenheit = v) } }
    Spacer(Modifier.height(12.dp))
    Txt(stringResource(R.string.weather_hint), size = 12, color = p.dim)
}

/** One of the two places in the sheet, [on] the chosen one. */
@Composable
private fun PlaceRow(name: String, sub: String?, on: Boolean, onClick: () -> Unit) {
    val p = P.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 4.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.pin, null, tint = if (on) p.active else p.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(name, size = 15)
            if (sub != null) Txt(sub, size = 12, color = p.dim)
        }
        if (on) { Spacer(Modifier.width(8.dp)); Txt(stringResource(R.string.selected), size = 13, color = p.active, weight = FontWeight.SemiBold) }
    }
}

private const val HERE_EVERY_MS = 5 * 60_000L

/** Asks Android for the approximate location; [onAllowed] when P.Lumen may read it. Where Android no longer asks, its page for P.Lumen opens. */
@Composable
private fun rememberAskPlace(onAllowed: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    var askedAt by remember { mutableStateOf(0L) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { yes ->
        // Nobody answers this fast: Android has not asked.
        if (yes) onAllowed()
        else if (android.os.SystemClock.elapsedRealtime() - askedAt < 400) runCatching {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
        }
    }
    return {
        if (app.plumen.weather.PhonePlace.allowed(ctx)) onAllowed()
        else { askedAt = android.os.SystemClock.elapsedRealtime(); ask.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION) }
    }
}

/** The place the weather is shown for: the phone's own, the chosen one, or another by searching; [onChosen] once one is taken. */
@Composable
internal fun WeatherPlace(vm: MainViewModel, settings: app.plumen.data.AppSettings, onChosen: () -> Unit = {}) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<app.plumen.weather.Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val here = rememberAskPlace { vm.update { it.copy(weatherHere = true) }; onChosen() }
    SheetCard {
        row { PlaceRow(stringResource(R.string.weather_here), stringResource(R.string.weather_here_sub), settings.weatherHere, here) }
        if (settings.weatherPlace.isNotEmpty()) row {
            PlaceRow(settings.weatherPlace, if (settings.weatherHere) stringResource(R.string.weather_place_also) else null, !settings.weatherHere) {
                vm.update { it.copy(weatherHere = false) }; onChosen()
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    app.plumen.ui.Field(query, { query = it }, stringResource(R.string.weather_search))
    Spacer(Modifier.height(8.dp))
    PButton(stringResource(R.string.search), Modifier.fillMaxWidth(), busy = searching, enabled = query.isNotBlank()) {
        scope.launch { searching = true; results = vm.searchPlaces(query); searching = false }
    }
    if (results.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        SheetCard {
            results.forEach { pl ->
                row {
                    ListRow(Ic.pin, pl.name, sub = pl.detail, chevron = false) {
                        vm.update { it.copy(weatherPlace = pl.name, weatherLat = pl.lat, weatherLon = pl.lon, weatherFixed = true, weatherHere = false) }
                        results = emptyList(); query = ""; vm.refreshWeather(); onChosen()
                    }
                }
            }
        }
    }
}

/** "12 days"; [after] the word "in", where German needs another ending. */
@Composable
internal fun daysText(n: Int, after: Boolean = false): String =
    if (n == 1) stringResource(R.string.day_one) else stringResource(if (after) R.string.days_in else R.string.days_n, n)

/** Distance to the next service: grey above 2,500 km, yellow below, red below 500 km. */
@Composable
private fun serviceColor(km: Double?, normal: androidx.compose.ui.graphics.Color = P.c.muted): androidx.compose.ui.graphics.Color = when {
    km == null || km >= 2500 -> normal
    km >= 500 -> P.c.gold
    else -> P.c.red
}

/** Under the climate schedule: the next start will be mild. Folds in and out softly; null hides it. */
@Composable
internal fun ClimateHintCard(hint: app.plumen.domain.ClimateHint?, fahrenheit: Boolean, onKeep: (String) -> Unit, onOpen: () -> Unit) {
    val p = P.c
    // The words stay while the card folds away.
    var last by remember { mutableStateOf(hint) }
    if (hint != null && hint != last) last = hint
    Unfold(hint != null) {
        val h = last ?: return@Unfold
        val shape = RoundedCornerShape(14.dp)
        Column(Modifier.padding(horizontal = 8.dp).padding(bottom = 12.dp).fillMaxWidth().clip(shape).border(1.dp, p.active, shape).padding(14.dp)) {
            Row {
                Icon(Ic.leaf, null, tint = p.active, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Txt(stringResource(R.string.climate_hint_title, WeatherClient.format(h.tempC, fahrenheit).replace(' ', '\u00a0'), Fmt.time(h.startTs)), size = 14, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Txt(stringResource(R.string.climate_hint_sub), size = 13, color = p.muted)
                }
            }
            Spacer(Modifier.height(12.dp))
            val keep = stringResource(R.string.climate_hint_keep)
            val open = stringResource(R.string.climate_hint_open)
            app.plumen.ui.ButtonPair(listOf(keep, open), compact = true) { m ->
                PButton(keep, m, compact = true) { if (hint != null) onKeep(h.key) }
                PButton(open, m, compact = true, main = true) { if (hint != null) onOpen() }
            }
        }
    }
}

/** The question of the notification on the page: one line and the prices to tap. */
@Composable
internal fun PriceAskCard(a: app.plumen.domain.PriceAsk, onClose: () -> Unit, onOther: () -> Unit, onPrice: (Double) -> Unit) {
    val p = P.c
    app.plumen.ui.Dismissible(a.startTs, true, onClose) { close ->
        Card(Modifier.padding(top = 16.dp), padding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.money, null, tint = p.active, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Txt(stringResource(R.string.price_ask_page), size = 14, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(14.dp))
                app.plumen.ui.CloseButton(close)
            }
            Spacer(Modifier.height(6.dp))
            ChipFlow {
                a.prices.forEach { v -> Chip(Fmt.shortPrice(v), false) { onPrice(v) } }
                Chip(stringResource(R.string.price_other), false, onClick = onOther)
            }
        }
    }
}
