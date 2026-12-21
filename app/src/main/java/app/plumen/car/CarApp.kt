package app.plumen.car

import android.content.Intent
import android.net.Uri
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarLocation
import androidx.car.app.model.Distance
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import android.text.SpannableString
import android.text.Spanned
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.remote.Command
import app.plumen.remote.RemoteBlock
import app.plumen.ui.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Entry point for Android Auto. Only the real Android Auto host may connect. */
class PlumenCarService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator.Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = StatusScreen(carContext)
    }
}

private val CarContext.plumen get() = applicationContext as PLumenApp

private fun CarContext.icon(res: Int, tint: CarColor = CarColor.DEFAULT) =
    CarIcon.Builder(IconCompat.createWithResource(this, res)).setTint(tint).build()

/** Sends [cmd] and shows the outcome as a short message on the car display. */
private fun Screen.sendCommand(cmd: Command) {
    val ctx = carContext
    val repo = ctx.plumen.repository
    if (repo.remote.block != RemoteBlock.NONE) {
        CarToast.makeText(ctx, R.string.aa_remote_not_ready, CarToast.LENGTH_LONG).show(); return
    }
    CarToast.makeText(ctx, R.string.cmd_phase_sending, CarToast.LENGTH_SHORT).show()
    lifecycleScope.launch {
        val r = withContext(Dispatchers.IO) { runCatching { repo.send(cmd) }.getOrNull() }
        val msg = when {
            r == null -> R.string.msg_command_failed
            r.ok -> R.string.aa_command_sent
            r.error == "no_answer" -> R.string.msg_command_no_answer
            r.code == "300" -> R.string.msg_not_supported
            else -> R.string.msg_command_failed
        }
        CarToast.makeText(ctx, ctx.getString(msg, r?.code ?: r?.error ?: ""), CarToast.LENGTH_LONG).show()
        // Look again a little later, when the car has had time to act.
        kotlinx.coroutines.delay(20_000)
        withContext(Dispatchers.IO) { runCatching { repo.refresh(force = true) } }
    }
}

/** Home screen in the car: battery, range, charging and outside temperature. */
class StatusScreen(ctx: CarContext) : Screen(ctx) {
    private val repo = ctx.plumen.repository

    init {
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { repo.status.collect { invalidate() } } }
        lifecycleScope.launch { withContext(Dispatchers.IO) { runCatching { repo.refresh() } } }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val s = repo.status.value
        val title = repo.vehicle?.label?.takeIf { it.isNotBlank() } ?: c.getString(R.string.app_name)
        val pane = Pane.Builder()
        if (s == null) pane.setLoading(true) else {
            val limit = repo.settings.value.chargeLimit
            val state = when {
                s.charging -> c.getString(R.string.state_charging)
                s.plugged -> c.getString(R.string.aa_plugged_in)
                else -> c.getString(R.string.aa_parked)
            }
            pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_battery))
                .addText(listOf(Fmt.pct(s.soc), state, if (limit > 0) c.getString(R.string.limit_value, limit) else null).filterNotNull().joinToString(" · "))
                .setImage(c.icon(R.drawable.ic_q_bolt, if (s.charging) CarColor.GREEN else CarColor.DEFAULT)).build())
            pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_range))
                .addText(Fmt.km(s.rangeTotalKm))
                .setImage(c.icon(R.drawable.ic_q_route)).build())
            s.remainingChargeSec?.takeIf { s.charging && it > 0 }?.let { sec ->
                pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_full_in))
                    .addText(Fmt.duration(sec)).build())
            }
            s.outsideTemp?.let { t ->
                pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_outside))
                    .addText(Fmt.n(t, 1) + " °C" + " · " + c.getString(R.string.updated_ago, Fmt.ago(s.updatedAt))).build())
            }
            if (s.charging) pane.addAction(Action.Builder().setTitle(c.getString(R.string.aa_stop_charging))
                .setOnClickListener { sendCommand(Command.CHARGE_STOP) }.build())
            else if (s.plugged) pane.addAction(Action.Builder().setTitle(c.getString(R.string.aa_start_charging))
                .setOnClickListener { sendCommand(Command.CHARGE_START) }.build())
            pane.addAction(Action.Builder()
                .setTitle(c.getString(if (s.preconditioning) R.string.aa_climate_off else R.string.aa_climate_on))
                .setOnClickListener { sendCommand(if (s.preconditioning) Command.CLIMATE_OFF else Command.CLIMATE_ON) }.build())
        }
        val strip = ActionStrip.Builder()
            .addAction(Action.Builder().setTitle(c.getString(R.string.aa_remote)).setOnClickListener { screenManager.push(RemoteScreen(c)) }.build())
            .addAction(Action.Builder().setTitle(c.getString(R.string.aa_chargers)).setOnClickListener { screenManager.push(ChargersScreen(c)) }.build())
            .build()
        return PaneTemplate.Builder(pane.build()).setTitle(title).setHeaderAction(Action.APP_ICON).setActionStrip(strip).build()
    }
}

/** Large buttons for the remote commands that make sense while driving. */
class RemoteScreen(ctx: CarContext) : Screen(ctx) {
    private val repo = ctx.plumen.repository

    init {
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { repo.status.collect { invalidate() } } }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val s = repo.status.value
        val items = ItemList.Builder()
        val climateOn = s?.preconditioning == true
        items.addItem(GridItem.Builder().setTitle(c.getString(if (climateOn) R.string.aa_climate_off else R.string.aa_climate_on))
            .setImage(c.icon(R.drawable.ic_q_fan, if (climateOn) CarColor.YELLOW else CarColor.DEFAULT))
            .setOnClickListener { sendCommand(if (climateOn) Command.CLIMATE_OFF else Command.CLIMATE_ON) }.build())
        if (s?.plugged == true || s?.charging == true) {
            val charging = s.charging
            items.addItem(GridItem.Builder().setTitle(c.getString(if (charging) R.string.aa_stop_charging else R.string.aa_start_charging))
                .setImage(c.icon(R.drawable.ic_q_bolt, if (charging) CarColor.GREEN else CarColor.DEFAULT))
                .setOnClickListener { sendCommand(if (charging) Command.CHARGE_STOP else Command.CHARGE_START) }.build())
        }
        items.addItem(GridItem.Builder().setTitle(c.getString(R.string.action_wake))
            .setImage(c.icon(R.drawable.ic_q_remote))
            .setOnClickListener { sendCommand(Command.WAKE) }.build())
        items.addItem(GridItem.Builder().setTitle(c.getString(R.string.aa_chargers))
            .setImage(c.icon(R.drawable.ic_q_pin))
            .setOnClickListener { screenManager.push(ChargersScreen(c)) }.build())
        return GridTemplate.Builder().setTitle(c.getString(R.string.aa_remote)).setHeaderAction(Action.BACK)
            .setSingleList(items.build()).build()
    }
}

/** Charging stations near the car (OpenStreetMap); a tap hands the place to the navigation app. */
class ChargersScreen(ctx: CarContext) : Screen(ctx) {
    private val repo = ctx.plumen.repository
    private var list: List<Charger>? = null
    private var failed = false

    init {
        lifecycleScope.launch {
            val s = repo.status.value
            val lat = s?.latitude; val lon = s?.longitude
            list = if (lat == null || lon == null) emptyList()
            else runCatching { Chargers(app.plumen.api.Http.client).near(lat, lon, repo.settings.value.preferredNetworks) }.getOrElse { failed = true; emptyList() }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val b = PlaceListMapTemplate.Builder().setTitle(c.getString(R.string.aa_chargers)).setHeaderAction(Action.BACK)
        val l = list
        if (l == null) return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (l.isEmpty()) items.setNoItemsMessage(c.getString(if (failed) R.string.aa_chargers_failed else R.string.aa_chargers_none))
        l.forEachIndexed { i, ch ->
            val dist = SpannableString("  ").apply {
                setSpan(DistanceSpan.create(Distance.create(ch.distanceKm, Distance.UNIT_KILOMETERS)), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            }
            val detail = listOfNotNull(
                c.getString(R.string.pref_network_short).takeIf { ch.preferred },
                ch.points?.let { p -> ch.maxKw?.let { "$p × ${Fmt.n(it)} kW" } ?: "$p ×" } ?: ch.maxKw?.let { "${Fmt.n(it)} kW" },
                listOfNotNull("CCS".takeIf { ch.ccs }, "Type 2".takeIf { ch.type2 }).joinToString(" / ").ifEmpty { null },
            ).joinToString(" · ")
            items.addItem(Row.Builder().setTitle(ch.name)
                .addText(dist).apply { if (detail.isNotEmpty()) addText(detail) }
                .setMetadata(Metadata.Builder().setPlace(Place.Builder(CarLocation.create(ch.lat, ch.lon))
                    .setMarker(PlaceMarker.Builder().setLabel("${i + 1}").build()).build()).build())
                .setOnClickListener { navigate(ch) }
                .build())
        }
        return b.setItemList(items.build()).build()
    }

    private fun navigate(ch: Charger) {
        val uri = Uri.parse("geo:${ch.lat},${ch.lon}?q=${ch.lat},${ch.lon}(${Uri.encode(ch.name)})")
        runCatching { carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri)) }
            .onFailure { CarToast.makeText(carContext, R.string.aa_no_nav_app, CarToast.LENGTH_LONG).show() }
    }
}
