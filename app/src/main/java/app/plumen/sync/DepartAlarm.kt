package app.plumen.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.plumen.PLumenApp
import app.plumen.domain.DeparturePlan
import app.plumen.remote.Command
import kotlinx.coroutines.launch

/**
 * Phone alarms for a planned departure: start charging (backup for the car's own delayed start)
 * and turn on the climate. Inexact but allowed in Doze, so no special alarm permission is needed;
 * Android may shift them by a few minutes.
 */
object DepartAlarm {
    const val ACTION_CHARGE = "app.plumen.DEPART_CHARGE"
    const val ACTION_CLIMATE = "app.plumen.DEPART_CLIMATE"
    const val ACTION_FINISH = "app.plumen.DEPART_FINISH"

    fun schedule(ctx: Context, plan: DeparturePlan?) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pending(ctx, ACTION_CHARGE))
        am.cancel(pending(ctx, ACTION_CLIMATE))
        am.cancel(pending(ctx, ACTION_FINISH))
        if (plan == null) return
        val now = System.currentTimeMillis() / 1000
        plan.startTs?.takeIf { it > now + 60 }?.let { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it * 1000, pending(ctx, ACTION_CHARGE)) }
        plan.climateTs?.takeIf { it > now }?.let { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it * 1000, pending(ctx, ACTION_CLIMATE)) }
        // Shortly after departure: put the car's own delayed charging back (the poll does it too).
        if (plan.delayedSet) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, (maxOf(plan.departTs, now) + 300) * 1000, pending(ctx, ACTION_FINISH))
    }

    private fun pending(ctx: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, action.hashCode(), Intent(ctx, DepartReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Runs the departure steps when their alarm fires, and sets the alarms again after a restart. */
class DepartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PLumenApp
        val done = goAsync()
        app.appScope.launch {
            try {
                val repo = app.repository
                val plan = repo.departure()
                val now = System.currentTimeMillis() / 1000
                // Away from Home the plan rests (it stays saved and works again at Home).
                val away = intent.action != DepartAlarm.ACTION_FINISH && repo.carAtHome() == false
                when (intent.action) {
                    DepartAlarm.ACTION_CHARGE -> if (!away && plan?.startTs != null && now >= plan.startTs - 600 && now < plan.departTs) {
                        // Only if the car is plugged in and has not started by itself.
                        val s = runCatching { repo.refresh() }.getOrNull()
                        if (s != null && s.plugged && !s.charging) {
                            val r = repo.send(Command.CHARGE_START)
                            if (r.ok) Scheduler.startChargeWatch(context, 90)
                        } else if (s?.charging == true) Scheduler.startChargeWatch(context, 90)
                    }
                    DepartAlarm.ACTION_CLIMATE -> if (!away && plan?.precondition == true && plan.climateTs != null && now >= plan.climateTs - 600 && now < plan.departTs) {
                        repo.send(Command.CLIMATE_ON)
                    }
                    DepartAlarm.ACTION_FINISH -> repo.finishDeparture()
                }
            } finally {
                done.finish()
            }
        }
    }
}

/** Alarms are lost when the phone restarts or the app is updated: set them again. */
class DepartBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Scheduler.chargeWatchNow(context)
        val app = context.applicationContext as PLumenApp
        val done = goAsync()
        app.appScope.launch {
            try { DepartAlarm.schedule(context, app.repository.storedDeparture()) } finally { done.finish() }
        }
    }
}
