package app.plumen.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.plumen.MainActivity
import app.plumen.R

object Notifier {
    const val CH_CHARGING = "charging"
    const val CH_ALERTS = "alerts"
    const val CH_SERVICE = "service"
    const val CH_UPDATES = "updates"
    const val CH_LIVE = "live"
    const val CH_REMINDERS = "reminders"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_CHARGING, ctx.getString(R.string.channel_charging), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, ctx.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, ctx.getString(R.string.channel_service), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_UPDATES, ctx.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_LIVE, ctx.getString(R.string.channel_live), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_REMINDERS, ctx.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun show(ctx: Context, channel: String, id: Int, title: String, text: String, action: Pair<String, PendingIntent>? = null, /** Where a tap leads in the app. */ tab: String? = null, /** Or outside of it. */ page: Intent? = null) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        val pi = if (page != null) PendingIntent.getActivity(ctx, id, page, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        else if (tab == null) PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        else PendingIntent.getActivity(ctx, id, app.plumen.quick.QuickCommand.open(ctx, tab = tab), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .apply { if (action != null) addAction(0, action.first, action.second) }
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
            .onSuccess { app.plumen.core.AppLog.add(app.plumen.core.LogEvent.NOTIFICATION, title) }
    }
}
