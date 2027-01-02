package app.plumen.widget

import androidx.core.graphics.drawable.toBitmap
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.domain.ChargeCalc
import app.plumen.core.AppJson
import app.plumen.core.AppLog
import app.plumen.core.LogEvent
import app.plumen.domain.Powertrain
import app.plumen.domain.CarState
import app.plumen.domain.VehicleStatus
import app.plumen.quick.QuickCommand
import app.plumen.remote.Command
import app.plumen.ui.Fmt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** What the widgets show, read from the last known vehicle status. */
private data class WidgetData(
    val name: String, val soc: Int?, val rangeKm: Double?, val limit: Int, val electric: Boolean,
    val charging: Boolean, val plugged: Boolean, val climate: Boolean, val updatedAt: Long?, val fullAt: app.plumen.domain.ChargeAt?, val lockCommands: Boolean,
    val hasLimit: Boolean, val car: android.graphics.Bitmap?, val kw: Double?, val state: CarState,
)

private suspend fun load(ctx: Context): WidgetData {
    val app = ctx.applicationContext as PLumenApp
    val repo = app.repository
    var s: VehicleStatus? = repo.status.value
    var tries = 0
    while (s == null && tries++ < 15) { delay(100); s = repo.status.value }
    if (s == null) s = repo.kv("status:${repo.vehicleId}")?.let { runCatching { AppJson.decodeFromString(VehicleStatus.serializer(), it) }.getOrNull() }
    val st = repo.settings.value
    val limit = if (st.chargeLimit > 0) st.chargeLimit else 100
    val pics = repo.vehicle?.pictures.orEmpty()
    val car = pics.getOrNull(st.imageIndex.coerceIn(0, (pics.size - 1).coerceAtLeast(0)))?.let { carBitmap(ctx, it) } ?: if (!tmpPic()) null else android.graphics.Bitmap.createBitmap(560, 260, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
        android.graphics.Canvas(b).drawRoundRect(20f, 60f, 540f, 220f, 80f, 80f, android.graphics.Paint().apply { color = 0xFF3D8FE0.toInt() }) }
    // average charging power of the running session (kWh added / hours)
    val kw = if (s?.charging == true) runCatching {
        repo.db.charges().running(repo.vehicleId)?.let { c -> ChargeCalc.runningKw(c, s, System.currentTimeMillis() / 1000, repo.chargeCourse(c).pauses) }
    }.getOrNull() else null
    return WidgetData(
        name = repo.vehicle?.label ?: ctx.getString(R.string.app_name),
        soc = (if (s?.powertrain == Powertrain.COMBUSTION) s.fuelLevel else s?.soc)?.toInt(),
        rangeKm = s?.let { repo.rangeKm(it) }, limit = limit, electric = s?.powertrain != Powertrain.COMBUSTION,
        charging = s?.charging == true, plugged = s?.cable == true, climate = s?.preconditioning == true,
        updatedAt = s?.updatedAt ?: s?.fetchedAt, fullAt = s?.reachAt(limit), lockCommands = st.lockMode.onCommands,
        hasLimit = st.chargeLimit > 0, car = car, kw = kw, state = s?.state() ?: CarState.PARKED,
    )
}

/** The vehicle picture as in the app (transparent PNG, neutral shadow, trimmed), small enough for a widget or the car display. */
internal suspend fun carBitmap(ctx: Context, url: String): android.graphics.Bitmap? = runCatching {
    val req = app.plumen.ui.carRequest(ctx, url, app.plumen.ui.CAR_PX_SMALL).build()
    val d = (coil.Coil.imageLoader(ctx).execute(req) as? coil.request.SuccessResult)?.drawable ?: return@runCatching null
    val b = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: d.toBitmap()
    // Made smaller only now, without its empty border, so the car stays sharp.
    if (b.width <= CAR_WIDTH) b else android.graphics.Bitmap.createScaledBitmap(b, CAR_WIDTH, (b.height * CAR_WIDTH / b.width).coerceAtLeast(1), true)
}.getOrNull()

private const val CAR_WIDTH = 560

// Same colours as the app (light / dark).
private val Bg = ColorProvider(Color(0xF2FFFFFF), Color(0xF21A1D22))
private val TextC = ColorProvider(Color(0xFF1A1D22), Color(0xFFE6E8EB))
private val Muted = ColorProvider(Color(0xFF5D636D), Color(0xFF8A919C))
private val Track = ColorProvider(Color(0xFFD5D9DF), Color(0xFF262A31))
private val Green = ColorProvider(Color(0xFF3FBF6F), Color(0xFF4ADE80))
private val Blue = ColorProvider(Color(0xFF3D8FE0), Color(0xFF3D8FE0))
private val Gold = ColorProvider(Color(0xFF3D8FE0), Color(0xFFF0C04A))
private val Surface = ColorProvider(Color(0xFFF0F1F4), Color(0xFF262A32))

@Composable
private fun Level(d: WidgetData) {
    val f = (d.soc ?: 0) / 100f
    LinearProgressIndicator(
        progress = f, modifier = GlanceModifier.fillMaxWidth().height(6.dp).cornerRadius(3.dp),
        color = if (d.charging) Blue else Green, backgroundColor = Track,
    )
}

@Composable
private fun Big(d: WidgetData, size: Int) = Row(verticalAlignment = Alignment.Bottom) {
    Text(d.soc?.toString() ?: "–", style = TextStyle(color = TextC, fontSize = size.sp, fontWeight = FontWeight.Bold))
    Text(" %", style = TextStyle(color = Muted, fontSize = 14.sp))
}

@Composable
private fun StateLine(ctx: Context, d: WidgetData) {
    val state = ctx.getString(d.state.text)
    val updated = if (d.charging) null else Fmt.updated(d.updatedAt, ctx.getString(R.string.updated_now)) { ctx.getString(R.string.updated_ago, it) }
    val line = listOfNotNull(state, if (d.charging) d.fullAt?.let { Fmt.chargeAt(ctx, it) } else updated).joinToString(" · ")
    // Beside the level on the right. What does not fit is left out, never cut: first the state, then the word "updated".
    val sp = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, ctx.resources.displayMetrics)
    val room = (androidx.glance.LocalSize.current.width.value - 28) * ctx.resources.displayMetrics.density - 78 * sp
    val paint = android.graphics.Paint().apply { textSize = 12 * sp }
    val texts = if (updated == null) listOf(line) else listOf(line, updated, Fmt.ago(d.updatedAt, ctx.getString(R.string.just_now)))
    Text(texts.firstOrNull { paint.measureText(it) <= room } ?: texts.last(), style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1)
}

@Composable
private fun Action(ctx: Context, icon: Int, on: Boolean, cmd: Command, lock: Boolean) {
    val click = if (lock) actionStartActivity(QuickCommand.open(ctx, cmd))
    else actionRunCallback<CommandAction>(actionParametersOf(CommandAction.KEY to cmd.name))
    Box(
        GlanceModifier.size(44.dp).cornerRadius(22.dp).background(if (on) Gold else Surface).clickable(click),
        contentAlignment = Alignment.Center,
    ) {
        Box(GlanceModifier.size(40.dp).cornerRadius(20.dp).background(Surface), contentAlignment = Alignment.Center) {
            Image(ImageProvider(icon), null, GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(if (on) Gold else TextC))
        }
    }
}

/** Car picture filling the free middle of a widget (left out when there is no room or no picture). */
@Composable
private fun CarPicture(d: WidgetData, modifier: GlanceModifier) {
    val bmp = d.car ?: return
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(ImageProvider(bmp), null, GlanceModifier.fillMaxSize(), contentScale = androidx.glance.layout.ContentScale.Fit)
    }
}

/** "Plugged in" / "Charging" as a small framed label (the frame is the outer box showing around the inner one). */
@Composable
private fun StatePill(ctx: Context, d: WidgetData) {
    if (!d.plugged && !d.charging) return
    val c = if (d.charging) Blue else Green
    Box(GlanceModifier.cornerRadius(10.dp).background(c).padding(1.dp)) {
        Row(GlanceModifier.cornerRadius(9.dp).background(Bg).padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(GlanceModifier.size(6.dp).cornerRadius(3.dp).background(c)) {}
            Spacer(GlanceModifier.width(4.dp))
            Text(ctx.getString(if (d.charging) R.string.state_charging else R.string.state_plugged), style = TextStyle(color = c, fontSize = 11.sp), maxLines = 1)
        }
    }
}

/** "Limit 80 %" under the bar, "Target 80 %" while charging. */
@Composable
private fun LimitLine(ctx: Context, d: WidgetData) {
    if (!d.electric || !d.hasLimit) return
    Spacer(GlanceModifier.height(4.dp))
    Text(
        ctx.getString(if (d.charging) R.string.live_target else R.string.limit_value, d.limit),
        style = TextStyle(color = if (d.charging) Blue else Muted, fontSize = 11.sp), maxLines = 1,
    )
}

/** While charging both widgets show the progress instead: level, bar up to the limit, time left and power. */
@Composable
private fun ChargingContent(ctx: Context, d: WidgetData) {
    Column(
        GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(Bg).padding(14.dp)
            .clickable(actionStartActivity(QuickCommand.open(ctx))),
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(d.name + " · " + ctx.getString(R.string.state_charging), style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1, modifier = GlanceModifier.defaultWeight())
            d.kw?.let { Text(Fmt.n(it, 1) + " kW", style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1) }
        }
        Spacer(GlanceModifier.defaultWeight())
        Big(d, 34)
        Spacer(GlanceModifier.height(8.dp))
        // bar up to the limit: filled share of the way to the limit
        val f = ((d.soc ?: 0).toFloat() / d.limit.coerceAtLeast(1)).coerceIn(0f, 1f)
        LinearProgressIndicator(progress = f, modifier = GlanceModifier.fillMaxWidth().height(8.dp).cornerRadius(4.dp), color = Green, backgroundColor = Track)
        Spacer(GlanceModifier.height(6.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            val left = d.fullAt?.let { ((it.at - System.currentTimeMillis() / 1000) / 60).coerceAtLeast(0) }
            val leftText = left?.let { m -> if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }
            Text(
                if (leftText != null) ctx.getString(R.string.widget_left, d.fullAt.level, Fmt.approx(d.fullAt.about, leftText)) else ctx.getString(R.string.live_target, d.limit),
                style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1, modifier = GlanceModifier.defaultWeight(),
            )
            d.fullAt?.let { Text(ctx.getString(R.string.widget_at, Fmt.clock(it)), style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1) }
        }
    }
}

/** Small widget (2×2 and larger): level, range, bar; the car fills the middle when there is room, a flat (2×1) widget shows no picture. */
class SmallWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override fun onCompositionError(context: Context, glanceId: GlanceId, appWidgetId: Int, throwable: Throwable) {
        Widgets.failed(throwable)
        super.onCompositionError(context, glanceId, appWidgetId, throwable)
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val seen = Widgets.asked.value
        val first = load(context)
        provideContent {
            val d by remember { newest(Widgets.asked, seen, { load(context) }, Widgets::failed) }.collectAsState(first)
            if (d.charging && d.electric) { ChargingContent(context, d); return@provideContent }
            val size = androidx.glance.LocalSize.current
            val roomy = size.height >= 150.dp
            Column(
                GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(Bg).padding(14.dp)
                    .clickable(actionStartActivity(QuickCommand.open(context))),
            ) {
                if (roomy) {
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(d.name, style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                        StatePill(context, d)
                    }
                    if (d.car != null) CarPicture(d, GlanceModifier.fillMaxWidth().defaultWeight().padding(vertical = 4.dp))
                    else Spacer(GlanceModifier.defaultWeight())
                } else Spacer(GlanceModifier.defaultWeight())
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Column(GlanceModifier.defaultWeight()) { Big(d, if (roomy) 30 else 26) }
                    val right = if (d.charging) d.fullAt?.let { Fmt.chargeAt(context, it) } else null
                    Text(right ?: Fmt.km(d.rangeKm), style = TextStyle(color = if (d.charging) Blue else Muted, fontSize = 12.sp), maxLines = 1)
                }
                Spacer(GlanceModifier.height(8.dp))
                Level(d)
            }
        }
    }
}

/** Large widget (4×2 and larger): state, level and range on top, the car in the middle, bar with limit and buttons below. */
class LargeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override fun onCompositionError(context: Context, glanceId: GlanceId, appWidgetId: Int, throwable: Throwable) {
        Widgets.failed(throwable)
        super.onCompositionError(context, glanceId, appWidgetId, throwable)
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val seen = Widgets.asked.value
        val first = load(context)
        provideContent {
            val d by remember { newest(Widgets.asked, seen, { load(context) }, Widgets::failed) }.collectAsState(first)
            if (d.charging && d.electric) { ChargingContent(context, d); return@provideContent }
            val size = androidx.glance.LocalSize.current
            val roomy = size.height >= 160.dp
            Column(
                GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(Bg).padding(14.dp)
                    .clickable(actionStartActivity(QuickCommand.open(context))),
            ) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(GlanceModifier.defaultWeight()) {
                        Text(d.name, style = TextStyle(color = TextC, fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                        StateLine(context, d)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Big(d, 28)
                        Text(Fmt.km(d.rangeKm), style = TextStyle(color = Muted, fontSize = 12.sp))
                    }
                }
                if (roomy && d.car != null) CarPicture(d, GlanceModifier.fillMaxWidth().defaultWeight().padding(vertical = 6.dp))
                else Spacer(GlanceModifier.defaultWeight())
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(GlanceModifier.defaultWeight()) {
                        Level(d)
                        LimitLine(context, d)
                    }
                    if (d.electric) {
                        Spacer(GlanceModifier.width(12.dp))
                        Action(context, R.drawable.ic_q_fan, d.climate, if (d.climate) Command.CLIMATE_OFF else Command.CLIMATE_ON, d.lockCommands)
                        Spacer(GlanceModifier.width(8.dp))
                        Action(context, R.drawable.ic_q_bolt, d.charging, if (d.charging) Command.CHARGE_STOP else Command.CHARGE_START, d.lockCommands)
                    }
                }
            }
        }
    }
}

/** Widget button: sends the command in the background. */
class CommandAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val cmd = parameters[KEY]?.let { n -> Command.entries.firstOrNull { it.name == n } } ?: return
        withContext(Dispatchers.Main) { QuickCommand.run(context, cmd) }
    }
    companion object { val KEY = ActionParameters.Key<String>("cmd") }
}

class SmallWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SmallWidget() }
class LargeWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LargeWidget() }

object Widgets {
    private val _asked = MutableStateFlow(0)
    /** Counts up each time the widgets should show what is new. */
    internal val asked: StateFlow<Int> = _asked.asStateFlow()

    suspend fun updateAll(ctx: Context) {
        _asked.update { it + 1 }
        try {
            SmallWidget().updateAll(ctx)
            LargeWidget().updateAll(ctx)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
    }

    internal fun failed(e: Throwable) = AppLog.add(LogEvent.ACTION_FAILED, "Widget · " + AppLog.place(e))
}

/**
 * What [load] gives each time [asked] moves on from [seen]. For some time after an update Glance only draws again what it has,
 * without asking the widget for its data, so an open widget has to look for itself. A failed one leaves what is shown.
 */
internal fun <T : Any> newest(asked: StateFlow<Int>, seen: Int, load: suspend () -> T, failed: (Throwable) -> Unit): Flow<T> =
    asked.dropWhile { it == seen }.mapNotNull {
        try { load() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e); null }
    }

private fun tmpPic() = app.plumen.tmpProp("debug.plumen.pic") == "1"
