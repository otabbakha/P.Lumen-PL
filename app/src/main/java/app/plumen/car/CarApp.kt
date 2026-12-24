package app.plumen.car

import android.content.Intent
import android.net.Uri
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.constraints.ConstraintManager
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
import androidx.car.app.model.MessageTemplate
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
import app.plumen.data.Units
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

/**
 * Runs [cmd] from a button labelled [label]: asks first when "Ask before sending" is on
 * (Settings › Android Auto), then sends it.
 */
private fun Screen.runCommand(cmd: Command, label: String) {
    if (carContext.plumen.repository.settings.value.aaConfirm) {
        screenManager.push(ConfirmScreen(carContext, label) { sendCommand(cmd) })
    } else sendCommand(cmd)
}

/** "Climate on?" with Send / Cancel. [onSend] runs in the calling screen, which stays alive meanwhile. */
class ConfirmScreen(ctx: CarContext, private val label: String, private val onSend: () -> Unit) : Screen(ctx) {
    override fun onGetTemplate(): Template {
        val c = carContext
        return MessageTemplate.Builder(c.getString(R.string.aa_confirm_question, label))
            .setTitle(label).setHeaderAction(Action.BACK)
            .addAction(Action.Builder().setTitle(c.getString(R.string.aa_send)).setBackgroundColor(CarColor.PRIMARY)
                .setOnClickListener { screenManager.pop(); onSend() }.build())
            .addAction(Action.Builder().setTitle(c.getString(R.string.cancel)).setOnClickListener { screenManager.pop() }.build())
            .build()
    }
}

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
            r == null -> R.string.cmd_err_connection
            r.ok -> R.string.aa_command_sent
            r.code == "300" -> R.string.msg_not_supported
            else -> app.plumen.remote.CommandProblem.of(r)?.text ?: R.string.msg_command_not_ready
        }
        CarToast.makeText(ctx, msg, CarToast.LENGTH_LONG).show()
        // Look again a little later, when the car has had time to act.
        kotlinx.coroutines.delay(20_000)
        withContext(Dispatchers.IO) { runCatching { repo.refresh(force = true, why = app.plumen.core.LogText.COMMAND) } }
    }
}

/** Home screen in the car: battery, range, charging and outside temperature. */
class StatusScreen(ctx: CarContext) : Screen(ctx) {
    private val repo = ctx.plumen.repository
    /** As on the vehicle page; [ranged] once it is worked out, so the number never jumps. */
    private var range: Double? = null
    private var ranged = false

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repo.status.collect { s -> range = s?.let { withContext(Dispatchers.IO) { repo.rangeKm(it) } }; ranged = s != null; invalidate() }
            }
        }
        lifecycleScope.launch { withContext(Dispatchers.IO) { runCatching { repo.refresh(why = app.plumen.core.LogText.CAR) } } }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val s = repo.status.value
        val title = repo.vehicle?.label?.takeIf { it.isNotBlank() } ?: c.getString(R.string.app_name)
        val pane = Pane.Builder()
        if (s == null || !ranged) pane.setLoading(true) else {
            val limit = repo.settings.value.chargeLimit
            val state = c.getString(s.state().text)
            pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_battery))
                .addText(listOf(Fmt.pct(s.soc), state, if (limit > 0) c.getString(R.string.limit_value, limit) else null).filterNotNull().joinToString(" · "))
                .setImage(c.icon(R.drawable.ic_q_bolt, if (s.charging) CarColor.GREEN else CarColor.DEFAULT)).build())
            pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_range))
                .addText(Fmt.km(range))
                .setImage(c.icon(R.drawable.ic_q_route)).build())
            s.remainingChargeSec?.takeIf { s.charging && it > 0 }?.let { sec ->
                pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_full_in))
                    .addText(Fmt.duration(sec)).build())
            }
            s.outsideTemp?.let { t ->
                pane.addRow(Row.Builder().setTitle(c.getString(R.string.aa_outside))
                    .addText(Fmt.n(t, 1) + " °C" + " · " + c.getString(R.string.updated_ago, Fmt.ago(s.updatedAt, c.getString(R.string.just_now)))).build())
            }
            if (repo.settings.value.aaRemote) {
                if (s.charging || s.plugged) {
                    val t = c.getString(if (s.charging) R.string.aa_stop_charging else R.string.aa_start_charging)
                    pane.addAction(Action.Builder().setTitle(t)
                        .setOnClickListener { runCommand(if (s.charging) Command.CHARGE_STOP else Command.CHARGE_START, t) }.build())
                }
                val t = c.getString(if (s.preconditioning) R.string.aa_climate_off else R.string.aa_climate_on)
                pane.addAction(Action.Builder().setTitle(t)
                    .setOnClickListener { runCommand(if (s.preconditioning) Command.CLIMATE_OFF else Command.CLIMATE_ON, t) }.build())
            }
        }
        val strip = statusActions(
            c, if (repo.settings.value.aaRemote) ({ screenManager.push(RemoteScreen(c)) }) else null,
        ) { screenManager.push(ChargersScreen(c)) }
        return PaneTemplate.Builder(pane.build()).setTitle(title).setHeaderAction(Action.APP_ICON).setActionStrip(strip).build()
    }
}

/** The buttons above the status. Android Auto allows only one with text here, so [onRemote] is a symbol; null leaves it out. */
internal fun statusActions(c: CarContext, onRemote: (() -> Unit)?, onChargers: () -> Unit): ActionStrip {
    val strip = ActionStrip.Builder()
    if (onRemote != null) strip.addAction(Action.Builder().setIcon(c.icon(R.drawable.ic_q_remote)).setOnClickListener { onRemote() }.build())
    return strip.addAction(Action.Builder().setTitle(c.getString(R.string.aa_chargers)).setOnClickListener { onChargers() }.build()).build()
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
        val climate = c.getString(if (climateOn) R.string.aa_climate_off else R.string.aa_climate_on)
        items.addItem(GridItem.Builder().setTitle(climate)
            .setImage(c.icon(R.drawable.ic_q_fan, if (climateOn) CarColor.YELLOW else CarColor.DEFAULT))
            .setOnClickListener { runCommand(if (climateOn) Command.CLIMATE_OFF else Command.CLIMATE_ON, climate) }.build())
        if (s?.plugged == true || s?.charging == true) {
            val charging = s.charging
            val t = c.getString(if (charging) R.string.aa_stop_charging else R.string.aa_start_charging)
            items.addItem(GridItem.Builder().setTitle(t)
                .setImage(c.icon(R.drawable.ic_q_bolt, if (charging) CarColor.GREEN else CarColor.DEFAULT))
                .setOnClickListener { runCommand(if (charging) Command.CHARGE_STOP else Command.CHARGE_START, t) }.build())
        }
        val wake = c.getString(R.string.action_wake)
        items.addItem(GridItem.Builder().setTitle(wake)
            .setImage(c.icon(R.drawable.ic_q_remote))
            .setOnClickListener { runCommand(Command.WAKE, wake) }.build())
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
            val st = repo.settings.value
            // How many places fit differs from car to car; more than that is refused.
            val most = runCatching { ctx.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST) }.getOrDefault(6)
            list = if (lat == null || lon == null) emptyList()
            else runCatching {
                Chargers(app.plumen.api.Http.client, repo.chargerFiles).near(lat, lon, st.preferredNetworks, st.aaRadiusKm, minOf(st.aaCount, most), st.aaMinKw, st.aaPlug)
            }.getOrElse { failed = true; emptyList() }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val b = PlaceListMapTemplate.Builder().setTitle(c.getString(R.string.aa_chargers)).setHeaderAction(Action.BACK)
        val l = list
        if (l == null) return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (l.isEmpty()) items.setNoItemsMessage(
            if (failed) c.getString(R.string.aa_chargers_failed) else c.getString(R.string.aa_chargers_none, Fmt.km(repo.settings.value.aaRadiusKm.toDouble())))
        l.forEachIndexed { i, ch ->
            val dist = SpannableString("  ").apply {
                setSpan(DistanceSpan.create(Distance.create(Units.dist(ch.distanceKm), if (Units.miles) Distance.UNIT_MILES else Distance.UNIT_KILOMETERS)), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            }
            val detail = listOfNotNull(
                c.getString(R.string.pref_network_short).takeIf { ch.preferred },
                ch.points?.let { p -> ch.maxKw?.let { "$p × ${Fmt.n(it)} kW" } ?: "$p ×" } ?: ch.maxKw?.let { "${Fmt.n(it)} kW" },
                listOfNotNull("CCS".takeIf { ch.ccs }, "Type 2".takeIf { ch.type2 }).joinToString(" / ").ifEmpty { null },
            ).joinToString(" · ")
            items.addItem(Row.Builder().setTitle(ch.name.ifEmpty { c.getString(R.string.charger_unnamed) })
                .addText(dist).apply { if (detail.isNotEmpty()) addText(detail) }
                .setMetadata(Metadata.Builder().setPlace(Place.Builder(CarLocation.create(ch.lat, ch.lon))
                    .setMarker(PlaceMarker.Builder().setLabel("${i + 1}").build()).build()).build())
                .setOnClickListener { navigate(ch) }
                .build())
        }
        return b.setItemList(items.build()).build()
    }

    /** Hands the place to the chosen navigation app (Settings › Navigation and map), else to the car's default. */
    private fun navigate(ch: Charger) {
        val uri = Uri.parse("geo:${ch.lat},${ch.lon}?q=${ch.lat},${ch.lon}(${Uri.encode(ch.name.ifEmpty { carContext.getString(R.string.charger_unnamed) })})")
        val pkg = repo.settings.value.navApp
        val chosen = pkg.isNotEmpty() && runCatching {
            carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri).setPackage(pkg))
        }.isSuccess
        if (!chosen) runCatching { carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri)) }
            .onFailure { CarToast.makeText(carContext, R.string.aa_no_nav_app, CarToast.LENGTH_LONG).show() }
    }
}
