package app.plumen.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Background work is held back for hours while the phone lies still at night. This alarm still
 * goes off then and runs the check that must not be missed: the hourly wake-up of the car, and the
 * moment the charge limit should be reached.
 */
object ChargeAlarm {
    /**
     * Whether alarms come on time. From Android 12 on, others may come up to an hour late. Apps
     * whose battery optimisation is off may set exact ones without a further permission.
     */
    fun exact(ctx: Context): Boolean =
        android.os.Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /** [at]: epoch seconds, null cancels it. */
    fun set(ctx: Context, at: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, ChargeAlarmReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (at == null) am.cancel(pi) else if (exact(ctx)) {
            runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, pi) }
                .onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, pi) }
        } else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, pi)
    }
}

/** The alarm of the charge guard went off. */
class ChargeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // If Android ends the check before it has planned the next one, this brings it back.
        ChargeAlarm.set(context, System.currentTimeMillis() / 1000 + 1200)
        Scheduler.chargeWatchNow(context)
    }
}
