package app.plumen.ui

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.data.AppSettings
import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import app.plumen.db.VehicleAlert
import app.plumen.remote.Command
import app.plumen.remote.CommandPhase
import app.plumen.remote.RemoteBlock
import app.plumen.sync.Scheduler
import app.plumen.data.SecureStore
import app.plumen.update.AppRelease
import app.plumen.update.UpdateException
import app.plumen.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One-off message shown as a snackbar. */
data class UiMessage(@StringRes val res: Int, val arg: String? = null, val arg2: String? = null, val more: List<String> = emptyList(), val id: Long = System.nanoTime())

data class Toast(@StringRes val res: Int, val arg: String? = null, val good: Boolean? = null, val error: Boolean = false, val id: Long = System.nanoTime())

data class RemoteInfo(val block: RemoteBlock, val codesToday: Int)

data class BackupUi(
    val busy: Boolean = false,
    val last: Long = 0,
    val auto: Boolean = false,
    val folderName: String? = null,
    /** A picked backup file waiting for "replace" or "merge". */
    val pending: Pair<android.net.Uri, app.plumen.data.BackupInfo>? = null,
)

/** Removing trips that are saved twice: first a checked backup, then the preview, then the question. */
data class CleanupUi(
    val busy: Boolean = true,
    /** The backup could not be written; there is no preview then. */
    val failed: Boolean = false,
    val saved: app.plumen.data.Backup.SafeCopy? = null,
    val trips: List<Trip> = emptyList(),
    val plan: app.plumen.domain.TripCleanup.Plan? = null,
)

data class UpdateUi(
    val checking: Boolean = false,
    val release: AppRelease? = null,
    val upToDate: Boolean = false,
    /** 0..1 while downloading, null otherwise. */
    val progress: Float? = null,
    val lastCheck: Long? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val repo = (app as PLumenApp).repository

    val settings: StateFlow<AppSettings> = repo.settings.state
    val status = repo.status
    val vehicles = repo.vehicles
    val maintenance = repo.maintenance
    val loginState = repo.loginState
    val lastError = repo.lastError
    val weather = repo.weather

    private val vehicleId = settings.map { it.selectedVehicleId }.distinctUntilChanged()

    val trips: StateFlow<List<Trip>> = vehicleId.flatMapLatest { repo.db.trips().observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val charges: StateFlow<List<Charge>> = vehicleId.flatMapLatest { repo.db.charges().observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val alerts: StateFlow<List<VehicleAlert>> = vehicleId.flatMapLatest { repo.db.alerts().observeActive(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()
    private val _busy = MutableStateFlow<Command?>(null)
    val busy = _busy.asStateFlow()
    private val _message = MutableStateFlow<UiMessage?>(null)
    val message = _message.asStateFlow()
    /** Small pop-up at the bottom right (update check result). [UiMessage.good]: true = news, false = nothing new, null = hint. */
    private val _toast = MutableStateFlow<Toast?>(null)
    val toast = _toast.asStateFlow()
    fun consumeToast(t: Toast) { if (_toast.value?.id == t.id) _toast.value = null }
    private val _remote = MutableStateFlow(remoteInfo())
    val remote = _remote.asStateFlow()

    private val plumen get() = getApplication<PLumenApp>()
    private val _update = MutableStateFlow(UpdateUi())
    val updateUi = _update.asStateFlow()

    init {
        viewModelScope.launch { _update.value = _update.value.copy(lastCheck = repo.kv("update_checked")?.toLongOrNull()) }
        // Betas come often: look for a new one every time the app starts.
        if (settings.value.betaUpdates) checkUpdate(announce = true)
        // Updates come from the public download repository now; an old access token is not needed any more.
        plumen.store.put(SecureStore.GITHUB_TOKEN, null)
    }

    fun setAutoUpdate(on: Boolean) {
        update { it.copy(autoUpdate = on) }
        Scheduler.scheduleUpdates(getApplication(), on)
    }

    /** [manual]: started by the user, who then gets the result as a pop-up. */
    /** [announce]: also pop up when a new version is found (used for the beta check at start). */
    fun checkUpdate(manual: Boolean = false, announce: Boolean = false) = viewModelScope.launch {
        if (_update.value.checking) return@launch
        _update.value = _update.value.copy(checking = true, upToDate = false)
        try {
            val started = System.currentTimeMillis()
            val rel = plumen.updater.check(settings.value.betaUpdates)
            // Let the spinner turn at least briefly, so a fast answer does not look like nothing happened.
            (700 - (System.currentTimeMillis() - started)).takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
            val now = System.currentTimeMillis() / 1000
            repo.putKv("update_checked", now.toString())
            _update.value = _update.value.copy(release = rel, upToDate = rel == null, lastCheck = now)
            if (!manual && announce && rel != null) _toast.value = Toast(R.string.toast_new_version, rel.version, good = true)
            if (manual) _toast.value = if (rel != null) Toast(R.string.toast_new_version, rel.version, good = true) else Toast(R.string.toast_no_update, good = false)
        } catch (e: UpdateException) {
            // Same pop-up as the result, so a failed check is never silent.
            _toast.value = Toast(R.string.toast_update_failed, e.message, error = true)
        } catch (e: Exception) {
            _toast.value = Toast(R.string.toast_update_failed, e.message ?: e.javaClass.simpleName, error = true)
        } finally {
            _update.value = _update.value.copy(checking = false)
            markChecked()
        }
    }

    /** "Last check" shows every attempt, also one that found nothing or failed. */
    private suspend fun markChecked() {
        val now = System.currentTimeMillis() / 1000
        repo.putKv("update_checked", now.toString())
        _update.value = _update.value.copy(lastCheck = now)
    }

    fun installUpdate() = viewModelScope.launch {
        val rel = _update.value.release ?: return@launch
        if (!Updater.canInstall(plumen)) { say(R.string.msg_allow_installs); return@launch }
        _update.value = _update.value.copy(progress = 0f)
        try {
            val file = plumen.updater.download(plumen, rel) { p -> _update.value = _update.value.copy(progress = p) }
            Updater.install(plumen, file)
        } catch (e: Exception) {
            say(R.string.msg_failed, e.message)
        } finally { _update.value = _update.value.copy(progress = null) }
    }

    private fun remoteInfo() = if (repo.demo) RemoteInfo(RemoteBlock.NONE, 0) else RemoteInfo(repo.remote.block, repo.remote.codesToday)
    fun updateRemoteInfo() { _remote.value = remoteInfo() }
    fun consumeMessage(m: UiMessage) { if (_message.value?.id == m.id) _message.value = null }
    private fun say(@StringRes res: Int, arg: String? = null, arg2: String? = null) { _message.value = UiMessage(res, arg, arg2) }

    /** Whether the phone has internet; without it the app shows the last data with a note. */
    private val _online = MutableStateFlow(true)
    val online = _online.asStateFlow()
    private val netCallback = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: android.net.Network, c: android.net.NetworkCapabilities) {
            val now = c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val was = _online.value
            _online.value = now
            if (now && !was) refresh() // back online: load again by itself
        }
        override fun onLost(n: android.net.Network) { _online.value = false }
    }
    init {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        _online.value = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: false
        runCatching { cm?.registerDefaultNetworkCallback(netCallback) }
    }
    override fun onCleared() {
        runCatching { getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(netCallback) }
        super.onCleared()
    }

    fun refresh() = viewModelScope.launch {
        if (_refreshing.value) return@launch
        if (!_online.value && !repo.demo) { say(R.string.msg_offline); return@launch }
        _refreshing.value = true
        try {
            val started = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                repo.refresh(force = true)
                runCatching { repo.refreshWeather(force = true) }
            }
            (700 - (System.currentTimeMillis() - started)).takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
            if (repo.status.value?.let { it.plugged || it.charging || it.moving } == true) Scheduler.startChargeWatch(getApplication(), 60)
        } finally { _refreshing.value = false; updateRemoteInfo() }
    }

    fun connect(input: String) = viewModelScope.launch {
        _refreshing.value = true
        try {
            withContext(Dispatchers.IO) { repo.connect(input) }
            say(R.string.msg_connected)
        } catch (e: app.plumen.api.WrongBrandException) {
            say(R.string.msg_login_wrong_brand, e.brand)
        } catch (e: Exception) {
            say(R.string.msg_login_failed, e.message)
        } finally { _refreshing.value = false; updateRemoteInfo() }
    }

    fun setDemo(on: Boolean) = viewModelScope.launch {
        withContext(Dispatchers.IO) { if (on) repo.enterDemo() else repo.exitDemo() }
        updateRemoteInfo()
        if (!on) refresh()
    }

    fun disconnect() { repo.disconnect(); updateRemoteInfo() }

    fun selectVehicle(id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) { repo.selectVehicle(id) }
        refresh()
    }

    /** Delayed charging on = the car waits for its set start time; off = it charges as soon as it is plugged in. */
    fun setDelayedStart(on: Boolean) {
        // While the charge limit holds, the car has another start time: send the user's own one.
        val own = repo.limitHold.value?.let { h -> if (h.hour != null && h.minute != null) h.hour to h.minute else 23 to 0 }
        send(if (on) Command.CHARGE_STOP else Command.CHARGE_START, own) {
            update { it.copy(delayedStart = on) }
            dropHold()
        }
    }

    /** The user set delayed charging anew: nothing to give back after the charge limit any more. */
    private fun dropHold() { viewModelScope.launch { if (repo.limitHold.value != null) repo.saveHold(null) } }

    /** New start time for delayed charging; choosing a time also switches delayed charging on. */
    fun setDelayedTime(hour: Int, minute: Int) = send(Command.CHARGE_STOP, delayedAt = hour to minute) {
        update { it.copy(delayedStart = true) }
        dropHold()
    }

    // ---------------- departure plan ----------------

    private val _departure = MutableStateFlow<app.plumen.domain.DeparturePlan?>(null)
    val departure: StateFlow<app.plumen.domain.DeparturePlan?> = _departure.asStateFlow()
    fun loadDeparture() = viewModelScope.launch { _departure.value = withContext(Dispatchers.IO) { repo.departure() } }

    /**
     * Saves a departure plan: the car gets the charging start as its delayed start time (or
     * starts at once when there is no time to wait); the plan is kept only when the car accepted.
     * The car's own delayed-charging setting is remembered and put back after the departure.
     */
    fun saveDeparture(plan: app.plumen.domain.DeparturePlan) = viewModelScope.launch {
        val old = withContext(Dispatchers.IO) { repo.storedDeparture() }
        val s = status.value
        // What to put back later: from an earlier plan that already changed it, else the car's state now.
        val base = if (old?.delayedSet == true) plan.copy(prevDelayed = old.prevDelayed, prevHour = old.prevHour, prevMinute = old.prevMinute)
        else {
            val (h, m) = app.plumen.remote.RemoteControl.delayedTime(s)
            val held = repo.limitHold.value // the charge limit changed it before: the user's own setting counts
            if (held != null) plan.copy(prevDelayed = held.delayed, prevHour = held.hour ?: 23, prevMinute = held.minute ?: 0)
            else plan.copy(prevDelayed = settings.value.delayedStart ?: app.plumen.remote.RemoteControl.hasDelayedTime(s), prevHour = h, prevMinute = m)
        }
        val keep: (app.plumen.domain.DeparturePlan) -> Unit = { p ->
            viewModelScope.launch {
                withContext(Dispatchers.IO) { repo.saveDeparture(p); if (p.delayedSet) repo.saveHold(null) }
                _departure.value = p
                say(R.string.msg_depart_saved)
            }
        }
        val start = plan.startTs
        val now = System.currentTimeMillis() / 1000
        when {
            start == null -> {
                // No charging needed: an earlier plan's change goes back now.
                // If that fails, the plan keeps the old values and the poll puts them back later.
                val restored = old?.delayedSet != true || withContext(Dispatchers.IO) { repo.restoreDelayed(old) }
                keep(base.copy(delayedSet = !restored))
            }
            start <= now + 120 -> send(Command.CHARGE_START) { keep(base.copy(delayedSet = true)) }
            else -> {
                val t = java.time.Instant.ofEpochSecond(start).atZone(app.plumen.domain.Stats.zone)
                send(Command.CHARGE_STOP, delayedAt = t.hour to t.minute) { update { it.copy(delayedStart = true) }; keep(base.copy(delayedSet = true)) }
            }
        }
    }

    /** Removes the plan and puts the car's delayed charging back as it was. */
    fun removeDeparture() = viewModelScope.launch {
        val old = withContext(Dispatchers.IO) { repo.storedDeparture() }
        if (old?.delayedSet == true && !withContext(Dispatchers.IO) { repo.restoreDelayed(old) }) {
            say(R.string.msg_command_failed, "")
            return@launch
        }
        withContext(Dispatchers.IO) { repo.saveDeparture(null) }
        _departure.value = null
        say(R.string.msg_depart_removed)
    }

    /** Saves the climate programs (command JSON with program1…program4) in the vehicle. */
    fun savePrograms(json: String, onOk: () -> Unit) = send(Command.PROGRAMS, programs = json, onOk = onOk)

    /** Sends a command; with the app lock on for commands, the user unlocks first. */
    fun send(cmd: Command, delayedAt: Pair<Int, Int>? = null, programs: String? = null, onOk: (() -> Unit)? = null) {
        val s = settings.value
        if (s.lockMode.onCommands) AppLock.guard(s.lockGraceMin, R.string.lock_command_title) { doSend(cmd, delayedAt, programs, onOk) }
        else doSend(cmd, delayedAt, programs, onOk)
    }

    // ---------------- backup ----------------

    private val backup get() = plumen.backup
    private val _backup = MutableStateFlow(BackupUi())
    val backupUi = _backup.asStateFlow()
    fun loadBackupUi() { _backup.value = _backup.value.copy(last = backup.last, auto = backup.auto, folderName = backup.folderName) }

    fun backupTo(uri: android.net.Uri) = viewModelScope.launch {
        _backup.value = _backup.value.copy(busy = true)
        try {
            val i = backup.write(uri)
            _toast.value = Toast(R.string.toast_backup_done, i.trips.toString(), good = true)
        } catch (e: Exception) {
            _toast.value = Toast(R.string.toast_backup_failed, e.message ?: e.javaClass.simpleName, error = true)
        } finally { _backup.value = _backup.value.copy(busy = false); loadBackupUi() }
    }

    fun pickRestore(uri: android.net.Uri) = viewModelScope.launch {
        try { _backup.value = _backup.value.copy(pending = uri to backup.peek(uri)) }
        catch (e: Exception) { _toast.value = Toast(R.string.toast_backup_invalid, error = true) }
    }

    fun cancelRestore() { _backup.value = _backup.value.copy(pending = null) }

    fun restore(replace: Boolean) = viewModelScope.launch {
        val (uri, _) = _backup.value.pending ?: return@launch
        _backup.value = _backup.value.copy(busy = true, pending = null)
        try {
            val i = backup.restore(uri, replace)
            repo.load()
            _toast.value = Toast(R.string.toast_restore_done, i.trips.toString(), good = true)
        } catch (e: Exception) {
            _toast.value = Toast(R.string.toast_backup_failed, e.message ?: e.javaClass.simpleName, error = true)
        } finally { _backup.value = _backup.value.copy(busy = false); loadBackupUi() }
    }

    fun setBackupFolder(uri: android.net.Uri, name: String?) {
        runCatching {
            plumen.contentResolver.takePersistableUriPermission(uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        backup.folder = uri.toString(); backup.folderName = name
        setBackupAuto(true)
    }

    fun setBackupAuto(on: Boolean) {
        backup.auto = on && backup.folder != null
        Scheduler.scheduleBackup(plumen, backup.auto)
        loadBackupUi()
    }

    private val _cleanup = MutableStateFlow<CleanupUi?>(null)
    val cleanup = _cleanup.asStateFlow()

    /** Writes the backup and shows what would be removed. Nothing is changed yet. */
    fun startCleanup() {
        if (_cleanup.value != null) return
        _cleanup.value = CleanupUi()
        viewModelScope.launch { prepareCleanup() }
    }

    private suspend fun prepareCleanup() {
        val next = try {
            val copy = backup.writeSafe()
            val trips = withContext(Dispatchers.IO) { repo.db.trips().all(repo.vehicleId) }
            check(copy.trips.containsAll(trips)) { "backup incomplete" }
            CleanupUi(busy = false, saved = copy, trips = trips, plan = withContext(Dispatchers.Default) { app.plumen.domain.TripCleanup.plan(trips) })
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            CleanupUi(busy = false, failed = true)
        }
        // Closed in the meantime: stays closed.
        if (_cleanup.value != null) _cleanup.value = next
        loadBackupUi()
    }

    fun closeCleanup() { _cleanup.value = null }

    fun confirmCleanup() {
        val c = _cleanup.value ?: return
        val plan = c.plan?.takeIf { it.delete.isNotEmpty() } ?: return
        if (c.busy || c.saved == null) return
        _cleanup.value = c.copy(busy = true)
        viewModelScope.launch {
            try {
                if (withContext(Dispatchers.IO) { repo.cleanDoubles(c.trips.first().vehicleId, c.trips, plan) }) {
                    _cleanup.value = null
                    _message.value = UiMessage(R.string.dup_done, plan.delete.size.toString(), plan.energy.toString(), listOf(plan.category.toString(), plan.leftAlone.toString()))
                } else {
                    // A new trip arrived since the preview: new backup, new preview.
                    _cleanup.value = CleanupUi()
                    prepareCleanup()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _cleanup.value = null
                say(R.string.msg_failed, e.message)
            }
        }
    }

    fun backupFileName() = backup.fileName()

    /** Problem report for testers: app, phone and vehicle model, no personal data (no VIN, place, account). */
    fun problemReport(): String {
        val s = status.value
        val st = settings.value
        val last = runCatching { kotlinx.coroutines.runBlocking { repo.kv("last_command") } }.getOrNull()
        return buildString {
            appendLine("P.Lumen ${app.plumen.BuildConfig.VERSION_NAME}")
            appendLine("Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}) · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("Brand: ${st.brandId} · country: ${st.country} · vehicles: ${vehicles.value.size}")
            appendLine("Vehicle: ${vehicles.value.firstOrNull { it.id == st.selectedVehicleId }?.label ?: "–"} · ${s?.powertrain ?: "–"}")
            appendLine("Data: soc=${s?.soc != null} range=${s?.rangeTotalKm != null} odo=${s?.odometerKm != null} doors=${s?.doorsLocked != null} 12V=${s?.battery12v != null} soh=${s?.soh != null}")
            appendLine("Remote: ${remote.value.block} · unsupported: ${st.unsupported.joinToString().ifEmpty { "–" }}")
            appendLine("Last command: ${last?.substringAfter(';') ?: "–"}")
            val exempt = plumen.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(plumen.packageName)
            appendLine("Background: battery optimisation ${if (exempt == true) "off" else "on"} · limit ${st.chargeLimit} % · delayed charging ${st.delayedStart ?: "–"}${if (repo.limitHold.value != null) " (held)" else ""}")
            runCatching { kotlinx.coroutines.runBlocking { repo.kv("watch:log:${st.selectedVehicleId}") } }.getOrNull()?.takeIf { it.isNotBlank() }?.let { appendLine("Charge guard:\n  " + it.lines().joinToString("\n  ")) }
            appendLine("Last error: ${repo.lastError.value ?: "–"}")
            // Services of the car's contract (which remote functions it has); no VIN, see the mask below.
            val rights = runCatching { kotlinx.coroutines.runBlocking { repo.kv("raw:rights:${st.selectedVehicleId}") } }.getOrNull()
            appendLine("Rights: " + (rights?.let { rightsSummary(it) } ?: "–"))
            // What the trip history delivers: distance, energy and field names, no times or places.
            val trips = runCatching { kotlinx.coroutines.runBlocking { repo.kv("raw:trips:${st.selectedVehicleId}") } }.getOrNull()
            app.plumen.domain.TripRawLog.summary(trips).forEachIndexed { i, l -> appendLine("Trip ${i + 1}: $l") }
            // The battery's energy values as reported, to check capacity, health and correction.
            val soc = runCatching { kotlinx.coroutines.runBlocking { repo.kv("${app.plumen.domain.SocLog.KEY}:${st.selectedVehicleId}") } }.getOrNull()
            app.plumen.domain.SocLog.summary(app.plumen.domain.SocLog.decode(soc)).forEachIndexed { i, l -> appendLine("Battery ${i + 1}: $l") }
            // Picture links help with picture problems (background, shadow); anything that looks like a VIN is masked.
            val vin = Regex("\\b[A-HJ-NPR-Z0-9]{17}\\b", RegexOption.IGNORE_CASE)
            vehicles.value.firstOrNull { it.id == st.selectedVehicleId }?.pictures.orEmpty().take(4).forEachIndexed { i, u ->
                appendLine("Picture ${i + 1}: ${app.plumen.ui.carPictureUrl(u).replace(vin, "<vin>")}")
            }
            app.plumen.core.CrashLog.read(plumen)?.let { appendLine(); appendLine("Last crash:"); appendLine(it.lines().take(25).joinToString("\n")) }
        }
    }

    /** A place to show, requested from outside (shortcut "stats" or "location"). */
    private val _openRequest = MutableStateFlow<String?>(null)
    val openRequest = _openRequest.asStateFlow()
    fun requestOpen(where: String) { _openRequest.value = where }
    fun consumeOpen() { _openRequest.value = null }

    /** A place shared from another app (map link, geo:), shown on the map tab. */
    private val _shared = MutableStateFlow<SharedIn?>(null)
    val shared = _shared.asStateFlow()
    fun openShared(text: String?) {
        val loc = app.plumen.domain.SharedLocation
        _shared.value = loc.withLabel(text)?.let { SharedIn.Point(it) }
            ?: loc.shortLink(text)?.let { SharedIn.Ask(it, loc.searchText(text)) }
            ?: loc.searchText(text)?.let { SharedIn.Search(it) }
            ?: SharedIn.NoLocation
        requestOpen("map")
    }
    fun consumeShared() { _shared.value = null }

    private fun doSend(cmd: Command, delayedAt: Pair<Int, Int>?, programs: String?, onOk: (() -> Unit)?) = viewModelScope.launch {
        if (_busy.value != null) return@launch
        _busy.value = cmd
        _phase.value = CommandPhase.SENDING
        val sentAt = System.currentTimeMillis() / 1000
        try {
            // The button (not a delayed-charging setting, which has its own follow-up).
            if (cmd == Command.CHARGE_START && onOk == null) withContext(Dispatchers.IO) { repo.startedByUser() }
            val r = withContext(Dispatchers.IO) { repo.send(cmd, delayedAt, programs) }
            val feature = featureOf(cmd)
            if (!r.ok && r.code == "300" && feature != null) {
                // The vehicle refused it: it does not have this function, so the button goes away.
                update { it.copy(unsupported = it.unsupported + feature, keepShown = it.keepShown - feature) }
                say(R.string.msg_not_supported)
            } else if (r.ok) {
                onOk?.invoke()
                // "0" only means Stellantis took the command. The button stays busy until the car
                // itself shows it (new state or a fresh report), at most [CONFIRM_TIMEOUT_S].
                if (repo.demo) say(R.string.msg_command_ok)
                else {
                    _phase.value = CommandPhase.WAITING
                    val confirmed = waitForCar(cmd, sentAt, delayedAt)
                    _phase.value = null
                    if (!confirmed && noReply(cmd)) say(R.string.msg_hidden_no_reply)
                    else say(if (confirmed) R.string.msg_command_ok else R.string.msg_command_unconfirmed)
                    if (confirmed) featureOf(cmd)?.let { repo.putKv("noreply:$it", "0") }
                }
                if (cmd == Command.CHARGE_START || cmd == Command.WAKE) Scheduler.startChargeWatch(getApplication(), 90)
            } else say(
                when (r.error) {
                    "rejected" -> R.string.msg_command_rejected
                    "limit" -> R.string.msg_command_limit
                    "no_answer" -> R.string.msg_command_no_answer
                    "not_ready", "no_vehicle" -> R.string.msg_command_not_ready
                    else -> R.string.msg_command_failed
                },
                r.code ?: r.error,
            )
        } finally { _busy.value = null; _phase.value = null; updateRemoteInfo() }
    }

    /**
     * Horn and lights give no state to wait for, and some cars accept them without doing anything.
     * Two misses in a row (no report from the car in time) hide the button; true when it was hidden now.
     */
    private suspend fun noReply(cmd: Command): Boolean {
        val f = featureOf(cmd)?.takeIf { it == "HORN" || it == "LIGHTS" } ?: return false
        val n = (repo.kv("noreply:$f")?.toIntOrNull() ?: 0) + 1
        repo.putKv("noreply:$f", n.toString())
        if (n < 2) return false
        update { it.copy(unsupported = it.unsupported + f, keepShown = it.keepShown - f) }
        return true
    }

    /** Shows horn and lights again (Settings › Vehicle) and starts counting from zero. */
    fun showHornAndLights() = viewModelScope.launch {
        HORN_LIGHTS.forEach { repo.putKv("noreply:$it", "0") }
        update { it.copy(unsupported = it.unsupported - HORN_LIGHTS, keepShown = it.keepShown + (HORN_LIGHTS intersect repo.missing.value)) }
    }

    /** Where a running command is: sent to Stellantis, or waiting for the car to show it. */
    private val _phase = MutableStateFlow<CommandPhase?>(null)
    val phase = _phase.asStateFlow()

    /**
     * Polls the car's status until it shows the command: the expected state (climate, charging,
     * locks, delayed time) or, for commands without a state (horn, lights, wake), any report
     * newer than the command. False when nothing came in time.
     */
    private suspend fun waitForCar(cmd: Command, sentAt: Long, delayedAt: Pair<Int, Int>?): Boolean {
        val until = sentAt + CONFIRM_TIMEOUT_S
        kotlinx.coroutines.delay(4_000)
        while (System.currentTimeMillis() / 1000 < until) {
            val s = withContext(Dispatchers.IO) { runCatching { repo.refresh(force = true) }.getOrNull() }
            if (s != null && shows(cmd, s, sentAt, delayedAt)) return true
            kotlinx.coroutines.delay(8_000)
        }
        return false
    }


    fun refreshWeather() = viewModelScope.launch(Dispatchers.IO) { runCatching { repo.refreshWeather(force = true) } }

    suspend fun searchPlaces(query: String): List<app.plumen.weather.Place> = withContext(Dispatchers.IO) {
        runCatching { repo.searchPlaces(query, java.util.Locale.getDefault().language) }.getOrDefault(emptyList())
    }

    fun requestSms() = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { repo.remote.requestSms() }
            say(R.string.msg_sms_sent)
        } catch (e: Exception) { say(R.string.msg_failed, e.message) }
    }

    fun activateRemote(sms: String, pin: String, done: () -> Unit) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { repo.remote.activate(sms.trim(), pin.trim()) }
            say(R.string.msg_remote_ready)
            done()
        } catch (e: Exception) { say(R.string.msg_failed, e.message) } finally { updateRemoteInfo() }
    }

    fun resetRemote() { repo.remote.reset(); updateRemoteInfo() }

    fun setCategory(ids: List<Long>, c: TripCategory) = viewModelScope.launch(Dispatchers.IO) { repo.db.trips().setCategory(ids, c) }

    /** Battery levels (start, end) typed in for a shown trip; null lets the app calculate them again. */
    fun setTripSoc(ids: List<Long>, levels: Pair<Double, Double>?) = viewModelScope.launch {
        try { withContext(Dispatchers.IO) { repo.setTripSoc(ids, levels) } }
        catch (e: Exception) { say(R.string.msg_failed, e.message) }
    }

    fun importTrips() = viewModelScope.launch {
        _refreshing.value = true
        try {
            val r = withContext(Dispatchers.IO) {
                if (repo.status.value == null) repo.refresh()
                repo.importHistory()
            }
            if (r == null && !repo.demo) {
                repo.lastError.value?.let { say(R.string.msg_failed, it) } ?: say(R.string.msg_no_vehicle_data)
                return@launch
            }
            // Also say so when there was nothing new, with the newest trip the history has.
            val newest = r?.newestStart
            when {
                r == null || r.added + r.filled + r.extended > 0 || newest == null -> say(R.string.msg_import_done, (r?.added ?: 0).toString(), ((r?.filled ?: 0) + (r?.extended ?: 0)).toString())
                r.runningEnd != null -> say(R.string.msg_import_running)
                else -> say(R.string.msg_import_nothing, app.plumen.ui.Fmt.dateTime(newest))
            }
        } catch (e: Exception) { say(R.string.msg_failed, e.message) } finally { _refreshing.value = false }
    }

    fun update(block: (AppSettings) -> AppSettings) = repo.settings.update(block)

    /** Home, Work and own places for the map (Settings › Map › My places). */
    val places: StateFlow<List<app.plumen.domain.MyPlace>> = repo.places
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun savePlace(p: app.plumen.domain.MyPlace) { viewModelScope.launch { repo.savePlace(p) } }
    fun deletePlace(id: String) { viewModelScope.launch { repo.deletePlace(id) } }

    /** Stored raw answers of the last 7 days: the day chosen in the bars, and whether the trips are limited to it. */
    val rawDay = MutableStateFlow<java.time.LocalDate?>(null)
    val rawDayOnly = MutableStateFlow(false)
    val rawTrips: StateFlow<String?> = vehicleId.flatMapLatest { repo.db.kv().observe("raw:trips:$it") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val syncDays: StateFlow<String?> = vehicleId.flatMapLatest { repo.db.kv().observe("raw:sync:$it") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    suspend fun raw(key: String): String? = withContext(Dispatchers.IO) { repo.kv(key) }

    /** Logo candidates for [brand] from Wikimedia Commons (thumbnail URLs, PNG renderings of SVGs included). */
    suspend fun searchLogos(brand: String): List<String> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode("$brand logo", "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$q" +
            "&gsrnamespace=6&gsrlimit=12&prop=imageinfo&iiprop=url%7Cmime&iiurlwidth=256&format=json"
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", "P.Lumen Android app").build()
        val body = app.plumen.api.Http.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return@withContext emptyList()
        val pages = org.json.JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return@withContext emptyList()
        pages.keys().asSequence().mapNotNull { k -> pages.getJSONObject(k) }
            .sortedBy { it.optInt("index", 99) }
            .mapNotNull { pg ->
                val info = pg.optJSONArray("imageinfo")?.optJSONObject(0) ?: return@mapNotNull null
                val mime = info.optString("mime")
                if (mime != "image/svg+xml" && mime != "image/png") null else info.optString("thumburl").takeIf { it.isNotEmpty() }
            }.take(6).toList()
    }

    /** Downloads a chosen logo picture into the app and uses it. */
    fun saveLogoUrl(url: String) = viewModelScope.launch(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val target = File(ctx.filesDir, "logo")
        runCatching {
            val req = okhttp3.Request.Builder().url(url).header("User-Agent", "P.Lumen Android app").build()
            app.plumen.api.Http.client.newCall(req).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                r.body!!.byteStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            }
            update { it.copy(logoPath = target.absolutePath + "?" + System.currentTimeMillis()) }
        }.onFailure { say(R.string.msg_failed, it.message) }
    }

    fun saveLogo(uri: Uri?) = viewModelScope.launch(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val target = File(ctx.filesDir, "logo")
        if (uri == null) {
            target.delete(); update { it.copy(logoPath = "") }; return@launch
        }
        runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
            update { it.copy(logoPath = target.absolutePath + "?" + System.currentTimeMillis()) }
        }.onFailure { say(R.string.msg_failed, it.message) }
    }

    companion object {
        /** Optional vehicle functions, hidden once the vehicle refuses them. */
        /** Longest wait for the car to confirm a command, in seconds. */
        const val CONFIRM_TIMEOUT_S = 90L

        /** True when the status [s] shows [cmd] took effect (see [waitForCar]). */
        fun shows(cmd: Command, s: app.plumen.domain.VehicleStatus, sentAt: Long, delayedAt: Pair<Int, Int>?): Boolean {
            val fresh = (s.updatedAt ?: 0L) > sentAt
            return when (cmd) {
                Command.CLIMATE_ON -> s.preconditioning
                Command.CLIMATE_OFF -> !s.preconditioning && fresh
                Command.CHARGE_START -> s.charging
                Command.CHARGE_STOP -> fresh && (delayedAt == null || app.plumen.remote.RemoteControl.delayedTime(s) == delayedAt)
                Command.LOCK -> s.doorsLocked == true && fresh
                Command.UNLOCK -> s.doorsLocked == false && fresh
                else -> fresh
            }
        }

        val HORN_LIGHTS = setOf("HORN", "LIGHTS")

        /** "code name [mqtt services]" per service of a rights answer, one line each, VINs masked. */
        fun rightsSummary(raw: String): String = runCatching {
            val vin = Regex("\\b[A-HJ-NPR-Z0-9]{17}\\b", RegexOption.IGNORE_CASE)
            val units = (app.plumen.core.AppJson.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject)
                ?.get("services") as? kotlinx.serialization.json.JsonObject ?: return@runCatching raw.take(600).replace(vin, "<vin>")
            units.values.flatMap { (it as? kotlinx.serialization.json.JsonArray).orEmpty() }.mapNotNull { e ->
                val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
                val mqtt = (o["mqtt_services"] as? kotlinx.serialization.json.JsonArray)?.joinToString(",") { (it as? kotlinx.serialization.json.JsonPrimitive)?.content ?: it.toString() }
                listOfNotNull(str("code"), str("name"), mqtt?.let { "[$it]" }).joinToString(" ")
            }.distinct().joinToString("\n  ", prefix = "\n  ").replace(vin, "<vin>")
        }.getOrElse { "–" }

        /** Functions without a button: the car refused them, or its connected services do not include them. */
        fun hidden(st: AppSettings, missing: Set<String>): Set<String> = st.unsupported + (missing - st.keepShown)

        fun featureOf(cmd: Command): String? = when (cmd) {
            Command.HORN -> "HORN"
            Command.LIGHTS -> "LIGHTS"
            Command.LOCK, Command.UNLOCK -> "DOORS"
            else -> null
        }
    }
}

/** What another app shared: a position to show, or text without a readable position. */
sealed interface SharedIn {
    data class Point(val point: app.plumen.domain.SharedPoint) : SharedIn
    /** No position, but a name or address: the planner opens with it as the search. */
    data class Search(val text: String) : SharedIn
    /** A Google Maps short link: ask before opening it at Google ([text] is what came with it, if anything). */
    data class Ask(val link: String, val text: String?) : SharedIn
    object NoLocation : SharedIn
}
