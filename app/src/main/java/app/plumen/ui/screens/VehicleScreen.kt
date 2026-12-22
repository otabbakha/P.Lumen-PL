package app.plumen.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import app.plumen.domain.ClimateProgram
import app.plumen.domain.Programs
import app.plumen.weather.WeatherClient
import app.plumen.ui.Chip
import app.plumen.ui.ChipFlow
import app.plumen.ui.LevelIcon
import app.plumen.ui.VehicleImage
import app.plumen.ui.WeatherGlyph
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.LoginState
import app.plumen.core.AppJson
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
import app.plumen.ui.LevelBar
import app.plumen.ui.ListRow
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.RoundAction
import app.plumen.ui.Segmented
import app.plumen.ui.Sheet
import app.plumen.ui.Txt
import coil.compose.AsyncImage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.File

private enum class VSheet { VEHICLES, LOCATION, DEPART, CLIMATE, CHARGING, SERVICE, ALERTS, WEATHER }

@Composable
fun VehicleScreen(vm: MainViewModel, again: kotlinx.coroutines.flow.Flow<*>, openSettings: (SettingsPage) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val status by vm.status.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val login by vm.loginState.collectAsStateWithLifecycle()
    val missing by vm.repo.missing.collectAsStateWithLifecycle()
    val hidden = MainViewModel.hidden(settings, missing)
    val hold by vm.repo.limitHold.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val phase by vm.phase.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val remote by vm.remote.collectAsStateWithLifecycle()
    val maint by vm.maintenance.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val trips by vm.trips.collectAsStateWithLifecycle()
    val weather by vm.weather.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<VSheet?>(null) }
    val departure by vm.departure.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.loadDeparture() }
    val openReq by vm.openRequest.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(openReq) {
        if (openReq == "location") { sheet = VSheet.LOCATION; vm.consumeOpen() }
    }

    val vehicle = vehicles.firstOrNull { it.id == settings.selectedVehicleId } ?: vehicles.firstOrNull()
    val s = status
    val electric = s?.powertrain != Powertrain.COMBUSTION
    val online by vm.online.collectAsStateWithLifecycle()
    // Car buttons need the network; offline they are grey like before setup.
    val ready = remote.block == RemoteBlock.NONE
    val net = online || settings.demo
    val needSetup: () -> Unit = { openSettings(SettingsPage.REMOTE) }

    val scroll = rememberScrollState()
    app.plumen.ui.ScrollUpOn(again, scroll)
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 8.dp)) {
        // ---- header: name (+ arrow when several vehicles), state line, SOH / logo
        Row(Modifier.fillMaxWidth().padding(top = 22.dp), verticalAlignment = Alignment.Top) {
            Column(
                Modifier.weight(1f).then(if (vehicles.size > 1) Modifier.clickable { sheet = VSheet.VEHICLES } else Modifier),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(vehicle?.label ?: stringResource(R.string.app_name), size = 26, weight = FontWeight.SemiBold, maxLines = 1)
                    if (vehicles.size > 1) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Ic.down, stringResource(R.string.switch_vehicle), tint = p.muted, modifier = Modifier.size(18.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (dot, state) = when {
                        s == null -> p.dim to stringResource(R.string.state_unknown)
                        s.charging -> p.blue to stringResource(R.string.state_charging)
                        s.moving -> p.gold to stringResource(R.string.state_driving)
                        s.plugged -> p.green to stringResource(R.string.state_plugged)
                        else -> p.green to stringResource(R.string.state_parked)
                    }
                    if (!online && !settings.demo) {
                        Icon(Ic.cloudOff, null, tint = p.muted, modifier = Modifier.size(15.dp))
                    } else {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                    }
                    Spacer(Modifier.width(6.dp))
                    Txt(
                        if (!online && !settings.demo) stringResource(R.string.offline_since, (s?.fetchedAt ?: s?.updatedAt)?.let { Fmt.time(it) } ?: "–")
                        else if (refreshing) stringResource(R.string.updating)
                        else (if (settings.demo) stringResource(R.string.demo) + " · " else "") + state + " · " + stringResource(R.string.updated_ago, Fmt.ago(s?.updatedAt ?: s?.fetchedAt)),
                        size = 13, color = p.muted, maxLines = 1,
                    )
                }
                // ---- range directly under the state line (no empty space above the car)
                if (s != null) {
                    val own = if (electric) Stats.ownRange(trips, s.soc, vm.repo.capacityKwh, s.outsideTemp, System.currentTimeMillis() / 1000)?.first else null
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.route, stringResource(R.string.range), tint = p.muted, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(horizontalAlignment = Alignment.Start) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Txt(Fmt.n(own ?: s.rangeTotalKm), size = 34, weight = FontWeight.SemiBold, letter = -1f)
                                Txt(" km", size = 14, color = p.muted, modifier = Modifier.padding(bottom = 6.dp))
                            }
                            // starts under the second digit
                            Txt(
                                if (own != null) vm.repo.auth.brand.label + " " + Fmt.km(s.rangeTotalKm) else stringResource(R.string.range),
                                size = 12, color = p.dim, modifier = Modifier.padding(start = 20.dp),
                            )
                        }
                    }
                }
            }
            // Top right: brand logo, weather below it, then the range (own calculation large, the brand's value small).
            Column(horizontalAlignment = Alignment.End) {
                if (settings.logoPath.isNotEmpty()) {
                    AsyncImage(File(settings.logoPath.substringBefore("?")), null, Modifier.size(width = 64.dp, height = 28.dp), contentScale = ContentScale.Fit)
                } else {
                    Txt(vm.repo.auth.brand.label.uppercase(), size = 11, color = p.dim, weight = FontWeight.SemiBold, letter = 2f)
                }
                if (settings.weatherOn) {
                    // Weather of the chosen town (not the car); the town's name below.
                    Spacer(Modifier.height(6.dp))
                    Column(
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable { sheet = VSheet.WEATHER }.padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        val w = weather?.takeIf { settings.weatherPlace.isNotEmpty() }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (w != null) WeatherGlyph(w.code, w.day, size = 28.dp, description = stringResource(R.string.weather))
                            else Icon(Ic.cloud, stringResource(R.string.weather), tint = p.muted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Txt(w?.let { WeatherClient.format(it.tempC, settings.fahrenheit) } ?: "–", size = 13, color = p.muted)
                        }
                        Txt(settings.weatherPlace.ifEmpty { stringResource(R.string.weather_choose_place) }, size = 11, color = p.dim, maxLines = 1)
                    }
                }
            }
        }

        if (login != LoginState.OK && s == null) {
            Spacer(Modifier.height(40.dp))
            ConnectCard(login == LoginState.EXPIRED, vm.repo.auth.chosenBrand.appName, onDemo = { vm.setDemo(true) }) { openSettings(SettingsPage.CONNECTION) }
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
        val plugged = s != null && (s.plugged || s.charging)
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
                val useCharge = plugged && settings.chargeImageIndex in pictures.indices
                val idx = if (useCharge) settings.chargeImageIndex else settings.imageIndex.coerceIn(0, pictures.size - 1)
                VehicleImage(
                    pictures[idx], stringResource(R.string.vehicle_image),
                    plugged = useCharge, charging = s?.charging == true, dc = s?.dcCharging == true, rate = s?.chargingRate,
                    portX = settings.chargePortX, portY = settings.chargePortY, flap = remember(settings.chargeFlap) { app.plumen.ui.parseFlap(settings.chargeFlap) },
                )
            } else {
                Icon(Ic.car, stringResource(R.string.vehicle_image), tint = p.vehicleLine, modifier = Modifier.size(150.dp).align(Alignment.Center))
            }
        }

        if (s != null) LevelBlock(s, settings.chargeLimit)

        // ---- round actions (kept separate, below the card)
        Spacer(Modifier.height(20.dp))
        // Remote buttons are greyed out until remote control works (set up, logged in, not rejected).
        // Refreshing is pull-down only. Optional functions appear only when the vehicle has them
        // (doors: it reports a lock state; horn/lights: until it refuses them).
        val actions = buildList<@Composable () -> Unit> {
            if (electric) {
                val on = s?.preconditioning == true
                add { RoundAction(Ic.fan, stringResource(if (on) R.string.action_climate_running else R.string.action_climate), selected = on, enabled = ready && net, busy = busy == Command.CLIMATE_ON || busy == Command.CLIMATE_OFF, anim = app.plumen.ui.ActionAnim.SPIN) {
                    vm.send(if (on) Command.CLIMATE_OFF else Command.CLIMATE_ON)
                } }
                val charging = s?.charging == true
                add { RoundAction(Ic.bolt, stringResource(if (charging) R.string.state_charging else R.string.action_charge), selected = charging, enabled = ready && net && (s?.plugged == true || charging), busy = busy == Command.CHARGE_START || busy == Command.CHARGE_STOP, anim = app.plumen.ui.ActionAnim.BREATHE) {
                    vm.send(if (charging) Command.CHARGE_STOP else Command.CHARGE_START)
                } }
                add { RoundAction(Ic.remote, stringResource(R.string.action_wake), enabled = ready && net, busy = busy == Command.WAKE, anim = app.plumen.ui.ActionAnim.RISE) { vm.send(Command.WAKE) } }
            }
            if (s?.doorsLocked != null && "DOORS" !in hidden) {
                val locked = s.doorsLocked == true
                add { RoundAction(if (locked) Ic.lock else Ic.unlock, stringResource(if (locked) R.string.action_locked else R.string.action_unlocked), selected = !locked, enabled = ready && net, busy = busy == Command.LOCK || busy == Command.UNLOCK) {
                    vm.send(if (locked) Command.UNLOCK else Command.LOCK)
                } }
            }
            if (s != null && "HORN" !in hidden) add { RoundAction(Ic.horn, stringResource(R.string.action_horn), enabled = ready && net, busy = busy == Command.HORN, anim = app.plumen.ui.ActionAnim.SOUND) { vm.send(Command.HORN) } }
            if (s != null && "LIGHTS" !in hidden) add { RoundAction(Ic.lights, stringResource(R.string.action_lights), enabled = ready && net, busy = busy == Command.LIGHTS, anim = app.plumen.ui.ActionAnim.BEAM) { vm.send(Command.LIGHTS) } }
        }
        // Up to five per row, always spread evenly over the full width (three supported → three across).
        actions.chunked(5).forEachIndexed { i, rowItems ->
            if (i > 0) Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                rowItems.forEach { it() }
            }
        }
        // Where the running command is, so a tap never looks like nothing happened.
        phase?.let { ph ->
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                DotSpinner(14.dp, p.gold)
                Spacer(Modifier.width(8.dp))
                Txt(stringResource(if (ph == app.plumen.remote.CommandPhase.SENDING) R.string.cmd_phase_sending else R.string.cmd_phase_waiting), size = 12, color = p.dim)
            }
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
            // Seen from Home (Settings › Map › My places): null when Home is not set.
            val places by vm.places.collectAsStateWithLifecycle()
            val atHome = app.plumen.domain.MyPlaces.atHome(app.plumen.domain.MyPlaces.home(places), s?.latitude, s?.longitude)
            if (s?.latitude != null) {
                ListRow(Ic.pin, stringResource(R.string.row_location), value = stringResource(if (atHome == true) R.string.place_home else R.string.show)) { sheet = VSheet.LOCATION }
                Divider()
            }
            if (electric) {
                // Plan departure charges at Home: away from Home the row rests. A saved plan stays
                // and can still be opened (to see or delete it).
                if (atHome == false && departure == null) ListRow(
                    Ic.calendar, stringResource(R.string.row_depart), value = stringResource(R.string.depart_only_home),
                    sub = stringResource(R.string.depart_only_home_sub), valueColor = P.c.dim, chevron = false, dimmed = true,
                )
                else ListRow(
                    Ic.calendar, stringResource(R.string.row_depart),
                    value = departure?.let { departLabel(it.departTs) } ?: stringResource(R.string.off),
                    sub = if (atHome == false) stringResource(R.string.depart_resting) else null,
                ) { sheet = VSheet.DEPART }
                Divider()
            }
            if (electric) {
                val programs = app.plumen.domain.StatusParser.activePrograms(s?.programsJson)
                ListRow(Ic.clock, stringResource(R.string.row_climate_schedule), value = if (programs > 0) stringResource(R.string.n_active, programs) else stringResource(R.string.off)) { sheet = VSheet.CLIMATE }
                Divider()
                ListRow(Ic.plug, stringResource(R.string.row_charging), value = if (settings.chargeLimit > 0) stringResource(R.string.limit_value, settings.chargeLimit) else stringResource(R.string.no_limit)) { sheet = VSheet.CHARGING }
                Divider()
            }
            ListRow(
                Ic.wrench, stringResource(R.string.row_service),
                value = maint?.let { m -> listOfNotNull(m.km?.let { Fmt.km(it) }, m.days?.let { stringResource(R.string.days_n, it.toInt()) }).joinToString(" · ") } ?: "–",
                valueColor = serviceColor(maint?.km),
            ) { sheet = VSheet.SERVICE }
            Divider()
            ListRow(Ic.alert, stringResource(R.string.row_alerts), value = if (alerts.isEmpty()) stringResource(R.string.none) else alerts.size.toString(), valueColor = if (alerts.isEmpty()) p.muted else p.red) { sheet = VSheet.ALERTS }
            Divider()
            ListRow(Ic.gauge, stringResource(R.string.row_odometer), value = Fmt.km(s?.odometerKm), chevron = false)
            if (s?.soh != null) {
                Divider()
                ListRow(Ic.battery, stringResource(R.string.row_battery_health), value = Fmt.pct(s.soh), chevron = false)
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
                row { SheetLine(stringResource(R.string.coordinates), "${Fmt.n(s?.latitude, 5)}, ${Fmt.n(s?.longitude, 5)}", icon = Ic.pin) }
                s?.altitude?.let { alt -> row { SheetLine(stringResource(R.string.altitude), Fmt.n(alt) + " m", icon = Ic.mountain) } }
            }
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
        VSheet.DEPART -> {
            val places by vm.places.collectAsStateWithLifecycle()
            val away = app.plumen.domain.MyPlaces.atHome(app.plumen.domain.MyPlaces.home(places), s?.latitude, s?.longitude) == false
            DepartSheet(vm, ready, needSetup, away) { sheet = null }
        }
        VSheet.WEATHER -> Sheet(stringResource(R.string.weather), { sheet = null }) {
            WeatherSettings(vm, settings)
        }
        VSheet.CHARGING -> Sheet(stringResource(R.string.row_charging), { sheet = null }) {
            app.plumen.ui.LimitSlider(stringResource(R.string.charge_limit), settings.chargeLimit) { v -> vm.update { it.copy(chargeLimit = v) } }
            Spacer(Modifier.height(6.dp))
            Txt(stringResource(R.string.charge_limit_hint), size = 12, color = p.dim)
            Spacer(Modifier.height(14.dp))
            if (electric) {
                // The car reports "PT0S" (00:00) even when nothing is set, so only a real time counts as on.
                // While the charge limit holds, the car has another start time: show the user's own setting.
                val delayed = hold?.delayed ?: settings.delayedStart ?: app.plumen.remote.RemoteControl.hasDelayedTime(s)
                val (dh, dm) = hold?.let { h -> (h.hour ?: 23) to (h.minute ?: 0) } ?: app.plumen.remote.RemoteControl.delayedTime(s)
                var pickDelayed by remember { mutableStateOf(false) }
                if (pickDelayed) {
                    app.plumen.ui.TimeWheelDialog(stringResource(R.string.start_time), dh, dm, onDismiss = { pickDelayed = false }) { h, m, _ ->
                        pickDelayed = false; vm.setDelayedTime(h, m)
                    }
                }
                val sending = busy == Command.CHARGE_START || busy == Command.CHARGE_STOP
                SheetCard {
                    row {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ToggleRow(
                                    stringResource(R.string.delayed_start),
                                    if (delayed) stringResource(R.string.delayed_start_on, "%02d:%02d".format(dh, dm)) else stringResource(R.string.delayed_start_off),
                                    delayed,
                                ) { on -> if (ready) vm.setDelayedStart(on) else needSetup() }
                            }
                            if (sending) DotSpinner(18.dp, p.gold)
                        }
                    }
                    row {
                        ListRow(
                            Ic.clock, stringResource(R.string.start_time), value = "%02d:%02d".format(dh, dm),
                            valueColor = if (delayed) p.text else p.dim,
                        ) {
                            if (!ready) needSetup()
                            else pickDelayed = true
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            SheetCard {
                row { SheetLine(stringResource(R.string.state), stringResource(if (s?.charging == true) R.string.state_charging else if (s?.plugged == true) R.string.state_plugged else R.string.not_plugged), icon = Ic.plug) }
                if (s != null) {
                    s.chargingMode?.let { m -> row { SheetLine(stringResource(R.string.mode), m, icon = Ic.bolt) } }
                    if (s.charging) {
                        s.chargingRate?.let { r -> row { SheetLine(stringResource(R.string.rate), Fmt.n(r) + " km/h", icon = Ic.gauge) } }
                        s.chargeDoneAt?.let { t -> row { SheetLine(stringResource(R.string.full_at), Fmt.time(t), icon = Ic.clock) } }
                        if (settings.chargeLimit > 0) s.reachAt(settings.chargeLimit)?.let { t ->
                            row { SheetLine(stringResource(R.string.limit_at, settings.chargeLimit), Fmt.time(t), icon = Ic.flag) }
                        }
                    }
                    s.energyCapacityKwh?.let { c -> row { SheetLine(stringResource(R.string.capacity), Fmt.kwh(c) + if (s.kwhCorrected) " *" else "", icon = Ic.battery) } }
                }
            }
        }
        VSheet.SERVICE -> Sheet(stringResource(R.string.row_service), { sheet = null }) {
            SheetCard {
                row { SheetLine(stringResource(R.string.service_km), Fmt.km(maint?.km), serviceColor(maint?.km, P.c.text), Ic.wrench) }
                row { SheetLine(stringResource(R.string.service_days), maint?.days?.let { stringResource(R.string.days_n, it.toInt()) } ?: "–", icon = Ic.calendar) }
                s?.battery12v?.let { v -> row { SheetLine(stringResource(R.string.battery_12v), Fmt.pct(v), icon = Ic.battery12v) } }
                s?.adBlueKm?.let { v -> row { SheetLine(stringResource(R.string.adblue), Fmt.km(v), icon = Ic.fuel) } }
                s?.soh?.let { v -> row { SheetLine(stringResource(R.string.soh), Fmt.pct(v), icon = Ic.heart) } }
            }
        }
        VSheet.ALERTS -> Sheet(stringResource(R.string.row_alerts), { sheet = null }) {
            if (alerts.isEmpty()) Txt(stringResource(R.string.no_alerts), color = p.muted)
            SheetCard { alerts.forEach { a -> row { ListRow(Ic.alert, a.text, sub = a.since?.let { Fmt.dateTime(it) }, chevron = false) } } }
        }
        null -> Unit
    }
}

/**
 * Level bars directly under the car (the tyres stand on the first one). Below, as in the dashboard:
 * level, outside temperature, state and the charge limit.
 */
@Composable
private fun LevelBlock(s: VehicleStatus, limit: Int) {
    val p = P.c
    val state = stringResource(
        when {
            s.charging -> R.string.state_charging
            s.moving -> R.string.state_driving
            s.plugged -> R.string.state_plugged
            else -> R.string.state_parked
        },
    )
    val temp = s.outsideTemp?.let { Fmt.n(it, 1) to "°C" }
    if (s.powertrain != Powertrain.COMBUSTION && s.soc != null) {
        val color = if (s.charging) p.blue else p.green
        LevelBar((s.soc / 100).toFloat(), color, marker = if (limit > 0) limit / 100f else null)
        Spacer(Modifier.height(if (limit > 0) 5.dp else 10.dp))
        InfoRow(stringResource(R.string.battery), Fmt.n(s.soc), "%", color, temp, state, if (limit > 0) "$limit %" else null)
        if (s.charging) {
            val line = buildList {
                if (limit > 0) s.reachAt(limit)?.let { add(stringResource(R.string.limit_reached_at, limit, Fmt.time(it))) }
                s.chargeDoneAt?.let { add(stringResource(R.string.full_at_short, Fmt.time(it))) }
            }.joinToString(" · ")
            if (line.isNotEmpty()) { Spacer(Modifier.height(4.dp)); Txt(line, size = 12, color = p.blue) }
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

/** "Battery 65 % · Outside 4,0 °C · Status plugged in … 90 %", labels small above the values. */
@Composable
private fun InfoRow(label: String, value: String, unit: String, color: Color, temp: Pair<String, String>?, state: String?, limit: String?) {
    val p = P.c
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        InfoCell(label) {
            Txt(value, size = 26, weight = FontWeight.SemiBold, color = color)
            Txt(" $unit", size = 13, color = p.muted, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (temp != null) {
            Spacer(Modifier.width(22.dp))
            InfoCell(stringResource(R.string.outside)) {
                Txt(temp.first, size = 26, weight = FontWeight.SemiBold)
                Txt(" " + temp.second, size = 13, color = p.muted, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        if (state != null) {
            Spacer(Modifier.width(22.dp))
            InfoCell(stringResource(R.string.status)) { Txt(state, size = 20, weight = FontWeight.SemiBold, maxLines = 1) }
        }
        Spacer(Modifier.weight(1f))
        if (limit != null) {
            InfoCell(stringResource(R.string.charge_limit_short), end = true) { Txt(limit, size = 18, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun InfoCell(label: String, end: Boolean = false, value: @Composable () -> Unit) {
    Column(horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        Txt(label, size = 12, color = P.c.muted)
        Row(verticalAlignment = Alignment.Bottom) { value() }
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
    val dayNames = remember { java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()).take(2) } }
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

/** Weather place (vehicle or a fixed town) and unit; opened by tapping the weather or from Settings. */
@Composable
fun WeatherSettings(vm: MainViewModel, settings: app.plumen.data.AppSettings) {
    val p = P.c
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<app.plumen.weather.Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    SheetCard {
        row { ToggleRow(stringResource(R.string.weather_show), checked = settings.weatherOn) { v -> vm.update { it.copy(weatherOn = v) }; vm.refreshWeather() } }
    }
    if (!settings.weatherOn) return
    Spacer(Modifier.height(14.dp))
    Txt(stringResource(R.string.weather_place), size = 13, color = p.muted)
    run {
        Spacer(Modifier.height(10.dp))
        if (settings.weatherPlace.isNotEmpty()) {
            Txt(settings.weatherPlace, size = 15)
            Spacer(Modifier.height(8.dp))
        }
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
                            vm.update { it.copy(weatherPlace = pl.name, weatherLat = pl.lat, weatherLon = pl.lon, weatherFixed = true) }
                            results = emptyList(); query = ""; vm.refreshWeather()
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Txt(stringResource(R.string.weather_unit), size = 13, color = p.muted)
    Spacer(Modifier.height(8.dp))
    Segmented(listOf(false to "°C", true to "°F"), settings.fahrenheit) { v -> vm.update { it.copy(fahrenheit = v) } }
    Spacer(Modifier.height(12.dp))
    Txt(stringResource(R.string.weather_hint), size = 12, color = p.dim)
}

/** Distance to the next service: grey above 2,500 km, yellow below, red below 500 km. */
@Composable
private fun serviceColor(km: Double?, normal: androidx.compose.ui.graphics.Color = P.c.muted): androidx.compose.ui.graphics.Color = when {
    km == null || km >= 2500 -> normal
    km >= 500 -> P.c.gold
    else -> P.c.red
}
