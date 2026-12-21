package app.plumen.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.data.SecureStore
import java.util.concurrent.TimeUnit

/** Background status refresh every 15 minutes (the shortest period Android allows). */
class PollWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as PLumenApp).repository
        val s = repo.refresh()
        if (s != null && (s.charging || s.moving)) Scheduler.startChargeWatch(applicationContext, if (s.moving) 60 else 120)
        // Plugged in but silent for an hour: wake the car, then look again soon.
        if (runCatching { repo.autoWakeIfStale() }.getOrDefault(false)) Scheduler.startChargeWatch(applicationContext, 90)
        // After a planned departure: put the car's own delayed charging back.
        runCatching { repo.finishDeparture() }
        // Away from Home: the plan rests and must not hold back charging there.
        runCatching { repo.restDepartureAway() }
        return Result.success()
    }
}

/** Short-interval checks while the car charges (or drives): re-schedules itself until charging ends. */
class ChargeWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as PLumenApp).repository
        val next = repo.chargeWatchTick()
            ?: if (repo.status.value?.moving == true) 60L else null
        if (next != null) Scheduler.startChargeWatch(applicationContext, next)
        return Result.success()
    }
}

/** Daily update check; notifies once per new version. */
class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PLumenApp
        val s = app.repository.settings.value
        if (!s.autoUpdate) return Result.success()
        val rel = runCatching { app.updater.check(s.betaUpdates) }.getOrElse { return Result.retry() } ?: return Result.success()
        app.repository.putKv("update_checked", (System.currentTimeMillis() / 1000).toString())
        if (app.repository.kv("update_notified") != rel.version) {
            Notifier.show(applicationContext, Notifier.CH_UPDATES, 40,
                applicationContext.getString(R.string.notif_update_title, rel.version), applicationContext.getString(R.string.notif_update_text))
            app.repository.putKv("update_notified", rel.version)
        }
        return Result.success()
    }
}

/** Weekly automatic backup into the folder the user picked. */
class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val b = (applicationContext as PLumenApp).backup
        val folder = b.folder ?: return Result.success()
        if (!b.auto) return Result.success()
        return runCatching { b.writeToFolder(android.net.Uri.parse(folder)) }.fold({ Result.success() }, { Result.retry() })
    }
}

object Scheduler {
    fun scheduleBackup(ctx: Context, on: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!on) { wm.cancelUniqueWork("backup"); return }
        val req = PeriodicWorkRequestBuilder<BackupWorker>(7, TimeUnit.DAYS).build()
        wm.enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun scheduleUpdates(ctx: Context, on: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!on) { wm.cancelUniqueWork("updates"); return }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS).setConstraints(net).build()
        wm.enqueueUniquePeriodicWork("updates", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePolling(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<PollWorker>(15, TimeUnit.MINUTES).setConstraints(net).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("poll", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun startChargeWatch(ctx: Context, delaySec: Long) {
        val req = OneTimeWorkRequestBuilder<ChargeWatchWorker>().setInitialDelay(delaySec, TimeUnit.SECONDS).setConstraints(net).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("charge-watch", ExistingWorkPolicy.REPLACE, req)
    }
}
