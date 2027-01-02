package app.plumen.ui

import app.plumen.domain.Evaluation
import app.plumen.domain.Readings
import app.plumen.domain.NoPlace
import app.plumen.remote.ClimateStart
import app.plumen.BuildConfig
import app.plumen.domain.LevelUse
import app.plumen.domain.TripAltitude
import app.plumen.domain.TripEnds
import kotlinx.coroutines.flow.flowOn
import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.core.AppLog
import app.plumen.core.LogEvent
import app.plumen.route.DayRoads
import app.plumen.domain.EndCheck
import app.plumen.core.LogText
import app.plumen.domain.CarAlerts
import app.plumen.domain.RawKind
import app.plumen.data.AppSettings
import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.domain.TripEnergy
import app.plumen.db.TripCategory
import app.plumen.db.VehicleAlert
import app.plumen.remote.Command
import app.plumen.remote.CommandProblem
import app.plumen.remote.CommandProgress
import app.plumen.remote.CommandReport
import app.plumen.remote.CommandResult
import app.plumen.remote.CommandStep
import app.plumen.remote.ReportStep
import app.plumen.remote.StepAt
import app.plumen.remote.RemoteBlock
import app.plumen.sync.Scheduler
import app.plumen.data.SecureStore
import app.plumen.update.PlayInvite
import app.plumen.update.PlayTest
import app.plumen.update.AppRelease
import app.plumen.update.Updater
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.io.File

/** One-off message shown as a snackbar. */
data class UiMessage(@StringRes val res: Int, val arg: String? = null, val arg2: String? = null, val more: List<String> = emptyList(), /** Stays longer: the end of something that took a while. */ val long: Boolean = false, /** A text used as the first value instead of [arg]. */ @StringRes val argRes: Int? = null, val id: Long = System.nanoTime())

/**
 * Shows [messages] one after another; a new one replaces the one on the screen. Taking a message
 * out with [consume] must not end its [show]: with the message itself as the key of an effect it
 * disappeared at once.
 */
internal suspend fun showMessages(messages: kotlinx.coroutines.flow.Flow<UiMessage?>, consume: (UiMessage) -> Unit, show: suspend (UiMessage) -> Unit) =
    messages.filterNotNull().collectLatest { consume(it); show(it) }

/** Which of the two requests before the SMS failed: for the customer number or for the SMS itself. */
internal fun smsStep(e: Exception): String = when ((e as? app.plumen.api.ApiException)?.message?.substringBefore(' ')) {
    "customer" -> " · customer number"
    "sms" -> " · SMS"
    else -> ""
}

/** Trips from a file, from picking it to adding them. */
sealed interface FileUi {
    data object Reading : FileUi
    /** The trip history is read first. */
    data object Server : FileUi
    data class Bad(@StringRes val text: Int) : FileUi
    data class Ready(val file: app.plumen.domain.TripFile.Rows, val plan: app.plumen.domain.TripFile.Plan, val id: Long, val vehicleId: String, val saving: Boolean = false) : FileUi
}

data class Toast(@StringRes val res: Int, val arg: String? = null, val good: Boolean? = null, val error: Boolean = false, /** A text used instead of [arg]. */ @StringRes val argRes: Int? = null, val id: Long = System.nanoTime())

/** [checked]: a connection check or a command has worked since the set-up. */
data class RemoteInfo(val block: RemoteBlock, val codesToday: Int, val checked: Boolean, val canCheck: Boolean = false)

/** The SMS request under Settings › Account connection. [okAt]: elapsed time (ms) of the last one that went through. */
/** [brand]: whose app [error] may name. */
data class SmsUi(val busy: Boolean = false, val okAt: Long? = null, @StringRes val error: Int? = null, val brand: String = "")

/** Downloading the car's pictures again. [done]: how many came, 0 = it failed, null = not tried. [refused]: the server had none of them. */
data class PicturesUi(val busy: Boolean = false, val done: Int? = null, val refused: Boolean = false)

/** Straight from the first page into the demo: a tick there does not count yet, the setup asks again afterwards. */
internal fun AppSettings.demoFromStart() = copy(setupDone = true, unitsChosen = true, termsAccepted = 0)

/** Nothing agreed to yet: what the setup asks for is still to come, also for someone who signed in from the demo. */
internal fun AppSettings.afterDemo() = if (termsAccepted == 0) copy(setupDone = false) else this

enum class SignInPhase { IDLE, BROWSER, LOADING }

enum class SignInError { OFFLINE, EXPIRED, NOT_LOADED, NO_CAR, BRAND, ADDRESS }

/** Signing in during the setup. [brand]: the app the sign-in came from, when that is another brand's. */
data class SignInUi(val phase: SignInPhase = SignInPhase.IDLE, val error: SignInError? = null, val brand: String? = null)

enum class SetupPhase { IDLE, ACTIVATING, CHECKING, WORKS, FAILED }

/** Activation and connection check. [report]: details of a failed check. */
data class SetupUi(val phase: SetupPhase = SetupPhase.IDLE, @StringRes val error: Int? = null, val report: CommandReport? = null) {
    val busy get() = phase == SetupPhase.ACTIVATING || phase == SetupPhase.CHECKING
}

data class BackupUi(
    val busy: Boolean = false,
    val last: Long = 0,
    val auto: Boolean = false,
    /** Where the automatic backups go; null when a folder has to be chosen first. */
    val place: String? = null,
    val keep: Int = app.plumen.data.AutoBackups.ALL,
    /** When the automatic backup failed; 0 when the last one worked. */
    val failedAt: Long = 0,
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

/** Matching old home charges with evcc: the preview and what the user has ticked. */
data class MatchUi(
    val busy: Boolean = true,
    /** Why there is no preview, or why nothing was changed. */
    @StringRes val error: Int? = null,
    val plan: app.plumen.domain.ChargeMatch.Plan? = null,
    /** Lines without a tick, and lines whose own price is replaced by evcc's (positions in the plan). */
    val off: Set<Int> = emptySet(),
    val evccPrice: Set<Int> = emptySet(),
    /** Not with evcc: charges that began before their first reading are completed. */
    val starts: Boolean = false,
) {
    fun result(i: Int): app.plumen.db.Charge = plan!!.rows[i].let { r -> r.evccPrice?.takeIf { i in evccPrice } ?: r.after }
    /** The ticked lines: the charge as it was (null = new) and as it will be. */
    val changes: List<Pair<app.plumen.db.Charge?, app.plumen.db.Charge>> get() = plan?.rows.orEmpty().indices.filter { it !in off }.map { plan!!.rows[it].before to result(it) }
}

/** Working out old estimated trips again: the preview and the months without a tick. */
data class RecalcUi(
    val plan: app.plumen.domain.TripRecalc.Plan,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
    val off: Set<java.time.YearMonth> = emptySet(),
) {
    val chosen: List<app.plumen.domain.TripRecalc.Month> get() = plan.months.filter { it.month !in off }
}

data class UpdateUi(
    val checking: Boolean = false,
    val release: AppRelease? = null,
    val upToDate: Boolean = false,
    /** 0..1 while downloading, null otherwise. */
    val progress: Float? = null,
    val lastCheck: Long? = null,
)

/** Why a sign-in did not work. */
internal fun signInError(e: Exception): SignInUi = when {
    e is app.plumen.api.WrongBrandException -> SignInUi(error = SignInError.BRAND, brand = e.brand)
    e is java.io.IOException || e is app.plumen.api.ApiException && e.code == 0 && e.message != "code" -> SignInUi(error = SignInError.OFFLINE)
    e.message == "code" -> SignInUi(error = SignInError.ADDRESS)
    else -> SignInUi(error = SignInError.EXPIRED)
}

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

    /** The trips as they are saved. */
    private val savedTrips: StateFlow<List<Trip>> = vehicleId.flatMapLatest { repo.db.trips().observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** The car does not send its location, see [app.plumen.domain.NoPlace]. */
    val noPlace: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(savedTrips, status) { list, s -> NoPlace.silent(s, list) }
        .distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    private fun parked(s: app.plumen.domain.VehicleStatus?) = s?.latitude?.let { la -> s.longitude?.let { lo -> TripEnds.Parked(la, lo, s.altitude, s.positionAt, s.odometerKm) } }
    private val arrived = vehicleId.flatMapLatest { repo.endChecks(it) }.map { EndCheck.sure(it) }.distinctUntilChanged()
    private val altitudes = vehicleId.flatMapLatest { repo.altitudes(it) }.distinctUntilChanged()
    /** Whether an altitude of 0 is one, see [TripAltitude.zeroCounts]. */
    val zeroAltitude: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(savedTrips, altitudes) { list, alts -> TripAltitude.zeroCounts(list, alts.second) }
        .distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    /** The trips to show, with the places where they really ended and how high they are; never to be saved. */
    val trips: StateFlow<List<Trip>> = kotlinx.coroutines.flow.combine(savedTrips, status.map { parked(it) }.distinctUntilChanged(), vehicleId.flatMapLatest { repo.db.charges().observe(it) }, vehicleId.flatMapLatest { repo.stoodTrips(it) }.distinctUntilChanged(),
        kotlinx.coroutines.flow.combine(arrived, altitudes) { sure, alts -> sure to alts }) { list, at, charges, stood, (sure, alts) ->
        TripAltitude.fill(TripEnds.resolve(list, at, charges, stood, sure), list, alts.first, TripAltitude.zeroCounts(list, alts.second))
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** The newest trip while its end is not sure; nothing of it is saved. The places of the demo are all right. */
    val unsureEnd: StateFlow<TripEnds.Unsure?> = kotlinx.coroutines.flow.combine(
        savedTrips, status.map { parked(it) }.distinctUntilChanged(), vehicleId.flatMapLatest { repo.db.charges().observe(it) }, repo.places,
        kotlinx.coroutines.flow.combine(settings.map { it.demo to it.dayRoads }.distinctUntilChanged(), arrived) { (demo, roads), sure -> Triple(demo, roads, sure) },
    ) { list, at, charges, places, (demo, roads, sure) -> (if (demo) null else TripEnds.unsure(list, at, charges, places, sure)).also { u -> if (u != null && roads) viewModelScope.launch { checkEnd(u) } } }
        .flowOn(Dispatchers.Default).distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val checking = kotlinx.coroutines.sync.Mutex()
    /** Holds the end of the trip [u] against the length of the road, once. Only while the app is open and roads are allowed; without an answer it is tried again later. */
    private suspend fun checkEnd(u: TripEnds.Unsure) {
        if (!checking.tryLock()) return
        try {
            val vid = settings.value.selectedVehicleId
            val saved = repo.db.trips().all(vid)
            val t = saved.firstOrNull { it.id == u.id } ?: return
            val known = repo.endChecks(vid).first()
            if (known.any { it.startTs == t.startTs && it.endTs == t.endTs }) return
            val shown = TripEnds.resolve(saved, parked(status.value), repo.db.charges().all(vid), repo.stoodTrips(vid).first(), EndCheck.sure(known))
            val q = EndCheck.question(saved, shown, t) ?: return
            val ways = DayRoads.store(plumen).ways(q.leg) ?: return
            repo.keepEndCheck(vid, q.answer(ways.map { it.km }))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { AppLog.add(LogEvent.ACTION_FAILED, AppLog.place(e)) } finally { checking.unlock() }
    }
    /** Set while the car is shown at that place. */
    val unsureCar: StateFlow<TripEnds.Unsure?> = kotlinx.coroutines.flow.combine(unsureEnd, status) { u, s -> u?.takeIf { it.isCar(parked(s)) } }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val tripEnergy: StateFlow<TripEnergy> = repo.tripEnergy.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TripEnergy(null, 0))
    /** Battery size, own consumption and range out of [trips], the same for every page. */
    val evaluation: StateFlow<Evaluation> = kotlinx.coroutines.flow.combine(trips, repo.tripEnergy.distinctUntilChanged(), repo.batterySize.distinctUntilChanged()) { list, e, size -> Evaluation(list, e, size.kwh, size.fixed).also { it.comparable } }
        .distinctUntilChanged().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Evaluation.NONE)
    /** [trips] for comparisons and forecasts: their energy worked out with the same battery size. */
    val comparableTrips: StateFlow<List<Trip>> = evaluation.map { it.comparable }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val charges: StateFlow<List<Charge>> = vehicleId.flatMapLatest { repo.db.charges().observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** Active ones first, and those of the last day that are over. */
    val alerts: StateFlow<List<VehicleAlert>> = vehicleId.flatMapLatest { repo.db.alerts().observe(it) }
        .map { l -> val now = System.currentTimeMillis() / 1000; l.filter { CarAlerts.recent(it, now) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _refreshing = MutableStateFlow(false)
    private val switch = CarSwitch(_refreshing)
    /** A fetch is running, or the car changes and waits for one. */
    val refreshing = kotlinx.coroutines.flow.combine(_refreshing, switch.running) { a, b -> a || b }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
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
    val playUpdate get() = plumen.playUpdate

    /** The test in Google Play this version can move to, and whether the vehicle page may invite to it now. Always null in the version from Google Play. */
    private val invite = PlayInvite(app, BuildConfig.VERSION_CODE)
    private val _playTest = MutableStateFlow<PlayTest?>(null)
    val playTest = _playTest.asStateFlow()
    private val _playCard = MutableStateFlow(false)
    val playCard = _playCard.asStateFlow()

    private fun showPlayTest() {
        _playTest.value = invite.test()
        _playCard.value = _playTest.value != null && invite.card(System.currentTimeMillis() / 1000)
    }

    /** Asked once a day at most, and only when P.Lumen may look for updates by itself. */
    private fun loadPlayTest() = viewModelScope.launch {
        showPlayTest()
        val now = System.currentTimeMillis() / 1000
        if (!settings.value.autoUpdate || !invite.due(now)) return@launch
        invite.asked(now)
        plumen.updater.playTest()?.let { invite.keep(it); showPlayTest() }
    }

    fun playTestLater() { invite.later(System.currentTimeMillis() / 1000); _playCard.value = false }

    init {
        if (!BuildConfig.PLAY) loadPlayTest()
        // Loading can take back an old refusal of remote control; without internet nothing else would show it.
        viewModelScope.launch { repo.loaded.first { it }; updateRemoteInfo() }
        viewModelScope.launch { _update.value = _update.value.copy(lastCheck = repo.kv("update_checked")?.toLongOrNull()) }
        // Betas come often: look for a new one every time the app starts.
        if (settings.value.betaUpdates && !BuildConfig.PLAY) checkUpdate(announce = true)
        // Updates come from the public download repository now; an old access token is not needed any more.
        plumen.store.put(SecureStore.GITHUB_TOKEN, null)
    }

    fun setAutoUpdate(on: Boolean) {
        update { it.copy(autoUpdate = on) }
        Scheduler.scheduleUpdates(getApplication(), on)
    }

    /**
     * [manual]: started by the user, who then gets the result as a pop-up.
     * [announce]: also pop up when a new version is found (used for the beta check at start).
     */
    fun checkUpdate(manual: Boolean = false, announce: Boolean = false) = viewModelScope.launch {
        if (_update.value.checking) return@launch
        _update.value = _update.value.copy(checking = true, upToDate = false)
        try {
            val started = System.currentTimeMillis()
            val rel = plumen.updater.check(settings.value.betaUpdates)
            // Let the spinner turn at least briefly, so a fast answer does not look like nothing happened.
            (700 - (System.currentTimeMillis() - started)).takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
            _update.value = _update.value.copy(release = rel, upToDate = rel == null)
            if (!manual && announce && rel != null) _toast.value = Toast(R.string.toast_new_version, rel.version, good = true)
            if (manual) _toast.value = if (rel != null) Toast(R.string.toast_new_version, rel.version, good = true) else Toast(R.string.toast_no_update, good = false)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Same pop-up as the result, so a failed check is never silent. The words about Stellantis do not fit here.
            val why = AppLog.known(e)?.takeIf { it == LogText.OFFLINE || it == LogText.TIMEOUT }
            if (why == null) AppLog.add(LogEvent.ACTION_FAILED, AppLog.place(e))
            _toast.value = if (why != null) Toast(R.string.toast_update_failed, argRes = why.res, error = true) else Toast(R.string.update_failed_plain, error = true)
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
            requestFailed(e, R.string.msg_failed, R.string.msg_failed_plain)
        } finally { _update.value = _update.value.copy(progress = null) }
    }

    private fun remoteInfo() = if (repo.demo) RemoteInfo(RemoteBlock.NONE, 0, true) else RemoteInfo(repo.remote.block, repo.remote.codesToday, repo.remote.checked, repo.remote.canCheck)
    fun updateRemoteInfo() { _remote.value = remoteInfo() }
    fun consumeMessage(m: UiMessage) { if (_message.value?.id == m.id) _message.value = null }
    private fun say(@StringRes res: Int, arg: String? = null, arg2: String? = null) { _message.value = UiMessage(res, arg, arg2) }

    /** Something on the phone did not work: says so without the raw text of the error; what it was goes into the app log. */
    private fun failed(e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        AppLog.add(LogEvent.ACTION_FAILED, AppLog.place(e))
        say(R.string.msg_failed_plain)
    }

    /** A request failed: [res] with the reason in words, or [plain]. */
    private fun requestFailed(e: Throwable, @StringRes res: Int, @StringRes plain: Int) {
        val why = AppLog.known(e)
        if (why == null) AppLog.add(LogEvent.ACTION_FAILED, AppLog.place(e))
        _message.value = if (why != null) UiMessage(res, argRes = why.res) else UiMessage(plain)
    }

    /** Whether the phone has internet; without it the app shows the last data with a note. */
    private val _online = MutableStateFlow(true)
    val online = _online.asStateFlow()
    private val netCallback = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: android.net.Network, c: android.net.NetworkCapabilities) {
            val now = c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val was = _online.value
            _online.value = now
            if (now && !was) refresh(LogText.ONLINE) // back online: load again by itself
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

    /** [why] is for the app log. */
    fun refresh(why: LogText = LogText.PULLED) = viewModelScope.launch {
        if (_refreshing.value) return@launch
        if (!_online.value && !repo.demo) { say(R.string.msg_offline); return@launch }
        _refreshing.value = true
        try {
            val started = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                repo.refresh(force = true, why = why)
                runCatching { repo.refreshWeather(force = true) }
            }
            // Takes a while, so it goes on without this refresh.
            plumen.appScope.launch(Dispatchers.IO) { repo.readLevels() }
            (700 - (System.currentTimeMillis() - started)).takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
            if (repo.status.value?.let { it.plugged || it.charging || it.inUse } == true) Scheduler.startChargeWatch(getApplication(), 60)
        } finally { _refreshing.value = false; updateRemoteInfo() }
    }

    private val _signIn = MutableStateFlow(SignInUi())
    val signIn = _signIn.asStateFlow()

    /** A sign-in that came back while the phone was offline; used again with "Try again". */
    private var waitingSignIn: String? = null

    /** The browser opens for the sign-in; false when there is no internet for it. */
    fun startSignIn(): Boolean {
        waitingSignIn = null
        _signIn.value = if (_online.value) SignInUi(SignInPhase.BROWSER) else SignInUi(error = SignInError.OFFLINE)
        return _online.value
    }

    /** Back in the app without a sign-in: the button can be used again. */
    fun signInLeft() { if (_signIn.value.phase == SignInPhase.BROWSER) _signIn.value = SignInUi() }

    /** What "Try again" does after [error]; false when only a new sign-in helps. */
    fun signInAgain(error: SignInError): Boolean {
        val code = waitingSignIn
        when {
            error == SignInError.OFFLINE && code != null -> setupSignIn(code)
            error == SignInError.NOT_LOADED || error == SignInError.NO_CAR -> setupSignIn(null)
            else -> return false
        }
        return true
    }

    /** A sign-in that came back from the browser. One that nobody started here, or too long ago, is not used. */
    fun signInCame(input: String) {
        if (!repo.auth.answerExpected()) {
            AppLog.add(LogEvent.SIGN_IN_FAILED, "not started here")
            if (settings.value.setupDone) say(R.string.st_e_expired)
            else if (_signIn.value.phase != SignInPhase.LOADING) _signIn.value = SignInUi(error = SignInError.EXPIRED)
            return
        }
        repo.auth.answerTaken()
        connect(input)
    }

    fun connect(input: String) {
        if (!settings.value.setupDone) { setupSignIn(input); return }
        viewModelScope.launch {
            _refreshing.value = true
            try {
                withContext(Dispatchers.IO) { repo.connect(input) }
                say(R.string.msg_connected)
            } catch (e: app.plumen.api.WrongBrandException) {
                say(R.string.msg_login_wrong_brand, e.brand)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                requestFailed(e, R.string.msg_login_failed, R.string.log_sign_in_failed)
            } finally { _refreshing.value = false; updateRemoteInfo() }
        }
    }

    /** Signs in with [code] (null: that is done already) and loads the car; each thing that can go wrong gets its own words. */
    private fun setupSignIn(code: String?) {
        if (_signIn.value.phase == SignInPhase.LOADING) return
        _signIn.value = SignInUi(SignInPhase.LOADING)
        viewModelScope.launch {
            _signIn.value = try {
                if (code != null) {
                    waitingSignIn = code
                    withContext(Dispatchers.IO) { repo.signIn(code) }
                    waitingSignIn = null
                }
                try {
                    withContext(Dispatchers.IO) { repo.loadCar(trips = false) }
                    if (vehicles.value.isEmpty()) SignInUi(error = SignInError.NO_CAR) else {
                        viewModelScope.launch(Dispatchers.IO) { runCatching { repo.firstTrips() } }
                        SignInUi()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: app.plumen.api.AuthExpiredException) {
                    SignInUi(error = SignInError.EXPIRED)
                } catch (e: Exception) { SignInUi(error = SignInError.NOT_LOADED) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { signInError(e) } finally { updateRemoteInfo() }
        }
    }

    fun setDemo(on: Boolean) = viewModelScope.launch {
        switch.run {
            withContext(Dispatchers.IO) { if (on) repo.enterDemo() else repo.exitDemo() }
            if (!on) update { it.afterDemo() }
            updateRemoteInfo()
        }
        if (!on) refresh()
    }

    fun disconnect() { repo.disconnect(); updateRemoteInfo() }

    fun selectVehicle(id: String) = viewModelScope.launch {
        if (_busy.value == null) _command.value = null // a failed command of the other car
        switch.run { withContext(Dispatchers.IO) { repo.selectVehicle(id) } }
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
    fun loadBackupUi() { _backup.value = _backup.value.copy(last = backup.last, auto = backup.auto, place = backup.place, keep = backup.made.keep, failedAt = backup.made.failedAt) }
    val backupsChanged get() = backup.changed

    fun backupTo(uri: android.net.Uri) = viewModelScope.launch {
        _backup.value = _backup.value.copy(busy = true)
        try {
            val i = backup.write(uri)
            _toast.value = Toast(R.string.toast_backup_done, i.trips.toString(), good = true)
        } catch (e: Exception) {
            AppLog.add(LogEvent.BACKUP_FAILED, AppLog.place(e))
            _toast.value = Toast(R.string.log_backup_failed, error = true)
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
            AppLog.add(LogEvent.ACTION_FAILED, AppLog.place(e))
            _toast.value = Toast(R.string.restore_failed, error = true)
        } finally { _backup.value = _backup.value.copy(busy = false); loadBackupUi() }
    }

    fun setBackupFolder(uri: android.net.Uri, name: String?) {
        runCatching {
            plumen.contentResolver.takePersistableUriPermission(uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        backup.folder = uri.toString(); backup.folderName = name
        // At once, so a wrong folder shows now and not in a week.
        setBackupAuto(true, again = true)
    }

    /** [delayMin]: the first backup waits so long. */
    fun setBackupAuto(on: Boolean, again: Boolean = false, delayMin: Long = 0) {
        backup.auto = on && !backup.needsFolder
        Scheduler.scheduleBackup(plumen, backup.auto, again, delayMin)
        loadBackupUi()
    }

    fun keepBackups(n: Int) { backup.keep(n); loadBackupUi() }

    private val _tripFile = MutableStateFlow<FileUi?>(null)
    val tripFile = _tripFile.asStateFlow()
    private var fileJob: kotlinx.coroutines.Job? = null

    /** Reads a CSV file of the brand's app and shows what it would add. The server is asked first: its trips have more values. */
    fun readTripFile(uri: android.net.Uri) {
        fileJob?.cancel()
        _tripFile.value = FileUi.Reading
        fileJob = viewModelScope.launch {
            val next = try {
                val now = System.currentTimeMillis() / 1000
                val file = withContext(Dispatchers.IO) { readUpTo(uri, app.plumen.domain.TripFile.MAX_BYTES) }
                    ?.let { withContext(Dispatchers.Default) { app.plumen.domain.TripFile.read(it, app.plumen.domain.Stats.zone, now) } }
                if (file is app.plumen.domain.TripFile.Rows) {
                    val vid = repo.vehicleId
                    if (!repo.demo) {
                        _tripFile.value = FileUi.Server
                        // Without the server the file still counts: what it has later takes the place of these trips.
                        try { withContext(Dispatchers.IO) { repo.importHistory() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
                        _tripFile.value = FileUi.Reading
                    }
                    val plan = withContext(Dispatchers.Default) { repo.planTripFile(file, now) }
                    noteTripFile(plan?.let { "${it.fresh.size} new, ${it.saved} already saved, ${it.zero} without kilometres" } ?: app.plumen.domain.TripFile.Problem.OTHER_CAR.name)
                    if (plan == null) FileUi.Bad(R.string.file_other_car) else FileUi.Ready(file, plan, now, vid)
                } else {
                    noteTripFile((file as? app.plumen.domain.TripFile.Refused)?.why?.name ?: "too large or not readable")
                    FileUi.Bad(R.string.file_bad)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                noteTripFile(e.javaClass.simpleName)
                FileUi.Bad(R.string.file_bad)
            }
            _tripFile.value = next
        }
    }

    /** For the problem report: only numbers or the kind of problem, nothing that stands in the file. */
    private suspend fun noteTripFile(what: String) { runCatching { withContext(Dispatchers.IO) { repo.putKv("trip_file", what) } } }

    /** Null when there is more than [max]. */
    private fun readUpTo(uri: android.net.Uri, max: Int): ByteArray? = plumen.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val part = ByteArray(16_384)
        while (true) {
            val n = input.read(part)
            if (n < 0) break
            out.write(part, 0, n)
            if (out.size() > max) return null
        }
        out.toByteArray()
    }

    fun closeTripFile() {
        if ((_tripFile.value as? FileUi.Ready)?.saving == true) return
        fileJob?.cancel()
        _tripFile.value = null
    }

    fun addTripFile() {
        val s = _tripFile.value as? FileUi.Ready ?: return
        if (s.saving) return
        _tripFile.value = s.copy(saving = true)
        viewModelScope.launch {
            try {
                val n = withContext(Dispatchers.IO) { repo.addTripFile(s.vehicleId, s.file, s.id) }
                _toast.value = Toast(if (n == 1) R.string.file_added_one else R.string.file_added, n.toString(), good = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            } finally { _tripFile.value = null }
        }
    }

    fun removeTripFile(id: Long) = viewModelScope.launch {
        try {
            val n = withContext(Dispatchers.IO) { repo.removeTripFile(id) }
            _toast.value = Toast(if (n == 1) R.string.file_removed_one else R.string.file_removed, n.toString(), good = true)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed(e) }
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
                failed(e)
            }
        }
    }

    private val _match = MutableStateFlow<MatchUi?>(null)
    val match = _match.asStateFlow()
    /** How many charges were matched just now; shown until the page is left. */
    private val _matched = MutableStateFlow<Int?>(null)
    val matched = _matched.asStateFlow()

    /** Asks evcc and shows what would change. Nothing is changed yet. */
    fun startMatch() {
        if (_match.value != null) return
        _matched.value = null
        _match.value = MatchUi()
        viewModelScope.launch { prepareMatch(false) }
    }

    /** The same for the charges whose first minutes are missing, see [app.plumen.domain.ChargeCalc.completed]. */
    fun startComplete() {
        if (_match.value != null) return
        _completed.value = null
        _match.value = MatchUi(starts = true)
        viewModelScope.launch { prepareMatch(true) }
    }

    /** How many charges were completed just now; shown until the page is left. */
    private val _completed = MutableStateFlow<Int?>(null)
    val completed = _completed.asStateFlow()

    private suspend fun prepareMatch(starts: Boolean) {
        val next = try {
            val plan = if (starts) app.plumen.domain.ChargeMatch.Plan(repo.completePlan().map { (before, after) -> app.plumen.domain.ChargeMatch.Row(before, after) }, emptyList())
            else withContext(Dispatchers.IO) { repo.matchPlan() }
            // What evcc hardly fits is not ticked beforehand.
            MatchUi(starts = starts, busy = false, plan = plan, off = plan.rows.indices.filter { plan.rows[it].doubt != null }.toSet())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            MatchUi(busy = false, error = R.string.match_not_home)
        } catch (e: Exception) {
            if (starts) { _match.value = null; failed(e); return }
            MatchUi(busy = false, error = R.string.match_failed)
        }
        // Closed in the meantime: stays closed.
        if (_match.value != null) _match.value = next
    }

    fun closeMatch() { if (_match.value?.let { it.busy && it.plan != null } != true) _match.value = null }

    fun leaveMatch() { _matched.value = null; _completed.value = null }

    fun toggleMatch(i: Int) = editMatch { it.copy(off = if (i in it.off) it.off - i else it.off + i) }

    fun toggleEvccPrice(i: Int) = editMatch { it.copy(evccPrice = if (i in it.evccPrice) it.evccPrice - i else it.evccPrice + i) }

    private fun editMatch(change: (MatchUi) -> MatchUi) { _match.value?.let { if (!it.busy) _match.value = change(it) } }

    /** A checked backup first, then all ticked lines at once. */
    fun confirmMatch() {
        val m = _match.value ?: return
        val changes = m.changes
        if (m.busy || changes.isEmpty()) return
        _match.value = m.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val copy = backup.writeSafe()
                check(copy.charges.containsAll(changes.mapNotNull { it.first })) { "backup incomplete" }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _match.value = m.copy(error = R.string.dup_backup_failed)
                return@launch
            }
            loadBackupUi()
            try {
                if (withContext(Dispatchers.IO) { repo.applyMatch(changes) }) {
                    AppLog.add(LogEvent.CHARGES_MATCHED, changes.size.toString())
                    _match.value = null
                    (if (m.starts) _completed else _matched).value = changes.size
                } else {
                    // A charge changed since the preview: new preview.
                    _match.value = MatchUi(starts = m.starts)
                    prepareMatch(m.starts)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _match.value = null
                failed(e)
            }
        }
    }

    private val _recalc = MutableStateFlow<RecalcUi?>(null)
    val recalc = _recalc.asStateFlow()
    /** How many trips were worked out again just now; shown until the page is left. */
    private val _recalculated = MutableStateFlow<Int?>(null)
    val recalculated = _recalculated.asStateFlow()

    private suspend fun recalcPlan(byLevel: Boolean, proof: Boolean = false) = withContext(Dispatchers.Default) {
        if (proof) repo.proofPlan() else if (byLevel) LevelUse.plan(savedTrips.value, levelUse.value.since, repo.capacityKwh)
        else app.plumen.domain.TripRecalc.plan(savedTrips.value, tripEnergy.value, repo.nominalKwh, repo.db.charges().all(repo.vehicleId))
    }

    val levelUse = repo.levelUse
    /** Whether trips from before could be worked out from the battery level too. */
    val olderByLevel: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(savedTrips, levelUse) { trips, u -> u.on && LevelUse.plan(trips, u.since, repo.capacityKwh) != null }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    /** A trip of the user for the notice about it. */
    val levelExample: StateFlow<LevelUse.Example?> = kotlinx.coroutines.flow.combine(savedTrips, levelUse) { trips, u ->
        if (u.on && !u.told) repo.capacityKwh?.let { LevelUse.example(trips, repo.tripFactor(), it) } else null
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun closeLevelNotice() = viewModelScope.launch { repo.closeLevelNotice() }

    /** Shows what would change. Nothing is changed yet. [byLevel]: older trips from the battery level instead of the reported energy. [proof]: single trips whose energy does not fit the battery. */
    fun startRecalc(byLevel: Boolean = false, proof: Boolean = false) {
        if (_recalc.value != null) return
        _recalculated.value = null
        viewModelScope.launch { _recalc.value = recalcPlan(byLevel, proof)?.let { RecalcUi(it) } }
    }

    fun closeRecalc() { if (_recalc.value?.busy != true) _recalc.value = null }

    fun leaveRecalc() { _recalculated.value = null }

    fun toggleRecalc(m: java.time.YearMonth) { _recalc.value?.let { if (!it.busy) _recalc.value = it.copy(off = if (m in it.off) it.off - m else it.off + m) } }

    /** A checked backup first, then all ticked months at once. */
    fun confirmRecalc() {
        val r = _recalc.value ?: return
        val changes = r.chosen.flatMap { it.changes }
        if (r.busy || changes.isEmpty()) return
        _recalc.value = r.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val copy = backup.writeSafe()
                check(copy.trips.containsAll(changes.map { it.before })) { "backup incomplete" }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _recalc.value = r.copy(error = R.string.dup_backup_failed)
                return@launch
            }
            loadBackupUi()
            try {
                if (withContext(Dispatchers.IO) { repo.applyRecalc(changes) }) {
                    AppLog.add(LogEvent.TRIPS_RECALCULATED, changes.size.toString())
                    _recalculated.value = changes.size
                    _recalc.value = null
                    // Nothing is left to check.
                    if (r.plan.byLevel && r.off.isEmpty()) repo.closeLevelNotice()
                } else {
                    // A trip changed since the preview: new preview with the same ticks.
                    _recalc.value = recalcPlan(r.plan.byLevel, r.plan.proof)?.let { RecalcUi(it, error = R.string.recalc_changed, off = r.off) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _recalc.value = null
                failed(e)
            }
        }
    }

    fun backupFileName() = backup.fileName()

    /** Counts up when stored data was deleted, see SavedDataPage. */
    private val _savedVersion = MutableStateFlow(0)
    val savedVersion = _savedVersion.asStateFlow()

    fun deleteStations(code: String, name: String) {
        viewModelScope.launch {
            repo.chargerFiles.delete(code)
            // The map searches again as well.
            repo.putKv(app.plumen.car.SavedChargers.KEY, "")
            _savedVersion.value++
            _toast.value = Toast(R.string.data_deleted, name, good = false)
        }
    }

    fun deleteReadings(name: String) {
        viewModelScope.launch {
            repo.db.kv().deleteAll(Readings.KEY)
            _savedVersion.value++
            _toast.value = Toast(R.string.data_deleted, name, good = false)
        }
    }

    fun deleteMapStore() = clearMapStore(plumen) { ok ->
        _savedVersion.value++
        _toast.value = if (ok) Toast(R.string.data_deleted, plumen.getString(R.string.data_map), good = false) else Toast(R.string.data_not_deleted, error = true)
    }

    /** What a problem report file holds: [problemReport], the consumption of longer trips, all battery readings and the app log of the last 14 days. */
    suspend fun fullReport(ctx: android.content.Context): String {
        val now = System.currentTimeMillis() / 1000
        val soc = runCatching { repo.kv("${app.plumen.domain.SocLog.KEY}:${settings.value.selectedVehicleId}") }.getOrNull()
        val time = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
        val readings = app.plumen.domain.SocLog.all(app.plumen.domain.SocLog.decode(soc), now) { java.time.Instant.ofEpochSecond(it).atZone(app.plumen.domain.Stats.zone).format(time) }
        val long = runCatching { app.plumen.route.RouteWeather.check(repo.db.trips().all(settings.value.selectedVehicleId)) }.getOrDefault(emptyList())
        val details = problemReport().trimEnd() + if (long.isEmpty()) "" else long.joinToString("\n", "\n\n--- Longer trips, measured and expected ---\n")
        return app.plumen.export.ReportMail.full(details, readings, app.plumen.ui.screens.logReport(ctx))
    }

    /** The card about a missing battery level: closed, or asked for again. */
    fun showNoLevel(show: Boolean) { viewModelScope.launch { repo.showNoLevel(show) } }

    fun setCarYears(years: Int) { viewModelScope.launch { repo.setCarYears(years) } }

    /** Problem report for testers: app, phone and vehicle model, no personal data (no VIN, place, account). */
    suspend fun problemReport(): String {
        val s = status.value
        val st = settings.value
        val last = runCatching { repo.kv("last_command") }.getOrNull()
        return buildString {
            appendLine("P.Lumen ${app.plumen.BuildConfig.VERSION_NAME}")
            appendLine("Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}) · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            plumen.store.trouble?.let { appendLine("Secure storage: $it") }
            appendLine("Brand: ${st.brandId} · country: ${st.country} · vehicles: ${vehicles.value.size}")
            val cars = app.plumen.domain.CarLookup.decode(runCatching { repo.kv(app.plumen.domain.CarLookup.KEY) }.getOrNull())
            appendLine("Cars in the account: " + (cars?.let { l ->
                val at = java.time.Instant.ofEpochSecond(l.at).atZone(app.plumen.domain.Stats.zone).toLocalDateTime()
                "${l.found ?: "not loaded, ${l.error}"} · asked ${at.toString().replace('T', ' ')}"
            } ?: "not asked yet"))
            appendLine("Vehicle: ${vehicles.value.firstOrNull { it.id == st.selectedVehicleId }?.label ?: "–"} · ${s?.powertrain ?: "–"}")
            appendLine("Data: soc=${s?.soc != null} range=${s?.rangeTotalKm != null} odo=${s?.odometerKm != null} doors=${s?.doorsLocked != null} 12V=${s?.battery12v?.let { "$it ${if (s.volts12v) "V" else "%"}" } ?: "–"}${if (s?.low12v == true) " (low)" else ""} soh=${s?.soh?.toInt() ?: "–"}${if (s?.sohByResistance == true) " (by resistance)" else ""}")
            appendLine("Remote: ${remote.value.block} · unsupported: ${st.unsupported.joinToString().ifEmpty { "–" }} · not in the services: ${repo.missing.value.joinToString().ifEmpty { "–" }} · shown anyway: ${st.keepShown.joinToString().ifEmpty { "–" }} · codes today: ${repo.remote.codesToday} · small packets: ${repo.remote.smallPackets ?: "–"} · set-up: ${repo.remote.setupSummary ?: "–"} · last one-time access: ${repo.remote.lastCode ?: "–"}")
            appendLine("Last SMS request: ${runCatching { repo.kv("sms_request") }.getOrNull() ?: "–"}")
            appendLine("Last command: ${last?.substringAfter(';') ?: "–"}")
            val slots = s?.programsJson?.let { app.plumen.domain.Programs.parse(it) }
            appendLine("Climate programs: " + (slots?.let { l -> "${l.count { !it.empty && it.days.any { d -> d } }} set, ${l.count { it.on }} active" } ?: "unknown") +
                if (runCatching { repo.kv("programs_missing:${st.selectedVehicleId}") }.getOrNull() == "1") " · list missing in the last answer" else "")
            val exempt = plumen.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(plumen.packageName)
            appendLine("Background: battery optimisation ${if (exempt == true) "off" else "on"} · exact alarms ${if (app.plumen.sync.ChargeAlarm.exact(plumen)) "yes" else "no"} · limit ${st.chargeLimit} % · delayed charging ${st.delayedStart ?: "–"}${if (repo.limitHold.value != null) " (held)" else ""}")
            runCatching { repo.kv("watch:log:${st.selectedVehicleId}") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { appendLine("Charge guard:\n  " + it.lines().joinToString("\n  ")) }
            appendLine("New 3D buildings: ${if (st.ownHouses) "on" else "off"} · turned off by themselves: ${app.plumen.core.HouseGuard.lastOff(plumen) ?: "never"}")
            val part = runCatching { listOf(app.plumen.core.LogText.ALERTS, app.plumen.core.LogText.MAINTENANCE).map { repo.kv("part_failed:${it.name}:${st.selectedVehicleId}") } }.getOrNull()
            val alerts = runCatching { listOf("alerts_note", "alerts_link").map { repo.kv("$it:${st.selectedVehicleId}")?.ifEmpty { null } ?: "–" } }.getOrNull()
            appendLine("Alerts: ${alerts?.get(0) ?: "–"} · offered for this car: ${alerts?.get(1) ?: "–"}")
            appendLine("Not read: alerts ${part?.get(0)?.ifEmpty { null } ?: "–"} · maintenance ${part?.get(1)?.ifEmpty { null } ?: "–"} · ignition ${s?.ignition?.ifEmpty { null } ?: "–"} · state ${s?.state() ?: "–"}")
            appendLine("Usable capacity: " + (repo.capacity.value?.let { "%.1f kWh from %d charges".format(java.util.Locale.ROOT, it.kwh, it.charges) } ?: "–"))
            appendLine("Measured trips per 100 %: " + (Evaluation(trips.value, tripEnergy.value, repo.capacityKwh, repo.fixedSize).measuredKwh(System.currentTimeMillis() / 1000)?.let { "$it kWh" } ?: "–") + if (repo.fixedSize) " (not used)" else "")
            appendLine("Last error: ${repo.lastError.value ?: "–"}")
            // Services of the car's contract (which remote functions it has); no VIN, see the mask below.
            val rights = runCatching { repo.kv("raw:rights:${st.selectedVehicleId}") }.getOrNull()
            appendLine("Rights: " + (rights?.let { rightsSummary(it) } ?: "–"))
            // What the trip history delivers: distance, energy and field names, no times or places.
            val trips = runCatching { repo.kv("raw:trips:${st.selectedVehicleId}") }.getOrNull()
            app.plumen.domain.TripRawLog.summary(trips).forEachIndexed { i, l -> appendLine("Trip ${i + 1}: $l") }
            // The battery at start and end beside the reported energy, to see what that energy includes.
            app.plumen.domain.TripRawLog.energyCheck(trips).forEachIndexed { i, l -> appendLine("Trip ${i + 1} energy: $l") }
            // Whether start and end can be right: distances between them, no places.
            app.plumen.domain.TripRawLog.placeCheck(trips).forEachIndexed { i, l -> appendLine("Trip ${i + 1} places: $l") }
            // What the shown ends come from, and how the car's position relates to the last trip.
            runCatching {
                val all = repo.db.trips().all(st.selectedVehicleId)
                val charges = repo.db.charges().all(st.selectedVehicleId)
                val stood = repo.stoodTrips(st.selectedVehicleId).first()
                val ends = repo.endChecks(st.selectedVehicleId).first()
                val sure = EndCheck.sure(ends)
                val from = TripEnds.sources(all, parked(s), charges, stood, sure).values.groupingBy { it.first }.eachCount()
                val after = all.maxByOrNull { it.startTs }?.let { t -> s?.positionAt?.let { "${(it - t.endTs) / 60} min after the last trip" } } ?: "no time"
                appendLine("Trip ends: " + TripEnds.Source.entries.joinToString(" · ") { "${it.name.lowercase().replace('_', ' ')} ${from[it] ?: 0}" } + " · position $after · direction ${if (s?.heading != null) "yes" else "no"}")
                TripEnds.startCheck(all, parked(s), charges, stood, sure).forEachIndexed { i, l -> appendLine("Start not named ${i + 1}: $l") }
                EndCheck.summary(ends).forEachIndexed { i, l -> appendLine("End held against the road ${i + 1}: $l") }
                if (!st.dayRoads) appendLine("End held against the road: off, \"Show roads\" is off")
            }
            // Only counted: saved trips stay as they are.
            appendLine("Trips saved without energy correction, last import of the whole history: ${runCatching { repo.kv("import_uncorrected:${st.selectedVehicleId}") }.getOrNull() ?: "not done yet"}")
            app.plumen.domain.TripProof.summary(runCatching { repo.db.trips().all(st.selectedVehicleId) }.getOrDefault(emptyList()), runCatching { repo.tripFactor() }.getOrDefault(1.0)).forEachIndexed { i, l -> appendLine("Trip energy replaced ${i + 1}: $l") }
            app.plumen.domain.LevelDoubt.decode(runCatching { repo.kv("${app.plumen.domain.LevelDoubt.KEY}:${st.selectedVehicleId}") }.getOrNull())?.let { d ->
                appendLine("Battery level held back: car said ${d.said} %, kept ${d.kept} % · ${(System.currentTimeMillis() / 1000 - d.ts) / 3600} h ago")
            }
            repo.noLevel.value?.takeIf { s?.soc == null }?.let { appendLine("No battery level: ${it.replies} answers · ${(System.currentTimeMillis() / 1000 - it.since) / 86400} days · ${if (it.had) "had one before" else "never one"}") }
            app.plumen.domain.ReadingCheck.counts(runCatching { repo.kv("${app.plumen.domain.ReadingCheck.COUNTS}:${st.selectedVehicleId}") }.getOrNull()).takeIf { it.isNotEmpty() }?.let { c ->
                appendLine("Values held back: " + c.entries.joinToString(" · ") { "${it.key.name.lowercase()} ${it.value}" })
            }
            appendLine("Charging time: remaining ${s?.remainingChargeSec?.let { "${it / 60} min" } ?: "–"} · counts to ${s?.chargeTo?.let { "$it %" } ?: "unknown"}")
            appendLine("Trips from the battery level: " + repo.levelUse.value.let { u -> (if (u.on) "yes" else "no") + " · " + (u.check ?: if (u.learning) "no battery size yet, energy looks too low" else "nothing to compare") })
            appendLine("kWh correction: ${st.kwhCorrection.name.lowercase()} · acting now: ${s?.let { if (it.kwhCorrected) "yes" else "no" } ?: "unknown"} · factor for trips ${runCatching { repo.tripFactor() }.getOrNull() ?: "–"} · battery size entered: ${st.batteryKwh.takeIf { it > 0 }?.let { "$it kWh" } ?: "none"}")
            appendLine("Trip energy against battery level, as reported, last import of the whole history:\n  " +
                (runCatching { repo.kv("${app.plumen.domain.EnergyCheck.KEY}:${st.selectedVehicleId}") }.getOrNull()?.replace("\n", "\n  ") ?: "not done yet"))
            runCatching { repo.kv("trip_file") }.getOrNull()?.let { appendLine("Trip file: $it") }
            // The battery's energy values as reported, to check capacity, health and correction.
            val soc = runCatching { repo.kv("${app.plumen.domain.SocLog.KEY}:${st.selectedVehicleId}") }.getOrNull()
            val points = app.plumen.domain.SocLog.decode(soc)
            appendLine("Residual per percent while charging, as reported, last 14 days:\n  " +
                app.plumen.domain.EnergyCheck.charging(points, System.currentTimeMillis() / 1000 - app.plumen.domain.SocLog.KEEP_SEC).joinToString("\n  "))
            app.plumen.domain.DriveCheck.summary(runCatching { repo.kv("${app.plumen.domain.DriveCheck.KEY}:${st.selectedVehicleId}") }.getOrNull())
                .forEachIndexed { i, l -> appendLine("Drive ${i + 1}: $l") }
            val answers = runCatching { withContext(Dispatchers.IO) { repo.rawStore.read(RawKind.STATUS, st.selectedVehicleId, System.currentTimeMillis() / 1000) } }.getOrDefault(emptyList())
            if (s != null && s.soc == null) answers.lastOrNull { it.json != null }?.let { appendLine("No battery level, fields sent: " + app.plumen.domain.StatusParser.energyFields(it.json)) }
            // Whether the car contradicts itself about the cable; no place.
            runCatching { withContext(Dispatchers.IO) { app.plumen.domain.CableCheck.summary(answers) } }
                .getOrDefault(emptyList()).forEachIndexed { i, l -> appendLine("Cable ${i + 1}: $l") }
            // Why the climate control did not start, and whether the car keeps its location to itself; no place.
            runCatching { withContext(Dispatchers.IO) { app.plumen.domain.CarSays.summary(answers) } }
                .getOrDefault(emptyList()).forEachIndexed { i, l -> appendLine("Climate and privacy ${i + 1}: $l") }
            runCatching { repo.cableTrust() }.getOrNull()?.let { appendLine("Cable: ${it.summary()}") }
            runCatching { repo.kv("raw:car_display") }.getOrNull()?.let { appendLine("Android Auto: $it") }
            app.plumen.domain.SocLog.summary(points).forEachIndexed { i, l -> appendLine("Battery ${i + 1}: $l") }
            // Picture links help with picture problems (background, shadow); anything that looks like a VIN is masked.
            vehicles.value.firstOrNull { it.id == st.selectedVehicleId }?.pictures.orEmpty().take(4).forEachIndexed { i, u ->
                val link = carPictureUrl(u)
                appendLine("Picture ${i + 1}: ${pictureSize(link) ?: "–"} · ${link.replace(VIN, "<vin>")}")
            }
            Pictures.asked()?.let { appendLine("Picture server: $it") }
            Pictures.errorLines().forEach { appendLine("Picture not loaded: $it") }
            reloadError?.let { appendLine("Pictures downloaded again: failed · $it") }
            shownPictures().takeIf { it.isNotEmpty() }?.let { list ->
                appendLine("Shown pictures: " + list.joinToString(" · ") { (what, u) -> "$what ${SharpPictures.address(plumen, u)?.let(::pictureSize) ?: "small"}" })
            }
            app.plumen.core.CrashLog.read(plumen)?.let { appendLine(); appendLine("Last crash:"); appendLine(app.plumen.domain.Redact.text(it).lines().take(25).joinToString("\n")) }
        }
    }

    /** A place to show, requested from outside (shortcut "stats" or "location"). */
    private val _openRequest = MutableStateFlow<String?>(null)
    val openRequest = _openRequest.asStateFlow()
    /** False while the app is open for something: a notification, a shortcut, a shared place or the way back from the sign-in. */
    val openedPlainly = MutableStateFlow(false)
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
        val sentAt = System.currentTimeMillis() / 1000
        val before = status.value
        val id = System.nanoTime()
        val setting = onOk != null && (cmd == Command.CHARGE_START || cmd == Command.CHARGE_STOP)
        _command.value = CommandProgress(id, cmd, setting)
        retry = { send(cmd, delayedAt, programs, onOk) }
        fun show(block: (CommandProgress) -> CommandProgress) { _command.value = _command.value?.let { if (it.id == id) block(it) else it } }
        val slow = launch { kotlinx.coroutines.delay(CommandProgress.SLOW_SEC * 1000); show { it.copy(slow = true) } }
        fun fail(step: CommandStep?, res: Int, report: CommandReport? = null) {
            show { it.copy(step = step ?: it.step, error = res, report = report) }
            // Sent from a sheet, which covers the card.
            if (onOk != null) say(res)
        }
        try {
            // The button (not a delayed-charging setting, which has its own follow-up).
            if (cmd == Command.CHARGE_START && onOk == null) withContext(Dispatchers.IO) { repo.startedByUser() }
            val taken = CompletableDeferred<Unit>()
            var lastAnswer: String? = null
            // Only what the car visibly does counts without the final answer; a setting never does.
            val visible = onOk == null && canLookEarly(cmd)
            // Null: the car showed it before Stellantis sent its final answer, which can take minutes.
            val answer: CommandResult? = coroutineScope {
                val sending = async(Dispatchers.IO) { repo.send(cmd, delayedAt, programs) { lastAnswer = it; taken.complete(Unit) } }
                val looking = async {
                    taken.await()
                    show { it.copy(step = CommandStep.ACCEPTED) }
                    val seen = visible && waitForCar(sentAt, LOOK_EARLY_S, LOOK_EARLY_GAP_MS, { showsEarly(cmd, it, sentAt, delayedAt) }) { show { it.copy(step = CommandStep.DONE) } }
                    if (!seen) awaitCancellation()
                }
                select {
                    sending.onAwait { looking.cancel(); it }
                    looking.onAwait { sending.cancel(); null }
                }
            }
            val r = answer ?: CommandResult(false, error = CommandResult.UNDERWAY)
            val feature = featureOf(cmd)
            if (r.notSupported && feature != null) {
                // The car does not have this function, or its services do not include it, so the button goes away.
                update { it.copy(unsupported = it.unsupported + feature, keepShown = it.keepShown - feature) }
                _command.value = null
                say(R.string.msg_not_supported)
            } else if (r.ok || r.underway) {
                if (r.ok) onOk?.invoke()
                // "0" only means Stellantis took the command. The button stays busy until the car
                // itself shows it (new state or a fresh report), at most [CONFIRM_TIMEOUT_S].
                show { it.copy(step = maxOf(it.step, CommandStep.ACCEPTED)) }
                var seen: app.plumen.domain.VehicleStatus? = null
                val confirmed = repo.demo || answer == null || (r.ok || visible) && waitForCar(
                    sentAt, if (r.ok) CONFIRM_AFTER_S else LAST_LOOK_S, shown = { if (r.ok) shows(cmd, it, sentAt, delayedAt) else showsEarly(cmd, it, sentAt, delayedAt) },
                    failed = { seen = it; cmd == Command.CLIMATE_ON && ClimateStart.reason(it, before, sentAt) != null && !it.preconditioning },
                ) { show { it.copy(step = CommandStep.DONE) } }
                when {
                    confirmed -> {
                        if (!r.ok) withContext(Dispatchers.IO) { repo.confirmedByCar(cmd, lastAnswer, System.currentTimeMillis() / 1000 - sentAt) }
                        show { it.copy(finished = true) }
                        if (onOk != null) say(R.string.msg_command_ok)
                        featureOf(cmd)?.let { repo.putKv("noreply:$it", "0") }
                        viewModelScope.launch {
                            kotlinx.coroutines.delay(CommandProgress.SHOW_DONE_SEC * 1000)
                            if (_command.value?.id == id) _command.value = null
                        }
                    }
                    cmd == Command.CLIMATE_ON && ClimateStart.failed(seen, before, sentAt) -> fail(CommandStep.DONE, CommandProblem.NOT_STARTED.text, CommandReport(
                        cmd, sentAt * 1000, CommandProblem.NOT_STARTED, r.steps + StepAt(ReportStep.UNCONFIRMED, System.currentTimeMillis()),
                        climate = ClimateStart.reason(seen, before, sentAt), lowLevel = ClimateStart.lowLevel(seen),
                    ))
                    r.ok && noReply(cmd) -> { _command.value = null; say(R.string.msg_hidden_no_reply) }
                    else -> fail(null, R.string.cmd_not_confirmed, CommandReport(
                        cmd, sentAt * 1000, CommandProblem.UNCONFIRMED, if (r.ok) r.steps + StepAt(ReportStep.UNCONFIRMED, System.currentTimeMillis()) else r.steps,
                    ))
                }
                if (cmd == Command.CHARGE_START || cmd == Command.WAKE) Scheduler.startChargeWatch(getApplication(), 90)
            } else fail(
                CommandProgress.failedAt(r),
                CommandProblem.of(r)?.text ?: R.string.msg_command_not_ready,
                CommandProblem.of(r)?.let { CommandReport(cmd, sentAt * 1000, it, r.steps, repo.auth.brand.label) },
            )
        } finally { slow.cancel(); _busy.value = null; updateRemoteInfo() }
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

    /** Shows the hidden functions again (Settings › Account connection) and starts counting from zero. */
    fun showHidden() = viewModelScope.launch {
        HORN_LIGHTS.forEach { repo.putKv("noreply:$it", "0") }
        update { app.plumen.domain.HiddenFunctions.show(it, repo.missing.value) }
    }

    /** Takes [showHidden] back. */
    fun hideAgain() = update { app.plumen.domain.HiddenFunctions.hide(it) }

    private val _pictures = MutableStateFlow(PicturesUi())
    /** The download started with the button in the picture sheets. */
    val picturesUi = _pictures.asStateFlow()
    fun clearPicturesUi() { if (!_pictures.value.busy) _pictures.value = PicturesUi() }

    /** Why the download button failed the last time, whichever step it was. */
    private var reloadError: String? = null

    /** Downloads the car's pictures again. The old ones stay until the new ones are here. */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun reloadPictures() = viewModelScope.launch {
        if (_pictures.value.busy) return@launch
        _pictures.value = PicturesUi(busy = true)
        val started = System.currentTimeMillis()
        reloadError = null
        var refused = false
        val done = runCatching {
            withContext(Dispatchers.IO) {
                val loader = coil.Coil.imageLoader(plumen)
                var n = 0
                // Past the caches; a failed answer leaves the stored picture as it is.
                repo.refreshVehicles { list ->
                    val urls = list.firstOrNull { it.id == settings.value.selectedVehicleId }?.pictures.orEmpty()
                    val failed = mutableListOf<Throwable>()
                    var lost = false
                    // All at once: the server may need several tries for each.
                    val answers = coroutineScope {
                        urls.map { u -> async {
                        val req = coil.request.ImageRequest.Builder(plumen).data(carPictureUrl(u)).size(64)
                            .diskCachePolicy(coil.request.CachePolicy.WRITE_ONLY).memoryCachePolicy(coil.request.CachePolicy.DISABLED).build()
                        u to loader.execute(req)
                        } }.awaitAll()
                    }
                    for ((u, answer) in answers) (answer as? coil.request.ErrorResult)?.let {
                        failed += it.throwable
                        // Under a new address there is no stored picture to keep.
                        if (!isStored(carPictureUrl(u))) lost = true
                    }
                    n = urls.size - failed.size
                    refused = urls.isNotEmpty() && failed.size == urls.size && failed.all { it is coil.network.HttpException }
                    if (failed.isNotEmpty()) reloadError = "${failed.size} of ${urls.size} · ${Pictures.reason(failed.first())}"
                    // Then the cars keep their old addresses, and with them their pictures.
                    if (lost || n == 0) failed.firstOrNull()?.let { throw it }
                }
                if (n > 0) loader.memoryCache?.clear()
                n
            }
        }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; if (reloadError == null) reloadError = Pictures.reason(it); 0 }
        if (done == 0 && reloadError == null) reloadError = "no pictures for this car"
        (700 - (System.currentTimeMillis() - started)).takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
        if (done > 0) CarPictures.version.intValue++
        _pictures.value = PicturesUi(done = done, refused = done == 0 && refused)
        // Then the sharp ones, unnoticed: the small ones are there already.
        if (done > 0 && shownPictures().map { (_, u) -> u }.distinct().map { SharpPictures.renew(plumen, it) }.any { it }) {
            coil.Coil.imageLoader(plumen).memoryCache?.clear()
            CarPictures.version.intValue++
        }
    }

    /** The pictures of the large views on the vehicle page, by what they are for. */
    private fun shownPictures(): List<Pair<String, String>> {
        val s = settings.value
        val all = vehicles.value.firstOrNull { it.id == s.selectedVehicleId }?.pictures.orEmpty()
        if (all.isEmpty()) return emptyList()
        return listOfNotNull("standard" to all[s.imageIndex.coerceIn(all.indices)], all.getOrNull(s.chargeImageIndex)?.let { "charging" to it }, all.getOrNull(s.driveImageIndex)?.let { "driving" to it })
    }

    /** The picture while charging together with its charging flap. */
    fun saveChargePicture(index: Int, flap: String) {
        val c = flapCentre(parseFlap(flap))
        update { it.copy(chargeImageIndex = index, chargeFlap = flap, chargePortX = c.x, chargePortY = c.y) }
        _toast.value = Toast(R.string.charge_flap_saved, good = true)
    }

    /** The picture while driving; [wheels] are none on a view from an angle. */
    fun saveDrivePicture(index: Int, wheels: List<List<app.plumen.domain.Spot>>, turned: Boolean = false) {
        update { it.copy(driveImageIndex = index, driveWheels = app.plumen.domain.Wheel.text(wheels), driveTurned = turned) }
        if (wheels.isNotEmpty()) _toast.value = Toast(R.string.wheels_saved, good = true)
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private fun isStored(url: String) = coil.Coil.imageLoader(plumen).diskCache?.openSnapshot(url)?.use { true } == true

    /** Width and height of a stored car picture as delivered, for the problem report. */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private fun pictureSize(url: String): String? = runCatching {
        coil.Coil.imageLoader(plumen).diskCache?.openSnapshot(url)?.use { snap ->
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(snap.data.toString(), o)
            "${o.outWidth}×${o.outHeight}".takeIf { o.outWidth > 0 }
        }
    }.getOrNull()

    /** The command shown under the buttons: running, just finished, or failed. */
    private val _command = MutableStateFlow<CommandProgress?>(null)
    val command = _command.asStateFlow()
    private var retry: (() -> Unit)? = null
    fun retryCommand() { retry?.invoke() }

    /** Puts a failed command away; the line about the last failure then stays away as well. */
    fun closeCommand(id: Long) {
        if (_command.value?.let { it.id == id && !it.running } != true) return
        repo.commandFault.value?.let(::closeFault)
        _command.value = null
    }

    fun closeFault(f: CommandReport) { viewModelScope.launch { repo.seeFault(f) } }

    init {
        // The card must not say that the climate control is off while the car reports it on.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(status, _command, repo.commandFault) { s, c, f -> c?.takeIf { it.report?.overtaken(s) == true } to f?.takeIf { it.overtaken(s) } }
                .distinctUntilChanged().collect { (c, f) -> if (c != null) closeCommand(c.id) else if (f != null) closeFault(f) }
        }
    }

    /**
     * Polls the car's status until it shows the command: the expected state (climate, charging,
     * locks, delayed time) or, for commands without a state (horn, lights, wake), any report
     * newer than the command. False when nothing came in time, or once [failed] says why. [onReport]: the car has reported since.
     */
    private suspend fun waitForCar(
        sentAt: Long, atLeast: Long, gapMs: Long = 8_000, shown: (app.plumen.domain.VehicleStatus) -> Boolean, failed: (app.plumen.domain.VehicleStatus) -> Boolean = { false }, onReport: () -> Unit,
    ): Boolean {
        // The answer from Stellantis may itself have taken minutes.
        val until = maxOf(sentAt + CONFIRM_TIMEOUT_S, System.currentTimeMillis() / 1000 + atLeast)
        kotlinx.coroutines.delay(4_000)
        while (System.currentTimeMillis() / 1000 < until) {
            val s = withContext(Dispatchers.IO) { runCatching { repo.refresh(force = true, why = LogText.COMMAND, statusOnly = true) }.getOrNull() }
            if (s != null && shown(s)) return true
            if ((s?.updatedAt ?: 0L) > sentAt) onReport()
            if (s != null && failed(s)) return false
            kotlinx.coroutines.delay(gapMs)
        }
        return false
    }


    /** "Keep it on": no hint about this climate program for a week. Nothing is sent to the car. */
    fun keepClimateOn(key: String) = viewModelScope.launch(Dispatchers.IO) {
        repo.keepClimateOn(key)
        say(R.string.climate_hint_kept)
    }

    fun closePriceAsk(a: app.plumen.domain.PriceAsk) = viewModelScope.launch(Dispatchers.IO) { repo.putAwayPriceAsk(a.startTs) }

    fun answerPrice(a: app.plumen.domain.PriceAsk, price: Double) = viewModelScope.launch(Dispatchers.IO) {
        if (repo.answerPrice(a.startTs, price)) _toast.value = Toast(R.string.price_saved, app.plumen.ui.Fmt.shortPrice(price) + "/kWh", good = true)
    }

    fun refreshWeather() = viewModelScope.launch(Dispatchers.IO) { runCatching { repo.refreshWeather(force = true) } }

    suspend fun searchPlaces(query: String): List<app.plumen.weather.Place> = withContext(Dispatchers.IO) {
        runCatching { repo.searchPlaces(query, java.util.Locale.getDefault().language) }.getOrDefault(emptyList())
    }

    private val _sms = MutableStateFlow(SmsUi())
    val sms = _sms.asStateFlow()
    private val _setup = MutableStateFlow(SetupUi())
    val setup = _setup.asStateFlow()

    /** Why a request to Stellantis failed, as a sentence; never what the server answered. */
    private fun reason(e: Exception): Int = when (e) {
        is app.plumen.api.AuthExpiredException -> R.string.remote_need_login
        is app.plumen.remote.CodeLimitException -> R.string.setup_no_codes
        is java.io.IOException -> R.string.cmd_err_connection
        is app.plumen.remote.RemoteControl.NoCustomerException -> R.string.sms_no_customer
        else -> R.string.sms_refused
    }

    /** For the problem report, in English: when the last SMS was asked for and how that went. No number, no code. */
    private suspend fun noteSms(e: Exception?) {
        if (e != null) AppLog.add(LogEvent.SMS_FAILED, AppLog.reason(e) + smsStep(e))
        val at = java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ')
        runCatching { withContext(Dispatchers.IO) { repo.putKv("sms_request", "$at · " + if (e == null) "accepted" else ((e as? app.plumen.api.ApiException)?.short ?: e.javaClass.simpleName) + smsStep(e)) } }
    }

    fun requestSms() {
        if (_sms.value.busy) return
        _sms.value = SmsUi(busy = true)
        viewModelScope.launch {
            _sms.value = try {
                withContext(Dispatchers.IO) { repo.remote.requestSms() }
                AppLog.add(LogEvent.SMS_REQUESTED)
                noteSms(null)
                SmsUi(okAt = android.os.SystemClock.elapsedRealtime())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                noteSms(e)
                // Only a hint: the car may still have remote control.
                val without = (e as? app.plumen.api.ApiException)?.code == 400 && runCatching { withContext(Dispatchers.IO) { repo.withoutRemote() } }.getOrDefault(false)
                SmsUi(error = if (without) R.string.sms_no_remote else reason(e), brand = repo.auth.brand.label)
            }
        }
    }

    /** Activates with the SMS code and PIN, then checks the connection. [accepted]: the code is used up, so the fields can be emptied. */
    fun activateRemote(sms: String, pin: String, accepted: () -> Unit) {
        if (_setup.value.busy) return
        _setup.value = SetupUi(SetupPhase.ACTIVATING)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repo.remote.activate(sms.trim(), pin.trim()) }
                accepted()
                if (_command.value?.running == false) _command.value = null // a failure from before the set-up
                _setup.value = SetupUi(SetupPhase.CHECKING)
                val fault = withContext(Dispatchers.IO) { repo.checkRemote() }
                _setup.value = if (fault == null) SetupUi(SetupPhase.WORKS) else SetupUi(SetupPhase.FAILED, fault.afterSetup, fault)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: app.plumen.remote.AuthenticatorRejectedException) {
                AppLog.add(LogEvent.REMOTE_CHECK_FAILED, e.code ?: e.message)
                _setup.value = SetupUi(SetupPhase.FAILED, when (e.reason) {
                    app.plumen.remote.AuthenticatorRejectedException.Reason.WRONG -> R.string.setup_wrong
                    app.plumen.remote.AuthenticatorRejectedException.Reason.BLOCKED -> R.string.setup_blocked
                    app.plumen.remote.AuthenticatorRejectedException.Reason.LOCKED -> R.string.setup_locked
                    app.plumen.remote.AuthenticatorRejectedException.Reason.OTHER -> R.string.setup_other
                })
            } catch (e: Exception) {
                AppLog.add(LogEvent.REMOTE_CHECK_FAILED, AppLog.reason(e))
                _setup.value = SetupUi(SetupPhase.FAILED, reason(e))
            } finally { updateRemoteInfo() }
        }
    }

    /** The connection check once more, without a new SMS. */
    fun checkRemoteAgain() {
        if (_setup.value.busy) return
        _setup.value = SetupUi(SetupPhase.CHECKING)
        viewModelScope.launch {
            try {
                val fault = withContext(Dispatchers.IO) { repo.checkRemote(again = true) }
                _setup.value = if (fault == null) SetupUi(SetupPhase.WORKS) else SetupUi(SetupPhase.FAILED, fault.afterSetup, fault)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _setup.value = SetupUi(SetupPhase.FAILED, reason(e))
            } finally { updateRemoteInfo() }
        }
    }

    /** The results belong to the visit of the page; what still runs goes on, and so does the wait for the next SMS. */
    fun leaveSetup() {
        // The code of an SMS that did its work is used up.
        if (_sms.value.error != null || _setup.value.phase == SetupPhase.WORKS) _sms.value = SmsUi()
        if (!_setup.value.busy) _setup.value = SetupUi()
    }

    /** The last command when it failed; the demo has none. */
    val commandFault = kotlinx.coroutines.flow.combine(repo.commandFault, settings) { f, s -> f.takeIf { !s.demo } }

    fun resetRemote() { repo.remote.reset(); _setup.value = SetupUi(); updateRemoteInfo() }

    fun setCategory(ids: List<Long>, c: TripCategory) = viewModelScope.launch(Dispatchers.IO) { repo.chooseCategory(ids, c) }

    /** The trips (by their start) that were marked as Tax by themselves. */
    val autoTax: StateFlow<Set<Long>> = vehicleId.flatMapLatest { repo.autoCategories(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    private val _markingPast = MutableStateFlow(false)
    val markingPast = _markingPast.asStateFlow()

    /** A checked backup first, then the past direct trips between Home and Work become Tax. */
    fun markPastCommutes() {
        if (_markingPast.value) return
        _markingPast.value = true
        viewModelScope.launch {
            try {
                try { backup.writeSafe() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { say(R.string.dup_backup_failed); return@launch }
                loadBackupUi()
                withContext(Dispatchers.IO) { repo.markPastCommutes() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed(e) } finally { _markingPast.value = false }
        }
    }

    /** Battery levels (start, end) typed in for a shown trip; null lets the app calculate them again. */
    fun setTripSoc(ids: List<Long>, levels: Pair<Double, Double>?) = viewModelScope.launch {
        try { withContext(Dispatchers.IO) { repo.setTripSoc(ids, levels) } }
        catch (e: Exception) { failed(e) }
    }

    fun importTrips() = viewModelScope.launch {
        _refreshing.value = true
        try {
            val r = withContext(Dispatchers.IO) {
                if (repo.status.value == null) repo.refresh(why = LogText.IMPORT)
                repo.importHistory()
            }
            if (r == null && !repo.demo) {
                repo.lastFailure?.takeIf { repo.lastError.value != null }?.let { requestFailed(it, R.string.msg_failed, R.string.msg_failed_plain) } ?: say(R.string.msg_no_vehicle_data)
                return@launch
            }
            // Also say so when there was nothing new, with the newest trip the history has.
            val newest = r?.newestStart
            when {
                r == null || r.added + r.filled + r.extended > 0 || newest == null -> _message.value = UiMessage(R.string.msg_import_done, (r?.seen ?: 0).toString(), (r?.added ?: 0).toString(), listOf(((r?.filled ?: 0) + (r?.extended ?: 0)).toString()), long = true)
                else -> _message.value = UiMessage(R.string.msg_import_nothing, r.seen.toString(), app.plumen.ui.Fmt.dateTime(newest), long = true)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { requestFailed(e, R.string.msg_failed, R.string.msg_failed_plain) } finally { _refreshing.value = false }
    }

    fun update(block: (AppSettings) -> AppSettings) {
        val before = repo.settings.value
        repo.settings.update(block)
        val after = repo.settings.value
        if (before.distanceUnit != after.distanceUnit || before.currency != after.currency)
            viewModelScope.launch { runCatching { app.plumen.widget.Widgets.updateAll(getApplication()) } }
        if (before.chargeLimit != after.chargeLimit || before.liveCharging != after.liveCharging)
            viewModelScope.launch { repo.chargingSettingsChanged(limit = before.chargeLimit != after.chargeLimit) }
    }

    /** Home, Work and own places for the map (Settings › Navigation and map › My places). */
    val places: StateFlow<List<app.plumen.domain.MyPlace>> = repo.places
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun savePlace(p: app.plumen.domain.MyPlace) { viewModelScope.launch { repo.savePlace(p); markCommutes() } }
    fun deletePlace(id: String) { viewModelScope.launch { repo.deletePlace(id); markCommutes() } }

    /** The switch or an address has changed: it counts from now on. */
    private suspend fun markCommutes() { runCatching { withContext(Dispatchers.IO) { repo.markCommutes() } } }
    fun setCommutes(on: Boolean, firstOnly: Boolean) {
        update { it.copy(commuteTax = on, commuteFirst = firstOnly) }
        viewModelScope.launch { markCommutes() }
    }

    val serviceLog: StateFlow<List<app.plumen.domain.ServiceEntry>> = vehicleId.flatMapLatest { repo.serviceLog(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val serviceReset: StateFlow<app.plumen.domain.ServiceReset.Found?> = vehicleId.flatMapLatest { repo.serviceReset(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun saveService(vid: String, e: app.plumen.domain.ServiceEntry) { viewModelScope.launch { repo.saveService(vid, e) } }
    fun deleteService(vid: String, id: String) { viewModelScope.launch { repo.deleteService(vid, id) } }
    fun answerServiceReset(vid: String) { viewModelScope.launch { repo.answerServiceReset(vid) } }

    /** Stored raw answers of the last 7 days: the day chosen in the bars, and whether the trips are limited to it. */
    val rawDay = MutableStateFlow<java.time.LocalDate?>(null)
    val rawDayOnly = MutableStateFlow(false)
    val rawTrips: StateFlow<String?> = vehicleId.flatMapLatest { repo.db.kv().observe("raw:trips:$it") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val syncDays: StateFlow<String?> = vehicleId.flatMapLatest { repo.db.kv().observe("raw:sync:$it") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)


    /** The kind whose stored answers are open, and the one trip they are limited to ([openTripRaw]). */
    val rawKind = MutableStateFlow(RawKind.STATUS)
    val rawTrip = MutableStateFlow<LongRange?>(null)
    fun openRaw(kind: RawKind) { rawKind.value = kind; rawTrip.value = null }
    fun openTripRaw(starts: LongRange) { rawKind.value = RawKind.TRIPS; rawTrip.value = starts; rawDayOnly.value = false }

    /** The stored answers of every kind but the trips (those are [rawTrips]). */
    val rawAnswers: StateFlow<Map<RawKind, List<app.plumen.domain.RawAnswer>>> =
        kotlinx.coroutines.flow.combine(vehicleId, repo.rawStore.version) { v, _ -> v }
            .mapLatest { v ->
                val now = System.currentTimeMillis() / 1000
                withContext(Dispatchers.IO) { (RawKind.entries - RawKind.TRIPS).associateWith { k -> runCatching { repo.rawStore.read(k, v, now) }.getOrDefault(emptyList()) } }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** The hidden app log: the tab it opens on, null while it is closed. */
    val appLog = MutableStateFlow<app.plumen.core.LogLevel?>(null)

    /** Logo candidates for [brand] from Wikimedia Commons (thumbnail URLs, PNG renderings of SVGs included). */
    suspend fun searchLogos(brand: String): List<String> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode("$brand logo", "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$q" +
            "&gsrnamespace=6&gsrlimit=12&prop=imageinfo&iiprop=url%7Cmime&iiurlwidth=330&format=json"
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", Pictures.USER_AGENT).build()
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
            val req = okhttp3.Request.Builder().url(url).header("User-Agent", Pictures.USER_AGENT).build()
            app.plumen.api.Http.client.newCall(req).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                r.body!!.byteStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            }
            update { it.copy(logoPath = target.absolutePath + "?" + System.currentTimeMillis()) }
        }.onFailure { requestFailed(it, R.string.msg_failed, R.string.msg_failed_plain) }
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
        }.onFailure { failed(it) }
    }

    companion object {
        /** Longest wait for the car to confirm a command, in seconds. */
        const val CONFIRM_TIMEOUT_S = 120L
        /** At least so long after a late "done" from Stellantis, and after no final answer at all. */
        const val CONFIRM_AFTER_S = 60L
        const val LAST_LOOK_S = 20L
        /** Looking at the car while Stellantis has not sent its final answer yet: until that comes. */
        const val LOOK_EARLY_S = 300L
        const val LOOK_EARLY_GAP_MS = 15_000L

        /**
         * Only commands whose effect the car reports. Horn, lights and doors wait for the final
         * answer, which may say that the car has no such function.
         */
        fun canLookEarly(cmd: Command): Boolean = when (cmd) {
            Command.CLIMATE_ON, Command.CLIMATE_OFF, Command.CHARGE_START, Command.CHARGE_STOP, Command.WAKE -> true
            else -> false
        }

        /**
         * Whether the car shows it although the final answer is missing. Stricter than [shows]: any
         * report may still come from the car waking up. Never for a setting ([delayedAt]): the car
         * may have had that time before, and "PT0S" (none) reads as 23:00.
         */
        fun showsEarly(cmd: Command, s: app.plumen.domain.VehicleStatus, sentAt: Long, delayedAt: Pair<Int, Int>?): Boolean =
            canLookEarly(cmd) && delayedAt == null && (s.updatedAt ?: 0L) > sentAt && shows(cmd, s, sentAt, delayedAt) &&
                !(cmd == Command.CHARGE_STOP && s.charging)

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

        /** Optional vehicle functions, hidden once the vehicle refuses them. */
        val HORN_LIGHTS = setOf("HORN", "LIGHTS")

        /** Wider than the one in Redact: also masks 17 letters without a digit. */
        private val VIN = Regex("\\b[A-HJ-NPR-Z0-9]{17}\\b", RegexOption.IGNORE_CASE)

        /** "code name [mqtt services]" per service of a rights answer, one line each, VINs masked. */
        fun rightsSummary(raw: String): String = runCatching {
            val units = (app.plumen.core.AppJson.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject)
                ?.get("services") as? kotlinx.serialization.json.JsonObject ?: return@runCatching raw.take(600).replace(VIN, "<vin>")
            units.values.flatMap { (it as? kotlinx.serialization.json.JsonArray).orEmpty() }.mapNotNull { e ->
                val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
                val mqtt = (o["mqtt_services"] as? kotlinx.serialization.json.JsonArray)?.joinToString(",") { (it as? kotlinx.serialization.json.JsonPrimitive)?.content ?: it.toString() }
                listOfNotNull(str("code"), str("name"), mqtt?.let { "[$it]" }).joinToString(" ")
            }.distinct().joinToString("\n  ", prefix = "\n  ").replace(VIN, "<vin>")
        }.getOrElse { "–" }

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
