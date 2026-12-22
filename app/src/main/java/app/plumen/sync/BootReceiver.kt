package app.plumen.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Alarms are lost when the phone restarts: look at once whether the charge guard has to go on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Scheduler.chargeWatchNow(context)
    }
}
