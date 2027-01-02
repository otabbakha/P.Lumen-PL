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
import app.plumen.BuildConfig
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.core.AppLog
import app.plumen.core.LogEvent
import app.plumen.core.LogText
import app.plumen.update.PlayStore
import java.util.concurrent.TimeUnit

/** Background status refresh every 15 minutes (the shortest period Android allows). */
class PollWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as PLumenApp).repository
        AppLog.add(LogEvent.BACKGROUND_RUN, LogText.EVERY_15_MIN.arg)
        // Reads the status; plugged in, it also guards the charge limit and wakes a silent car.
        Scheduler.chargeWatchNext(applicationContext, repo.chargeWatchTick())
        runCatching { repo.remindService() }
        if (!repo.demo) try { repo.remote.keepAlive() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { /* the next run tries again */ }
        runCatching { repo.readLevels() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        val s = repo.status.value
        val at = s?.latitude?.let { la -> s.longitude?.let { lo -> la to lo } }
        if (!repo.demo && at != null && s.powertrain != app.plumen.domain.Powertrain.COMBUSTION) repo.chargerFiles.keep(at.first, at.second)
        return Result.success()
    }
}

/** Checks while the car is plugged in (or drives): re-schedules itself until it is unplugged and parked. */
class ChargeWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as PLumenApp).repository
        AppLog.add(LogEvent.BACKGROUND_RUN, LogText.PLUGGED_IN.arg)
        var next = repo.chargeWatchTick()
        // After a command, wait here for the car's answer: with the phone asleep, a new job could come hours later.
        // Two rounds at most: a job may run for ten minutes, and each command can take more than one.
        var rounds = 0
        while (next != null && next.awaitCar && rounds++ < 2) {
            // Before waiting: if Android ends this job meanwhile, the alarm still brings the next check.
            ChargeAlarm.set(applicationContext, next.alarmAt)
            kotlinx.coroutines.delay(next.delaySec * 1000)
            next = repo.chargeWatchTick()
        }
        Scheduler.chargeWatchNext(applicationContext, next)
        return Result.success()
    }
}

/** Daily update check; notifies once per new version. The version from Google Play only points there. */
class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PLumenApp
        val s = app.repository.settings.value
        if (!s.autoUpdate) return Result.success()
        if (BuildConfig.PLAY) {
            app.playUpdate.look(System.currentTimeMillis() / 1000) { app.updater.playVersions() }?.let {
                Notifier.show(applicationContext, Notifier.CH_UPDATES, 40, applicationContext.getString(R.string.notif_update_title, it), applicationContext.getString(R.string.notif_update_play), page = PlayStore.page(applicationContext))
            }
            return Result.success()
        }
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
        if (!b.auto) return Result.success()
        try { b.writeAuto() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            if (runAttemptCount < TRIES - 1) return Result.retry()
            if (b.autoFailed(System.currentTimeMillis() / 1000)) Notifier.show(
                applicationContext, Notifier.CH_REMINDERS, ID_FAILED, applicationContext.getString(R.string.backup_failed_title), applicationContext.getString(R.string.backup_failed_text), tab = "backup",
            )
        }
        // After a failure the next try is a week later, or at once with another folder.
        return Result.success()
    }

    private companion object {
        const val TRIES = 3
        const val ID_FAILED = 36
    }
}

object Scheduler {
    /** Next to the usual P.Lumen nothing runs in the background: that one does it already. */
    private val off = BuildConfig.BESIDE

    /** [again]: starts anew, with the first backup after [delayMin] minutes; otherwise a running schedule stays as it is. */
    fun scheduleBackup(ctx: Context, on: Boolean, again: Boolean = false, delayMin: Long = 0) {
        if (off) return
        val wm = WorkManager.getInstance(ctx)
        if (!on) { wm.cancelUniqueWork("backup"); return }
        val req = PeriodicWorkRequestBuilder<BackupWorker>(7, TimeUnit.DAYS).setInitialDelay(delayMin, TimeUnit.MINUTES).build()
        wm.enqueueUniquePeriodicWork("backup", if (again) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun scheduleUpdates(ctx: Context, on: Boolean) {
        if (off) return
        val wm = WorkManager.getInstance(ctx)
        if (!on) { wm.cancelUniqueWork("updates"); return }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS).setConstraints(net).build()
        wm.enqueueUniquePeriodicWork("updates", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePolling(ctx: Context) {
        if (off) return
        val req = PeriodicWorkRequestBuilder<PollWorker>(15, TimeUnit.MINUTES).setConstraints(net).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("poll", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** The next check as the guard wants it; null ends the watch. */
    fun chargeWatchNext(ctx: Context, next: WatchNext?) {
        if (off) return
        ChargeAlarm.set(ctx, next?.alarmAt)
        if (next != null) startChargeWatch(ctx, next.delaySec)
    }

    /** At once, also while the phone sleeps (from the alarm). Its own name, so it never cancels a running check. */
    fun chargeWatchNow(ctx: Context) {
        if (off) return
        val req = OneTimeWorkRequestBuilder<ChargeWatchWorker>().setConstraints(net)
            // Before Android 12 this would need a foreground service.
            .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("charge-alarm", ExistingWorkPolicy.KEEP, req)
    }

    fun startChargeWatch(ctx: Context, delaySec: Long) {
        if (off) return
        val req = OneTimeWorkRequestBuilder<ChargeWatchWorker>().setInitialDelay(delaySec, TimeUnit.SECONDS).setConstraints(net).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("charge-watch", ExistingWorkPolicy.REPLACE, req)
    }
}
