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
    /** [at]: epoch seconds, null cancels it. */
    fun set(ctx: Context, at: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, ChargeAlarmReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (at == null) am.cancel(pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, pi)
    }
}

class ChargeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Scheduler.chargeWatchNow(context)
}
