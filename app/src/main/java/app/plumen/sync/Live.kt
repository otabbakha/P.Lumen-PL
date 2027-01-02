package app.plumen.sync

import app.plumen.ui.screens.known
import app.plumen.ui.screens.findMeal
import app.plumen.ui.screens.ahead
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.db.Charge
import app.plumen.domain.ChargeTarget
import app.plumen.domain.Powertrain
import app.plumen.domain.PriceAsk
import app.plumen.domain.VehicleStatus
import app.plumen.quick.QuickCommand
import app.plumen.remote.Command
import app.plumen.ui.Fmt
import app.plumen.widget.Widgets
import java.util.Calendar
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Everything that follows a fresh vehicle status: the ongoing charging notification (shown as a
 * Live Update on Android 16 and in the Samsung Now Bar), the smart reminders and the widgets.
 */
object Live {
    private const val ID_LIVE = 50
    private const val ID_LIMIT = 30
    private const val ID_INTERRUPTED = 31
    private const val ID_LOW = 32
    private const val ID_UNLOCKED = 33
    private const val ID_FROST = 34

    suspend fun after(ctx: Context, repo: Repository, prev: VehicleStatus?, new: VehicleStatus, now: Long) {
        runCatching { charging(ctx, repo, prev, new, now) }
        runCatching { reminders(ctx, repo, prev, new, now) }
        runCatching { Widgets.updateAll(ctx) }
        eatLater(ctx, repo, new, now)
    }

    /** One look at a time, beside the reading of the car: nothing waits for the answer of the route service. */
    private fun eatLater(ctx: Context, repo: Repository, s: VehicleStatus, now: Long) {
        if (!repo.settings.value.notifyCharging || !s.charging || s.moving) return
        val scope = (ctx.applicationContext as? app.plumen.PLumenApp)?.appScope ?: return
        if (!eating.compareAndSet(false, true)) return
        scope.launch {
            try { runCatching { withTimeoutOrNull(EAT_MS) { eatAhead(ctx, repo, s, now) } } } finally { eating.set(false) }
        }
    }

    /** Which try to look for food at [stop] this is, by the [entry] of the ones before: null after an answer or [EAT_TRIES] tries. */
    internal fun eatTry(entry: String?, stop: String): Int? =
        ((entry?.takeIf { it.substringBeforeLast(' ') == stop }?.substringAfterLast(' ')?.toIntOrNull() ?: 0) + 1).takeIf { it <= EAT_TRIES }

    /**
     * While the car charges at a stop of the route: the next one falls into a time to eat, there is nothing there, and another
     * station has something. Looked for once at every stop and told once for every meal; never on the road.
     */
    private suspend fun eatAhead(ctx: Context, repo: Repository, s: VehicleStatus, now: Long) {
        if (!allowed(ctx)) return
        val at = repo.stopsDone()?.takeIf { it.hold?.running == true && it.hold.stop != null } ?: return
        val plan = withContext(Dispatchers.IO) { app.plumen.ui.screens.RouteStore(ctx).load(repo.vehicleId, now) }?.planned?.takeIf { it.at == at.at } ?: return
        val (done, late) = plan.ahead(at, s.soc, now)
        val zone = java.time.ZoneId.systemDefault()
        val looked = "${plan.at} ${at.hold!!.stop}"
        repo.putKv(EAT_LOOKED, "$looked ${eatTry(repo.kv(EAT_LOOKED), looked) ?: return}")
        val meal = withContext(Dispatchers.Default) { plan.known(app.plumen.route.Routing::detours, { findMeal(done, zone, late) }) { listOfNotNull(it?.choice) } }.second
        repo.putKv(EAT_LOOKED, "$looked $EAT_TRIES")
        val mark = "${plan.at} ${meal?.key ?: return}"
        if (repo.kv(EAT_TOLD) == mark) return
        repo.putKv(EAT_TOLD, mark)
        val more = meal.choice.minutes ?: 0
        val change = PendingIntent.getActivity(ctx, ID_EAT, QuickCommand.open(ctx, tab = EAT_TAB), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        Notifier.show(ctx, Notifier.CH_CHARGING, ID_EAT + 1, ctx.getString(R.string.route_eat),
            if (more > 0) ctx.getString(R.string.route_eat_text, more) else ctx.getString(R.string.route_eat_text_same),
            ctx.getString(R.string.route_change_stop) to change, tab = "map")
    }

    fun tmpEat(ctx: Context) {
        val more = 4
        val change = PendingIntent.getActivity(ctx, ID_EAT, QuickCommand.open(ctx, tab = EAT_TAB), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        Notifier.show(ctx, Notifier.CH_CHARGING, ID_EAT + 1, ctx.getString(R.string.route_eat),
            if (more > 0) ctx.getString(R.string.route_eat_text, more) else ctx.getString(R.string.route_eat_text_same),
            ctx.getString(R.string.route_change_stop) to change, tab = "map")
    }

    /** Changes the stop on the map, as the button on the card there. */
    const val EAT_TAB = "eat"
    private const val ID_EAT = 70
    private const val EAT_MS = 30_000L
    private const val EAT_TRIES = 3
    private val eating = java.util.concurrent.atomic.AtomicBoolean()
    private const val EAT_LOOKED = "raw:eat_looked"
    private const val EAT_TOLD = "raw:eat_told"

    /** The same reading again after the user changed a setting that the notification or the widgets show. */
    suspend fun again(ctx: Context, repo: Repository, s: VehicleStatus, now: Long) {
        runCatching { charging(ctx, repo, null, s, now) }
        runCatching { Widgets.updateAll(ctx) }
    }

    // ---------------- live charging ----------------

    private suspend fun charging(ctx: Context, repo: Repository, prev: VehicleStatus?, new: VehicleStatus, now: Long) {
        val s = repo.settings.value
        val connected = new.connected
        val nm = NotificationManagerCompat.from(ctx)
        if (!connected) {
            nm.cancel(ID_LIVE)
            // Summary once the cable is pulled.
            if (prev != null && prev.connected && s.notifyCharging) {
                val last = repo.db.charges().latest(repo.vehicleId)
                // Once per charge: one that is only continued without more energy was told already.
                val told = "charge_done:${repo.vehicleId}"; val mark = last?.let { "${it.id};${Fmt.n(it.kwh, 1)}" }
                if (last != null && last.kind == "charge" && last.endTs != null && (last.kwh ?: 0.0) > 0.2 && repo.kv(told) != mark) {
                    repo.putKv(told, mark!!)
                    val course = repo.chargeCourse(last)
                    Notifier.show(ctx, Notifier.CH_CHARGING, ID_LIVE + 1,
                        ctx.getString(R.string.notif_charge_done_title),
                        listOfNotNull(
                            "+" + Fmt.n(last.kwh, 1) + " kWh",
                            app.plumen.domain.ChargeCalc.seconds(last, now, course.pauses)?.let { Fmt.approx(course.about, Fmt.duration(it)) },
                            last.cost?.let { Fmt.money(it) },
                        ).joinToString(" · "))
                }
            }
            return
        }
        if (!s.liveCharging || !allowed(ctx)) { nm.cancel(ID_LIVE); return }
        val session = repo.db.charges().running(repo.vehicleId)
        val soc = new.soc?.toInt() ?: return
        val limit = if (s.chargeLimit > 0) s.chargeLimit else 100
        val name = repo.vehicle?.label ?: ctx.getString(R.string.app_name)
        val title = if (new.charging) ctx.getString(R.string.live_charging_title, name, soc) else ctx.getString(R.string.live_plugged_title, name, soc)
        // Ended by the car itself, maybe at its own limit: it does not go on to the target of the app.
        val finished = new.chargeFinished && !new.charging
        val parts = listOfNotNull(
            power(session, new, now, session?.let { repo.chargeCourse(it).pauses } ?: 0)?.let { "Ø " + Fmt.n(it, 1) + " kW" },
            session?.kwh?.takeIf { it > 0.05 }?.let { "+" + Fmt.n(it, 1) + " kWh" },
            new.reachAt(limit, now)?.let { Fmt.chargeAt(ctx, it) },
            session?.cost?.takeIf { it > 0.01 }?.let { Fmt.money(it) },
        )
        val open = PendingIntent.getActivity(ctx, 0, QuickCommand.open(ctx), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(ctx, Notifier.CH_LIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(parts.joinToString(" · ").ifEmpty { if (finished) null else ctx.getString(R.string.live_target, limit) })
            // Only beside other values; without any, the text itself is the target.
            .setSubText(if (parts.isEmpty() || finished) null else ctx.getString(R.string.live_target, limit))
            .setProgress(100, soc, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open)
            .addExtras(Bundle().apply {
                // Android 16: ask for a promoted "Live Update" (status bar chip, lock screen; Samsung Now Bar).
                putBoolean("android.requestPromotedOngoing", true)
                putString("android.shortCriticalText", "$soc %")
            })
        if (new.charging) b.addAction(0, ctx.getString(R.string.live_stop), action(ctx, repo, Command.CHARGE_STOP, 1))
        else if (soc < limit && !finished) b.addAction(0, ctx.getString(R.string.action_charge), action(ctx, repo, Command.CHARGE_START, 2))
        runCatching { nm.notify(ID_LIVE, b.build()) }
    }

    /** Average charging power of the running session (kWh added / hours). */
    private fun power(c: Charge?, s: VehicleStatus, now: Long, pauses: Long): Double? =
        if (s.charging) app.plumen.domain.ChargeCalc.runningKw(c, s, now, pauses) else c?.let { app.plumen.domain.ChargeCalc.averageKw(it, now, pauses) }

    // ---------------- reminders ----------------

    private suspend fun reminders(ctx: Context, repo: Repository, prev: VehicleStatus?, new: VehicleStatus, now: Long) {
        val s = repo.settings.value
        val electric = new.powertrain != Powertrain.COMBUSTION
        val soc = new.soc
        val connected = new.connected
        val limit = if (s.chargeLimit > 0) s.chargeLimit else 100
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val today = "%d-%d".format(cal.get(Calendar.YEAR), cal.get(Calendar.DAY_OF_YEAR))
        val vid = repo.vehicleId

        // battery low and not plugged in (evenings, optionally only at home)
        if (s.remindLow && electric && soc != null && !connected && !new.inUse && soc < s.remindLowPct && hour >= s.remindLowHour) {
            val home = !s.remindLowHome || s.weatherPlace.isEmpty() || near(new.latitude, new.longitude, s.weatherLat, s.weatherLon, 5.0)
            if (home && repo.kv("rem_low:$vid") != today) {
                repo.putKv("rem_low:$vid", today)
                Notifier.show(ctx, Notifier.CH_REMINDERS, ID_LOW, ctx.getString(R.string.rem_low_title, soc.toInt()), ctx.getString(R.string.rem_low_text))
            }
        }
        val session = if (connected) repo.db.charges().running(vid) else null
        // At a fast charger: enough for the planned route, or the limit, while the car goes on charging.
        val goal = if (electric && session != null && (new.dcCharging || session.dc == true)) target(ctx, repo, new, now) else null
        if (new.charging && goal?.reached == true) targetReached(ctx, repo, goal)
        // charge limit reached
        val stopAt = goal?.limit?.takeIf { it > 0 } ?: limit
        if (s.remindLimit && electric && connected && !new.charging && soc != null && soc >= stopAt && session != null && (told(repo, session) ?: 0) < stopAt) {
            repo.putKv("rem_limit:$vid", "${session.startTs} $stopAt")
            Notifier.show(ctx, Notifier.CH_CHARGING, ID_LIMIT, ctx.getString(R.string.notif_limit_title, soc.toInt()), ctx.getString(R.string.notif_limit_text, stopAt))
        }
        // charging stopped before the limit while still plugged in, but not ended by the car itself, and unless this charge was already said to be enough
        if (s.remindInterrupted && electric && prev?.charging == true && !new.charging && !new.chargeFinished && new.cable && soc != null && soc < limit - 2 && session?.let { told(repo, it) } == null) {
            Notifier.show(ctx, Notifier.CH_REMINDERS, ID_INTERRUPTED, ctx.getString(R.string.rem_interrupted_title), ctx.getString(R.string.rem_interrupted_text, soc.toInt()),
                ctx.getString(R.string.action_charge) to action(ctx, repo, Command.CHARGE_START, 12))
        }
        // what a kWh costs at this fast charger
        repo.priceAskAfter(new)?.let { askPrice(ctx, it) }
        // not locked 10 minutes after parking
        val parkAt = repo.kv("park_at:$vid")?.toLongOrNull()
        if (s.remindUnlocked && new.doorsLocked == false && !new.inUse && parkAt != null && now - parkAt >= 600 &&
            repo.kv("rem_unlock:$vid") != parkAt.toString()) {
            repo.putKv("rem_unlock:$vid", parkAt.toString())
            Notifier.show(ctx, Notifier.CH_REMINDERS, ID_UNLOCKED, ctx.getString(R.string.rem_unlocked_title), ctx.getString(R.string.rem_unlocked_text),
                (ctx.getString(R.string.action_lock) to action(ctx, repo, Command.LOCK, 13)).takeIf { "DOORS" !in s.unsupported && ("DOORS" !in repo.missing.value || "DOORS" in s.keepShown) })
        }
        // frost in the morning
        val temp = repo.weather.value?.tempC ?: new.outsideTemp
        if (s.remindFrost && electric && hour in 6..8 && temp != null && temp < 0.5 && !new.inUse && repo.kv("rem_frost:$vid") != today) {
            repo.putKv("rem_frost:$vid", today)
            Notifier.show(ctx, Notifier.CH_REMINDERS, ID_FROST, ctx.getString(R.string.rem_frost_title, Fmt.n(temp, 0)), ctx.getString(R.string.rem_frost_text),
                ctx.getString(R.string.action_climate_on) to action(ctx, repo, Command.CLIMATE_ON, 14))
        }
    }

    /** The running charge at a fast charger: [target] to tell the user about, null when that is off or done, and the charge [limit] that counts here. */
    internal class Goal(val charge: Charge, val target: ChargeTarget?, val reached: Boolean, val limit: Int)

    internal suspend fun target(ctx: Context, repo: Repository, s: VehicleStatus, now: Long): Goal? {
        val charge = repo.db.charges().running(repo.vehicleId) ?: return null
        val set = repo.settings.value
        val plan = runCatching { app.plumen.ui.screens.RouteStore(ctx).load(repo.vehicleId, now) }.getOrNull()?.planned
        val stop = ChargeTarget.stop(s, charge.startTs, plan?.targets().orEmpty())
        val target = ChargeTarget.of(set.chargeLimit, stop)
        val open = set.remindLimit && ChargeTarget.open(target, charge.socStart, told(repo, charge))
        return Goal(charge, target.takeIf { open }, (s.soc ?: 0.0) >= target.soc, ChargeTarget.limitAt(set.chargeLimit, stop))
    }

    /** The level the user was told about during this [charge], or null. Older versions only kept its start. */
    private suspend fun told(repo: Repository, charge: Charge): Int? = ChargeTarget.told(repo.kv("rem_limit:${charge.vehicleId}"), charge)

    /** [about]: the car did not answer, the level is worked out from the charging speed. */
    internal suspend fun targetReached(ctx: Context, repo: Repository, g: Goal, about: Boolean = false) {
        val t = g.target ?: return
        repo.putKv("rem_limit:${g.charge.vehicleId}", "${g.charge.startTs} ${t.soc}")
        Notifier.show(ctx, Notifier.CH_CHARGING, ID_LIMIT, Fmt.approx(about, ctx.getString(R.string.notif_target_title, t.soc)), ctx.getString(when (t.why) {
            ChargeTarget.Why.NEXT_STOP -> R.string.notif_target_stop
            ChargeTarget.Why.DESTINATION -> R.string.notif_target_destination
            ChargeTarget.Why.LIMIT -> R.string.notif_target_limit
            ChargeTarget.Why.SLOWER -> R.string.notif_target_slower
        }))
    }

    /** Prices to tap; they are saved without opening the app. A price is no command, so the app lock for commands does not count here. */
    private fun askPrice(ctx: Context, a: PriceAsk) {
        if (!allowed(ctx)) return
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun answer(code: Int, price: Double?) = PendingIntent.getBroadcast(ctx, code, Intent(ctx, PriceReceiver::class.java).putExtra(PriceReceiver.CHARGE, a.startTs).apply { if (price != null) putExtra(PriceReceiver.PRICE, price) }, flags)
        val sheet = PendingIntent.getActivity(ctx, ID_PRICE, QuickCommand.open(ctx, tab = PRICE_TAB + a.startTs), flags)
        val text = ctx.getString(R.string.price_ask_text)
        val b = NotificationCompat.Builder(ctx, Notifier.CH_CHARGING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.price_ask_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(sheet)
            .setDeleteIntent(answer(ID_PRICE, null))
            .setAutoCancel(true)
        a.prices.forEachIndexed { i, v -> b.addAction(0, Fmt.shortPrice(v), answer(ID_PRICE + 1 + i, v)) }
        b.addAction(0, ctx.getString(R.string.price_other), sheet)
        runCatching { NotificationManagerCompat.from(ctx).notify(ID_PRICE, b.build()) }
            .onSuccess { app.plumen.core.AppLog.add(app.plumen.core.LogEvent.NOTIFICATION, ctx.getString(R.string.price_ask_title)) }
    }

    fun closePrice(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_PRICE)

    /** In the place of the question, for a moment. */
    internal fun priceSaved(ctx: Context, price: Double) {
        if (!allowed(ctx)) return
        val b = NotificationCompat.Builder(ctx, Notifier.CH_CHARGING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.price_saved, Fmt.shortPrice(price) + "/kWh"))
            .setSilent(true).setAutoCancel(true).setTimeoutAfter(5000)
        runCatching { NotificationManagerCompat.from(ctx).notify(ID_PRICE, b.build()) }
    }

    /** Opens the sheet of the charge that began then, at its price. */
    const val PRICE_TAB = "price:"
    private const val ID_PRICE = 60

    private fun near(lat: Double?, lon: Double?, lat2: Double, lon2: Double, km: Double): Boolean {
        if (lat == null || lon == null) return true
        val dx = (lon - lon2) * 111.3 * cos(Math.toRadians(lat))
        val dy = (lat - lat2) * 111.3
        return sqrt(dx * dx + dy * dy) <= km
    }

    private fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Notification button: in the background, or through the app when the app lock asks for an unlock first. */
    private fun action(ctx: Context, repo: Repository, cmd: Command, code: Int): PendingIntent {
        val locked = repo.settings.value.lockMode.onCommands
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (locked) PendingIntent.getActivity(ctx, code, QuickCommand.open(ctx, cmd), flags)
        else PendingIntent.getBroadcast(ctx, code, Intent(ctx, ActionReceiver::class.java).putExtra(QuickCommand.EXTRA, cmd.name), flags)
    }
}

/** Buttons in notifications: sends the command (or opens the app first when the app lock asks for it). */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cmd = intent.getStringExtra(QuickCommand.EXTRA)?.let { n -> Command.entries.firstOrNull { it.name == n } } ?: return
        QuickCommand.run(context, cmd)
    }
}

/** Answers to "What does charging cost here?": a price, or none when the notification was swiped away. */
class PriceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val start = intent.getLongExtra(CHARGE, 0L)
        val price = if (intent.hasExtra(PRICE)) intent.getDoubleExtra(PRICE, -1.0) else null
        val app = context.applicationContext as app.plumen.PLumenApp
        val pending = goAsync()
        app.appScope.launch {
            try {
                if (price == null) app.repository.putAwayPriceAsk(start)
                else if (app.repository.answerPrice(start, price)) Live.priceSaved(app, price)
                else Live.closePrice(app)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { Live.closePrice(app) } finally { pending.finish() }
        }
    }

    companion object {
        const val CHARGE = "plumen.charge"
        const val PRICE = "plumen.price"
    }
}
