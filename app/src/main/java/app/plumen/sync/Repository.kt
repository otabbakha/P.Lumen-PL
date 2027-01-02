package app.plumen.sync

import app.plumen.domain.Commute
import app.plumen.db.TripCategory
import androidx.room.withTransaction
import android.content.Context
import app.plumen.R
import app.plumen.api.AuthExpiredException
import app.plumen.api.LoginState
import app.plumen.api.StellantisApi
import app.plumen.api.StellantisAuth
import app.plumen.core.AppJson
import app.plumen.core.nowSec
import app.plumen.core.AppLog
import app.plumen.core.LogEvent
import app.plumen.core.LogText
import app.plumen.core.arr
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.str
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import app.plumen.db.AppDatabase
import app.plumen.db.Charge
import app.plumen.db.KeyValue
import app.plumen.db.Trip
import app.plumen.domain.PriceAsk
import app.plumen.domain.CableTrust
import app.plumen.domain.Capacity
import app.plumen.domain.LevelDoubt
import app.plumen.domain.LevelUse
import app.plumen.domain.CarLookup
import app.plumen.domain.CarAlerts
import app.plumen.domain.ChargeCalc
import app.plumen.domain.ChargeDedupe
import app.plumen.domain.ChargeGuard
import app.plumen.domain.DemoData
import app.plumen.domain.DriveCheck
import app.plumen.domain.LiveTrip
import app.plumen.domain.ImportResult
import app.plumen.domain.NotFound
import app.plumen.domain.RawKind
import app.plumen.domain.RawStore
import app.plumen.domain.Stats
import app.plumen.domain.StopsDone
import app.plumen.domain.StatusParser
import app.plumen.domain.BatteryHealth
import app.plumen.domain.BatterySizes
import app.plumen.domain.HealthForAge
import app.plumen.domain.ServiceEntry
import app.plumen.domain.ServiceLog
import app.plumen.domain.ServiceReset
import app.plumen.domain.Readings
import app.plumen.domain.SocLog
import app.plumen.domain.SocPoint
import app.plumen.domain.TripImporter
import app.plumen.domain.VehicleStatus
import app.plumen.domain.TripProof
import app.plumen.remote.Command
import app.plumen.remote.CommandProblem
import app.plumen.remote.CommandReport
import app.plumen.remote.CommandResult
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import app.plumen.domain.MyPlace
import app.plumen.domain.MyPlaces
import kotlinx.coroutines.flow.MutableStateFlow
import app.plumen.weather.WeatherClient
import app.plumen.weather.WeatherNow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class StoredVehicle(val id: String, val vin: String, val label: String, val pictures: List<String>)

@Serializable
data class Maintenance(val km: Double?, val days: Double?, val fetchedAt: Long)

@Serializable
data class ChargeWatchState(val startedAt: Long = 0, val stopTries: Int = 0, val lastStopTry: Long = 0, val lastWake: Long = 0, val stoppedAtSoc: Double? = null,
    /** Charging was started by hand at the limit. */
    val released: Boolean = false,
    /** During this plug-in, only a stop with a later time worked (see [ChargeGuard.holdTime]). */
    val lateStop: Boolean = false)

/** The next check of the charge guard; [alarmAt] is kept even while the phone sleeps. [awaitCar]: a command was just sent. */
data class WatchNext(val delaySec: Long, val alarmAt: Long?, val awaitCar: Boolean = false)

/** The user's own delayed charging (on or off, start time) while the guard holds the car at the limit. */
@Serializable
data class LimitHold(val plugAt: Long, val delayed: Boolean, val hour: Int? = null, val minute: Int? = null, val tries: Int = 0, val lastTry: Long = 0,
    /** Tries to give it back since the car was plugged in. */
    val cableTries: Int = 0,
    /** Mileage and time of the last stop at the limit; null and 0 for a hold from an older version. */
    val odo: Double? = null, val at: Long = 0)

/** So long evcc is left alone after it could not be reached (seconds). */
private const val EVCC_PAUSE = 900L

/**
 * Single source of truth: talks to the cloud, keeps the database up to date and exposes state.
 * Polling cadence (≈ 1/8 of what the HA integration does): parked every 15 min (Android minimum),
 * charging every 2 min (see ChargeGuard); trip history hourly and 15 min after parking;
 * maintenance every 6 h, alerts with every background run.
 */
class Repository(
    private val ctx: Context,
    val settings: Settings,
    private val store: SecureStore,
    val db: AppDatabase,
    val auth: StellantisAuth,
    private val api: StellantisApi,
    val remote: RemoteControl,
) {
    private val lock = Mutex()

    /** Every answer of the last 7 days, for the cloud data pages. */
    val rawStore = RawStore(java.io.File(ctx.filesDir, "raw")) { Stats.date(it) }
    /** The charging stations of the countries in use. */
    val chargerFiles = app.plumen.car.ChargerFiles.open(java.io.File(ctx.filesDir, "chargers"))

    /** What the user has paid at the fast chargers of each network. */
    suspend fun networkPrices(): List<app.plumen.route.NetworkPrice> = withContext(Dispatchers.Default) {
        val paid = app.plumen.route.NetworkPrices.paid(db.charges().all(vehicleId), System.currentTimeMillis() / 1000)
        app.plumen.route.NetworkPrices.of(paid, chargerFiles.onPhone(paid.map { it.latitude!! to it.longitude!! }, app.plumen.route.NetworkPrices.NEAR_KM))
    }

    /** Never lets a full disk stop the real work. */
    private fun keepRaw(kind: RawKind, vid: String, answer: JsonElement, now: Long): Boolean =
        runCatching { rawStore.add(kind, vid, answer, now) }.getOrDefault(false)

    private val _status = MutableStateFlow<VehicleStatus?>(null)
    val status: StateFlow<VehicleStatus?> = _status.asStateFlow()
    private val _vehicles = MutableStateFlow<List<StoredVehicle>>(emptyList())
    val vehicles: StateFlow<List<StoredVehicle>> = _vehicles.asStateFlow()
    private val _maintenance = MutableStateFlow<Maintenance?>(null)
    val maintenance: StateFlow<Maintenance?> = _maintenance.asStateFlow()
    private val _loginState = MutableStateFlow(auth.state)
    val loginState: StateFlow<LoginState> = _loginState.asStateFlow()
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()
    /** The error behind [lastError]. */
    @Volatile var lastFailure: Exception? = null
        private set

    val vehicleId: String get() = settings.value.selectedVehicleId
    val vehicle: StoredVehicle? get() = _vehicles.value.firstOrNull { it.id == vehicleId }

    private val _usable = MutableStateFlow<ChargeCalc.Usable?>(null)
    /** What the battery really holds, from the last readings; null before there are enough of them. */
    val usable: StateFlow<ChargeCalc.Usable?> = _usable.asStateFlow()
    private val _capacity = MutableStateFlow<Capacity?>(null)
    /** What the battery holds between 0 and 100 %, worked out from the charges; null before there are enough of them. */
    val capacity: StateFlow<Capacity?> = _capacity.asStateFlow()
    private val _health = MutableStateFlow<BatteryHealth?>(null)
    /** The last battery health (SOH) the car reported. */
    val health: StateFlow<BatteryHealth?> = _health.asStateFlow()

    /** Usable battery size: the value the user typed in, otherwise from the charges, from the last readings or, without them, the nominal size the car reports. */
    val capacityKwh: Double? get() = sizes().now

    private fun sizes(readingsFrom: Long = 0, chargesFrom: Long = 0) = BatterySizes(
        settings.value.batteryKwh.takeIf { it > 0 }, _capacity.value?.kwh?.takeIf { !demo }, _usable.value?.kwh?.takeIf { !demo }, _status.value?.energyCapacityKwh, readingsFrom, chargesFrom,
    )
    /** With the times from which each size counts, for trips that are worked out again. */
    private suspend fun datedSizes() = sizes(chargesSince(), kv("capacity_since:$vehicleId")?.toLongOrNull() ?: 0)

    /** What values of older app versions were calculated with. */
    val nominalKwh: Double? get() = settings.value.batteryKwh.takeIf { it > 0 } ?: _status.value?.energyCapacityKwh

    val demo: Boolean get() = settings.value.demo

    // ---------------- weather ----------------

    private val weatherClient = WeatherClient(app.plumen.api.Http.client)
    private val spotClient = app.plumen.domain.SpotClient(app.plumen.api.Http.client)

    /** AC (false) or DC (true) while the car charges and reports a mode; null otherwise. */
    private fun chargeKind(s: VehicleStatus): Boolean? = when {
        !s.charging -> null
        s.chargingMode.equals("Quick", true) -> true
        s.chargingMode.equals("Slow", true) -> false
        else -> null
    }

    /** The user switched a charge between AC and DC: a price the app chose follows the new kind. */
    suspend fun setChargeDc(shown: Charge, dc: Boolean): Charge = chargeLock.withLock {
        val c = db.charges().byId(shown.id) ?: shown
        val price = if (c.priceManual) c.pricePerKwh else appPrice(c.copy(dc = dc))
        val next = c.copy(dc = dc, pricePerKwh = price, priceParts = null, provisional = c.provisional && !dc)
        db.charges().update(next)
        next
    }

    /**
     * The user typed a price (€/kWh) for one charge; it is kept from now on. null (empty field)
     * hands the price back to the app: DC price or the home price of the session.
     */
    suspend fun setChargePrice(shown: Charge, perKwh: Double?): Charge = chargeLock.withLock {
        val c = db.charges().byId(shown.id) ?: shown
        val next = if (perKwh != null) c.copy(pricePerKwh = perKwh, priceManual = true, priceParts = null) else c.copy(
            priceManual = false,
            pricePerKwh = appPrice(c),
        )
        db.charges().update(next)
        if (perKwh != null && priceAsk.value?.about(next) == true) closePriceAsk()
        next
    }

    // ---------------- what a kWh costs at a fast charger ----------------

    private val _priceAsk = MutableStateFlow<PriceAsk?>(null)
    /** The last question about a price of this car, also when it is answered: it is asked once per charge. */
    val priceAsk: StateFlow<PriceAsk?> = _priceAsk.asStateFlow()

    private suspend fun loadPriceAsk() { _priceAsk.value = kv("raw:price_ask:$vehicleId")?.let { decode(PriceAsk.serializer(), it) } }

    private suspend fun savePriceAsk(a: PriceAsk) {
        _priceAsk.value = a
        putKv("raw:price_ask:$vehicleId", AppJson.encodeToString(PriceAsk.serializer(), a))
    }

    /** After each reading: a new question to show, or null. */
    suspend fun priceAskAfter(s: VehicleStatus): PriceAsk? {
        loadPriceAsk()
        val last = priceAsk.value
        val c = db.charges().running(vehicleId)
        if (c == null) {
            // Unplugged it still asks, until the next drive.
            if (last?.onPage == true && s.inUse) savePriceAsk(last.copy(left = true))
            return null
        }
        if (demo || !settings.value.askPrice || !PriceAsk.due(c, s.charging, s.moving, chargeAtHome(c), last)) return null
        return PriceAsk(c.startTs, PriceAsk.prices(db.charges().all(vehicleId), c.latitude, c.longitude, settings.value.dcPrice)).also { savePriceAsk(it) }
    }

    /** The charge a question from [startTs] is about; null when there is none any more. */
    suspend fun chargeOf(startTs: Long): Charge? = PriceAsk(startTs, emptyList()).let { a -> db.charges().all(vehicleId).lastOrNull { a.about(it) } }

    /** A tap on one of the prices. False when nothing was saved: the charge is gone, or has an own price already. */
    suspend fun answerPrice(startTs: Long, price: Double): Boolean {
        val c = chargeOf(startTs)
        val ok = c != null && !c.priceManual && PriceAsk.valid(price)
        if (ok) setChargePrice(c!!, price)
        putAwayPriceAsk(startTs)
        return ok
    }

    /** Closed or answered, in the app or in the notification: both are done. */
    suspend fun putAwayPriceAsk(startTs: Long) { if (priceAsk.value?.startTs == startTs) closePriceAsk() }

    private suspend fun closePriceAsk() {
        priceAsk.value?.takeIf { it.open }?.let { savePriceAsk(it.copy(open = false)) }
        Live.closePrice(ctx)
    }

    // ---------------- Home: home price and evcc only for charges at Home ----------------

    suspend fun home(): MyPlace? = MyPlaces.home(MyPlaces.decode(kv(MyPlaces.KEY)))

    /** Was this charge at Home (plug-in position)? null = Home not set or no position. */
    suspend fun chargeAtHome(c: Charge): Boolean? = MyPlaces.atHome(home(), c.latitude, c.longitude)

    /** The price the app chooses for a charge without an own price: DC, AC on the road, or at Home the wallbox's or the one of the time it charged. */
    suspend fun appPrice(c: Charge): Double? = when (MyPlaces.priceSource(c.dc, chargeAtHome(c))) {
        MyPlaces.Source.DC -> settings.value.dcPrice
        MyPlaces.Source.AC_ROAD -> settings.value.acPrice
        MyPlaces.Source.HOME -> c.meterPrice ?: ChargeCalc.average(homeParts(c, readings(c)))
    }

    /** The energy of a home charge by the price at which it went in. */
    private suspend fun homeParts(c: Charge, points: List<SocPoint>): List<ChargeCalc.Part> {
        val now = nowSec()
        val from = c.chargeStartTs ?: c.startTs
        val to = c.chargeEndTs ?: c.endTs ?: points.lastOrNull()?.ts ?: now
        return ChargeCalc.parts(points, from, to, c.kwh ?: 0.0, homePrice(from, to))
    }

    /** The home price at any time between [start] and [end]: what evcc announced for it, otherwise the tariff in the settings. */
    private suspend fun homePrice(start: Long, end: Long): (Long) -> Double {
        val st = settings.value
        if (st.evccOn) {
            val slots = evccSlots()
            val last = evccState().price
            if (slots.isNotEmpty() || last != null) return { ts -> ChargeCalc.slotPrice(slots, ts) ?: last ?: app.plumen.domain.Pricing.priceAt(st, ts) }
        }
        val spot = if (st.priceMode == app.plumen.data.PriceMode.DYNAMIC)
            runCatching { spotClient.prices(st.country, start, end) }.getOrDefault(emptyList()) else emptyList()
        return { ts -> app.plumen.domain.Pricing.priceAt(st, ts, spot) }
    }

    private suspend fun evccSlots(): List<app.plumen.domain.SpotSlot> = kv("evcc:prices").orEmpty().split(';').mapNotNull { e ->
        val p = e.split(',')
        app.plumen.domain.SpotSlot(p[0].toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null, p.getOrNull(2)?.toDoubleOrNull() ?: return@mapNotNull null)
    }

    /** The car's readings during [c]: from the log of the last days, otherwise the points of its curve. */
    private suspend fun readings(c: Charge): List<SocPoint> {
        val log = socLog(c.vehicleId)
        if (log.isNotEmpty() && log.first().ts <= c.startTs) ChargeCalc.readings(log, c).takeIf { it.size > 1 }?.let { return it }
        return chargeSamples(c).map { SocPoint(it.first, it.second) }
    }

    private var spotCache: List<app.plumen.domain.SpotSlot> = emptyList()

    // ---------------- evcc (home Wi-Fi only) ----------------

    /** Last evcc reading: price (€/kWh), when it was read, and whether the last try reached evcc. */
    @kotlinx.serialization.Serializable
    data class EvccState(val price: Double? = null, val at: Long = 0, val ok: Boolean = false, val tried: Long = 0, val error: String? = null)
    private val evccClient = app.plumen.evcc.EvccClient()
    private val _evcc = MutableStateFlow(EvccState())
    val evcc: StateFlow<EvccState> = _evcc.asStateFlow()
    fun normaliseEvcc(input: String) = evccClient.normalise(input)

    private suspend fun evccState(): EvccState {
        if (_evcc.value.at == 0L) kv("evcc")?.let { decode(EvccState.serializer(), it) }?.let { _evcc.value = it }
        return _evcc.value
    }

    /** evcc with a poll: when it did not answer, not again for [EVCC_PAUSE] unless the user asks. */
    private suspend fun pollEvcc(force: Boolean, now: Long) {
        val last = evccState()
        if (force || last.ok || now - last.tried !in 0 until EVCC_PAUSE) runCatching { refreshEvcc() }
    }

    /** Reads price and (if wanted) the finished home charges from evcc; keeps the last values when it is not reachable. */
    suspend fun refreshEvcc() {
        val st = settings.value
        if (!st.evccOn || st.evccUrl.isBlank()) return
        val now = nowSec()
        val cur = evccState()
        val next = try {
            val price = evccClient.price(st.evccUrl)
            runCatching { evccClient.prices(st.evccUrl) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { new ->
                putKv("evcc:prices", ChargeCalc.mergeSlots(evccSlots(), new, now).joinToString(";") { "${it.start},${it.end},${it.eurPerKwh}" })
            }
            if (st.evccImport) try { importEvcc(st.evccUrl) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
            cur.copy(price = price ?: cur.price, at = if (price != null) now else cur.at, ok = true, tried = now, error = null)
        } catch (e: Exception) {
            cur.copy(ok = false, tried = now, error = e.message)
        }
        _evcc.value = next
        putKv("evcc", AppJson.encodeToString(EvccState.serializer(), next))
    }

    /** Charges that ended before this time come from an older app version; they are never recalculated by the app itself. */
    private suspend fun chargesSince(): Long =
        (kv(CHARGES_SINCE)?.toLongOrNull() ?: (nowSec()).also { putKv(CHARGES_SINCE, it.toString()) }).also { _since.value = it }

    private val _since = MutableStateFlow(0L)

    private val _levelUse = MutableStateFlow(LevelUse.State())
    /** Whether new trips are worked out from the battery level, because the car reports too little energy for them. */
    val levelUse: StateFlow<LevelUse.State> = _levelUse.asStateFlow()

    /** How the energy of older trips compares with that of newer ones. With a size the user typed in, or none measured, all have the same. */
    val tripEnergy: Flow<app.plumen.domain.TripEnergy> = kotlinx.coroutines.flow.combine(_since, kotlinx.coroutines.flow.combine(_capacity, _usable) { c, u -> c?.kwh ?: u?.kwh }, settings.state, _status, _levelUse) { since, usable, st, s, level ->
        if (st.demo || st.batteryKwh > 0 || usable == null) app.plumen.domain.TripEnergy(st.batteryKwh.takeIf { it > 0 } ?: s?.energyCapacityKwh, 0, level.on)
        else app.plumen.domain.TripEnergy(usable, since, level.on)
    }

    /** [capacityKwh] and [fixedSize], as they change. */
    data class BatterySize(val kwh: Double?, val fixed: Boolean)
    val batterySize: Flow<BatterySize> = kotlinx.coroutines.flow.combine(settings.state, _capacity, _usable, _status, _levelUse) { _, _, _, _, _ -> BatterySize(capacityKwh, fixedSize) }

    /** The saved [trips] of the last year with everything that belongs to them, for what works without the pages of the app. */
    suspend fun evaluation(now: Long = nowSec(), trips: List<Trip>? = null) =
        app.plumen.domain.Evaluation(trips ?: db.trips().since(vehicleId, now - 366 * 86400L), tripEnergy.first(), capacityKwh, fixedSize)

    /** The range everywhere outside the vehicle page, with the same number as there: from the own consumption, without one what the car shows. */
    suspend fun rangeKm(s: VehicleStatus): Double? {
        if (s.powertrain == app.plumen.domain.Powertrain.COMBUSTION) return s.rangeTotalKm
        val now = nowSec()
        val own = try {
            evaluation(now).rangeKm(s.soc, s.outsideTemp, now)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        return own ?: s.rangeTotalKm
    }

    private suspend fun old(c: Charge): Boolean = app.plumen.domain.ChargeMatch.isOld(c, chargesSince())

    private val chargeLock = Mutex()

    /**
     * Home charges: energy, cost and time on the cable from evcc, which measures them. Also for a
     * charge the app still has as plugged in, as soon as evcc has finished its session. Sessions the
     * app saw no charge for are added.
     */
    private suspend fun importEvcc(base: String) {
        val now = nowSec()
        val from = now - 60L * 86400
        val all = evccClient.sessions(base).filter { it.end > from }
        chargeLock.withLock {
            val dao = db.charges()
            // Fast charging and charges away from Home never come from evcc.
            val charges = dao.since(vehicleId, from).filter { it.dc != true && chargeAtHome(it) != false }
            val own = ChargeCalc.ofThisCar(all, charges, now)
            val claimed = ChargeCalc.claim(own, charges, now)
            val price = homePrice(from, now)
            val since = chargesSince()
            val s = _status.value
            db.withTransaction {
                for (c in charges) {
                    if (old(c)) continue
                    val mine = claimed[c.id]
                    if (mine == null) {
                        // evcc was asked long after the charge and does not know it.
                        if (ChargeCalc.onlyEvcc(c)) absorb(c, charges)
                        else if (c.provisional && c.endTs != null && now - c.endTs > 3600) dao.update(c.copy(provisional = false))
                        continue
                    }
                    // The car went on charging after evcc closed the session: another one follows.
                    if (c.running && s?.charging == true && (s.updatedAt ?: now) > mine.maxOf { it.end } + 300) continue
                    val next = ChargeCalc.withSessions(c, mine, price)
                    if (next == c) continue
                    if (c.batteryKwh != null && next.batteryKwh == null) AppLog.add(LogEvent.CHARGE_ENERGY, app.plumen.ui.Fmt.kwh(c.batteryKwh), app.plumen.ui.Fmt.kwh(next.meterKwh))
                    dao.update(next)
                    moveSamples(c, next)
                }
                // Not at once: the app may only notice the charge with its next look at the car.
                val taken = claimed.values.flatten().toSet()
                val home = home()
                own.filter { it !in taken && it.start >= since && it.end < now - 3600 && it.kwh >= 0.05 }
                    .forEach { dao.insert(ChargeCalc.fromSession(it, vehicleId, home, price)) }
            }
        }
    }

    /** What matching the home charges of older app versions with evcc would change. Reads only; throws when evcc cannot be reached. */
    suspend fun matchPlan(): app.plumen.domain.ChargeMatch.Plan {
        val vid = vehicleId
        val sessions = evccClient.sessions(settings.value.evccUrl)
        val now = nowSec()
        val charges = db.charges().all(vid)
        val from = listOfNotNull(charges.minOfOrNull { it.startTs }, db.trips().all(vid).firstOrNull()?.startTs).minOrNull() ?: now
        val home = home()
        val price = homePrice(from, now)
        return app.plumen.domain.ChargeMatch.plan(
            charges, sessions, from, chargesSince(), now,
            atHome = { MyPlaces.atHome(home, it.latitude, it.longitude) }, new = { ChargeCalc.fromSession(it, vid, home, price) }, priceAt = price,
        )
    }

    /** Charges of the last 14 days that began before their first reading: as they are, and completed. Reads only. */
    suspend fun completePlan(): List<Pair<Charge, Charge>> = withContext(Dispatchers.Default) {
        val now = nowSec()
        val log = SocLog.decode(kv("${SocLog.KEY}:$vehicleId")).sortedBy { it.ts }
        if (demo || log.isEmpty()) return@withContext emptyList()
        db.charges().since(vehicleId, now - SocLog.KEEP_SEC).mapNotNull { c ->
            // The time on the cable may have been moved to the end of the trip before.
            val first = chargeSamples(c).firstOrNull()?.first ?: c.startTs
            val (next, points) = ChargeCalc.completed(c, first, log, tripFactor(), capacityKwh) ?: return@mapNotNull null
            val home = !c.priceManual && MyPlaces.priceSource(c.dc, chargeAtHome(c)) == MyPlaces.Source.HOME
            val parts = if (home) homeParts(next, points) else emptyList()
            c to if (parts.isEmpty()) next else next.copy(pricePerKwh = ChargeCalc.average(parts) ?: c.pricePerKwh, priceParts = ChargeCalc.encode(parts))
        }.sortedByDescending { it.first.startTs }
    }

    /**
     * Saves the chosen [changes] of the preview (the charge as it was, null for a new one, and as it
     * shall be), all or nothing. Returns false without changing anything when one of them is no
     * longer what the preview showed.
     */
    suspend fun applyMatch(changes: List<Pair<Charge?, Charge>>): Boolean = chargeLock.withLock {
        val now = nowSec()
        db.withTransaction {
            val saved = db.charges().all(vehicleId).filter { it.kind == "charge" }
            val valid = changes.all { (before, after) ->
                if (before != null) before in saved
                else after.vehicleId == vehicleId && saved.none { app.plumen.domain.ChargeMatch.overlaps(it, after.startTs, after.endTs ?: now, now) }
            }
            if (!valid) return@withTransaction false
            changes.forEach { (before, after) ->
                if (before == null) db.charges().insert(after) else { db.charges().update(after); moveSamples(before, after) }
            }
            true
        }
    }

    /** A row added from evcc alone whose session now belongs to a charge the app saw: one plug-in stays one charge. */
    private suspend fun absorb(c: Charge, charges: List<Charge>) {
        val by = charges.firstOrNull { !ChargeCalc.onlyEvcc(it) && it.startTs < (c.endTs ?: return) && (it.endTs ?: Long.MAX_VALUE) > c.startTs } ?: return
        if (c.priceManual) { if (by.priceManual || old(by)) return; db.charges().byId(by.id)?.let { db.charges().update(it.copy(pricePerKwh = c.pricePerKwh, priceManual = true, priceParts = null)) } }
        db.charges().deleteById(c.id)
    }

    /** The points of the charge curve are stored under the start time. */
    private suspend fun moveSamples(old: Charge, new: Charge) {
        if (old.startTs == new.startTs) return
        kv("samples:${old.vehicleId}:${old.startTs}")?.takeIf { it.isNotEmpty() }?.let { putKv("samples:${new.vehicleId}:${new.startTs}", it) }
        db.kv().delete("samples:${old.vehicleId}:${old.startTs}")
        kv("charging:${old.vehicleId}:${old.startTs}")?.takeIf { it.isNotEmpty() }?.let { putKv("charging:${new.vehicleId}:${new.startTs}", it) }
        db.kv().delete("charging:${old.vehicleId}:${old.startTs}")
    }

    /** Once trips are known, the time on the cable is fitted between them (see [ChargeCalc.fit]). */
    private suspend fun fitCharges(now: Long = nowSec()) = chargeLock.withLock {
        val charges = db.charges().since(vehicleId, now - 8 * 86400).filter { it.source != null && !ChargeCalc.onlyEvcc(it) }
        if (charges.isEmpty()) return@withLock
        val trips = db.trips().since(vehicleId, charges.minOf { it.startTs } - 2 * 86400)
        val log = socLog()
        val changed = charges.mapNotNull { c -> ChargeCalc.fit(c, trips, log).takeIf { it != c }?.let { c to it } }
        // In one go, so that everything that shows the charges is worked out again only once.
        if (changed.isNotEmpty()) db.withTransaction { changed.forEach { (c, next) -> db.charges().update(next); moveSamples(c, next) } }
    }

    /** Price per kWh at [ts] (default now); spot prices are cached for the dynamic mode. */
    suspend fun priceNow(ts: Long = nowSec()): Double {
        val st = settings.value
        if (st.evccOn) evccState().price?.let { return it } // the last price from evcc (also on the road)
        if (st.priceMode == app.plumen.data.PriceMode.DYNAMIC && spotCache.none { ts >= it.start && ts < it.end })
            runCatching { spotClient.prices(st.country, ts - 3600, ts + 86400) }.onSuccess { if (it.isNotEmpty()) spotCache = it }
        return app.plumen.domain.Pricing.priceAt(st, ts, spotCache)
    }
    private val _climateQuiet = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Climate programs of this car the user wants to keep on, see [app.plumen.domain.ClimateHint]. */
    val climateQuiet: StateFlow<Map<String, Long>> = _climateQuiet.asStateFlow()

    private suspend fun loadClimateQuiet() { _climateQuiet.value = app.plumen.domain.ClimateHint.decodeQuiet(kv("climate_quiet:$vehicleId")) }

    suspend fun keepClimateOn(key: String) {
        val now = nowSec()
        putKv("climate_quiet:$vehicleId", app.plumen.domain.ClimateHint.encodeQuiet(_climateQuiet.value + (key to now + app.plumen.domain.ClimateHint.QUIET_SEC), now))
        loadClimateQuiet()
    }

    private val _weather = MutableStateFlow<WeatherNow?>(null)
    val weather: StateFlow<WeatherNow?> = _weather.asStateFlow()

    /** Current weather in the chosen town (never the vehicle's position); at most every 15 min unless [force]. */
    suspend fun refreshWeather(force: Boolean = false) {
        val st = settings.value
        if (!st.weatherOn || st.weatherPlace.isEmpty()) { _weather.value = null; return }
        val lat = st.weatherLat
        val lon = st.weatherLon
        val now = nowSec()
        val cur = _weather.value
        if (!force && cur != null && now - cur.fetchedAt < 900) return
        runCatching { weatherClient.current(lat, lon) }.onSuccess {
            _weather.value = it
            putKv("weather", AppJson.encodeToString(WeatherNow.serializer(), it))
        }
    }

    /** The weather at the phone, and apart from [weather]: the frost warning and the climate hint are about the car. Never stored. */
    data class Here(val weather: WeatherNow?, val failed: Boolean)

    private val _here = MutableStateFlow(Here(null, false))
    val weatherHere: StateFlow<Here> = _here.asStateFlow()
    /** The name of the town for it. */
    val hereTown = app.plumen.weather.HereTown({ lat, lon -> app.plumen.ui.Places.savedTown(ctx, lat, lon) }, app.plumen.ui.Places::askTown)

    /** Only called while the vehicle page is open. Without a place or an answer the page shows the chosen town. */
    suspend fun refreshHere() = kotlinx.coroutines.coroutineScope {
        val st = settings.value
        if (!st.weatherOn || !st.weatherHere) { _here.value = Here(null, false); hereTown.clear(); return@coroutineScope }
        val now = nowSec()
        val old = _here.value.weather
        val at = app.plumen.weather.PhonePlace.find(ctx) ?: run { _here.value = Here(null, true); return@coroutineScope }
        // Beside the weather, which holds longer and does not wait for the name.
        launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { hereTown.update(at.first, at.second, mayAsk = st.termsAccepted >= app.plumen.ui.screens.TERMS_VERSION) }
        if (old != null && old.holdsAt(at.first, at.second, now)) return@coroutineScope
        val new = runCatching { weatherClient.current(at.first, at.second) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            ?: old?.takeIf { now - it.fetchedAt < WeatherNow.OLD_SEC }
        _here.value = Here(new, new == null)
    }

    suspend fun searchPlaces(query: String, language: String) = weatherClient.search(query, language)

    private val _loaded = MutableStateFlow(false)
    /** What is stored on the phone has been read. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    suspend fun load() {
        if (demo) { applyDemo(); updateCapacity(); updateLevelUse(); loadClimateQuiet(); _loginState.value = auth.state; return }
        _carLookup.value = CarLookup.decode(kv(CarLookup.KEY))
        kv("vehicles")?.let { _vehicles.value = decode(ListSerializer(StoredVehicle.serializer()), it).orEmpty() }
        kv("status:$vehicleId")?.let { _status.value = decode(VehicleStatus.serializer(), it) }
        kv("maintenance:$vehicleId")?.let { _maintenance.value = decode(Maintenance.serializer(), it) }
        // Older versions kept only the last answer of each kind here.
        listOf("raw:status:", "raw:maintenance:", "raw:alerts:").forEach { k -> db.kv().startingWith(k).forEach { db.kv().delete(it.key) } }
        db.kv().startingWith(DriveCheck.KEY).forEach { putKv(it.key, DriveCheck.recent(it.value, nowSec())) }
        retireDepartures()
        loadMissing(); loadAlertsUnread(); loadHold(); loadPriceAsk(); loadFault(); loadUsable(); updateCapacity(); runCatching { updateLevelUse() }; loadHealth(); loadNoLevel(); loadClimateQuiet(); chargesSince()
        _loginState.value = auth.state
        kv("weather")?.let { _weather.value = decode(WeatherNow.serializer(), it) }
        _loaded.value = true
    }

    // ---------------- login ----------------

    suspend fun connect(codeOrUrl: String) {
        signIn(codeOrUrl)
        loadCar()
        firstTrips()
    }

    /** The trips of the last weeks, right after the sign-in. Not at the same time as a poll, or both could add the same trip. */
    suspend fun firstTrips(): ImportResult? = lock.withLock { importTrips(days = 40) }

    suspend fun signIn(codeOrUrl: String) {
        try { auth.exchangeCode(codeOrUrl) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            AppLog.add(LogEvent.SIGN_IN_FAILED, AppLog.kind(e))
            throw e
        }
        AppLog.add(LogEvent.SIGNED_IN)
        putKv(CarLookup.KEY, ""); _carLookup.value = null // of the account before
        db.kv().startingWith("${NotFound.KEY}:").forEach { db.kv().delete(it.key) }
        _loginState.value = auth.state
    }

    /** After the sign-in: the cars of the account, then the first look at the chosen one. Without [trips] the caller fetches them. */
    suspend fun loadCar(trips: Boolean = true) {
        val cars = try { refreshVehicles() } catch (e: AuthExpiredException) { AppLog.add(LogEvent.SIGN_IN_EXPIRED); throw e }
        if (cars.isEmpty() && vehicleId.isEmpty()) return
        refresh(force = true, why = LogText.CONNECTED, withTrips = trips)
    }

    fun disconnect() {
        auth.signOut()
        remote.reset()
        store.clear(SecureStore.CUSTOMER_ID)
        _loginState.value = auth.state
    }

    private val _carLookup = MutableStateFlow<CarLookup?>(null)
    /** How the last question for the cars of the account went; null when none is known of. */
    val carLookup: StateFlow<CarLookup?> = _carLookup.asStateFlow()

    private suspend fun keepLookup(found: Int?, error: String? = null) {
        val l = CarLookup(nowSec(), found, error)
        putKv(CarLookup.KEY, l.encode()); _carLookup.value = l
    }

    /** [before] sees the new list first; when it throws, the known vehicles stay as they are. */
    suspend fun refreshVehicles(before: suspend (List<StoredVehicle>) -> Unit = {}): List<StoredVehicle> {
        var raw: JsonElement? = null
        val answer = try { api.vehicles { raw = it } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: AuthExpiredException) { throw e } catch (e: Exception) {
            keepLookup(null, (e as? app.plumen.api.ApiException)?.short ?: e.javaClass.simpleName)
            AppLog.add(LogEvent.CARS_FAILED, AppLog.kind(e))
            throw e
        }
        keepLookup(answer.size)
        if (answer.isEmpty()) AppLog.add(LogEvent.NO_CAR) else AppLog.add(LogEvent.CARS_READ, answer.size.toString())
        val list = answer.map { v ->
            // An answer without pictures does not take away the known ones.
            StoredVehicle(v.id, v.vin, v.label, v.pictures.ifEmpty { _vehicles.value.firstOrNull { it.id == v.id }?.pictures.orEmpty() })
        }
        before(list)
        if (list.isNotEmpty()) {
            _vehicles.value = list
            putKv("vehicles", AppJson.encodeToString(ListSerializer(StoredVehicle.serializer()), list))
            if (list.none { it.id == vehicleId }) select(list.first().id)
        }
        // For the problem report: whether the cloud offers alerts for this car at all.
        raw?.obj("_embedded").arr("vehicles")?.firstOrNull { it.str("id") == vehicleId }?.let {
            putKv("alerts_link:$vehicleId", if (it.obj("_links").obj("alerts") != null) "yes" else "no")
        }
        raw?.let { if (vehicleId.isNotEmpty()) keepRaw(RawKind.VEHICLES, vehicleId, it, nowSec()) }
        return list
    }

    /** Waits for a running fetch: what it still writes belongs to the car before. */
    suspend fun selectVehicle(id: String) = lock.withLock { select(id) }

    private suspend fun select(id: String) {
        settings.update { it.copy(selectedVehicleId = id) }
        _status.value = kv("status:$id")?.let { decode(VehicleStatus.serializer(), it) }
        loadMissing(); loadAlertsUnread(); loadHold(); loadPriceAsk(); loadUsable(); updateCapacity(); runCatching { updateLevelUse() }; loadHealth(); loadNoLevel(); loadClimateQuiet()
        _maintenance.value = kv("maintenance:$id")?.let { decode(Maintenance.serializer(), it) }
    }

    // ---------------- polling ----------------

    /** Fetches the status and everything that is due. Returns the new status, or null when not connected. [why] is for the app log. [statusOnly]: nothing else is asked for, while the app waits for the car after a command. */
    suspend fun refresh(force: Boolean = false, why: LogText = LogText.BACKGROUND, withTrips: Boolean = true, statusOnly: Boolean = false): VehicleStatus? = lock.withLock {
        if (demo) return@withLock _status.value?.copy(fetchedAt = nowSec(), updatedAt = nowSec() - 180)?.also { _status.value = it }
        if (auth.state != LoginState.OK) return@withLock null
        val now = nowSec()
        // No car known, because the account had none or the question for it failed: ask again, then go on as usual.
        if (vehicleId.isEmpty() && !CarLookup.due(CarLookup.decode(kv(CarLookup.KEY)), now, asked = force || why == LogText.IMPORT)) return@withLock null
        AppLog.add(LogEvent.FETCH_START, why.arg)
        try {
            if (vehicle == null) refreshVehicles()
            if (vehicleId.isEmpty()) {
                _lastError.value = null
                return@withLock null
            }
            val raw = api.status(vehicleId)
            val s = settings.value
            val prev = _status.value
            val read = StatusParser.parse(raw, now, s.kwhCorrection, s.batteryKwh.takeIf { it > 0 }, prev)
            val new = runCatching { withReadings(read, raw, now) }.getOrDefault(read).copy(cableDoubt = learnCable(read, raw).doubt)
            val changed = keepRaw(RawKind.STATUS, vehicleId, raw, now)
            putKv("status:$vehicleId", AppJson.encodeToString(VehicleStatus.serializer(), new))
            suspend fun lastEnd() = db.trips().since(vehicleId, now - 7 * 86400).filter { it.source != app.plumen.domain.TripFile.SOURCE }.mapNotNull { it.endOdo }.maxOrNull()
            // Before the status is shown: the car display reads both together.
            runCatching {
                val run = liveTrip()
                LiveTrip.next(run, prev, new, if (new.inUse && run?.running(now) != true) lastEnd() else null, s.mergePauseMinutes)?.takeIf { it != run }
                    ?.let { putKv(LiveTrip.KEY + vehicleId, AppJson.encodeToString(LiveTrip.serializer(), it)) }
            }
            _status.value = new
            lastRead = vehicleId to now
            logStatus(new, raw, changed)
            logPrograms(prev, new)
            // On the road, just off it, or with P.Lumen open in the car: how often the car reports there.
            if (new.inUse || prev?.inUse == true || why == LogText.CAR) "${DriveCheck.KEY}:$vehicleId".let { putKv(it, DriveCheck.add(kv(it), prev, new)) }
            putKv("programs_missing:$vehicleId", if (StatusParser.hasPrograms(raw)) "" else "1")
            if (new.energyCapacityKwh != null) putKv("kwh_corrected:$vehicleId", new.kwhCorrected.toString())
            _lastError.value = null
            runCatching { recordSoc(new, raw, now) }
            runCatching { noteLevel(new, now) }
            runCatching { recordHealth(new) }
            // Both with the same opinion about the cable: a doubt that begins or ends is no change of the cable.
            val before = prev?.copy(cableDoubt = new.cableDoubt)
            // The home price before the charge is worked out; after the status is shown, as evcc cannot be reached away from home.
            if (!statusOnly) pollEvcc(force, now)
            trackCharging(before, new, now)
            updateCapacity()
            runCatching { updateLevelUse() }
            if (prev?.inUse == true && !new.inUse) putKv("park_at:$vehicleId", now.toString())
            if (!statusOnly) runCatching { rightsIfStale() }
            runCatching { followStops(new, now) }
            runCatching { keepAltitude(new) }
            Live.after(ctx, this, before, new, now)
            if (statusOnly) { logDone(null); return@withLock new }
            if (force || now - (kv("maint_at:$vehicleId")?.toLongOrNull() ?: 0) > 6 * 3600) part(LogText.MAINTENANCE) { refreshMaintenance(now) }
            if (force || now - (kv("alerts_at:$vehicleId")?.toLongOrNull() ?: 0) > 600) if (alertsDue(now)) { part(LogText.ALERTS) { refreshAlerts(now) }; loadAlertsUnread() }
            val parkAt = kv("park_at:$vehicleId")?.toLongOrNull() ?: 0
            val lastImport = kv("import_at:$vehicleId")?.toLongOrNull() ?: 0
            var trips: ImportResult? = null
            // Right after parking, then again until the history has caught up with the mileage.
            // Only a car whose history never had a trip can wait: with others one could be missed.
            val wait = !due(LogText.TRIPS) && db.trips().all(vehicleId).none { it.source == "cloud" }
            if (withTrips && !wait && (parkAt > lastImport || TripImporter.importDue(now, lastImport,
                    kv("import_recheck:$vehicleId")?.toLongOrNull(), new.odometerKm, new.odometerAt, lastEnd()))) runCatching { trips = importTrips() }
            runCatching { estimateTrips(now) }
            runCatching { proveTrips(now) }
            runCatching { fillTemperatures(now) }
            runCatching { fitCharges(now) }
            // The trip to this place may only have come now.
            if (trips != null) runCatching { keepAltitude(new) }
            runCatching { markCommutes() }
            logDone(trips)
            new
        } catch (e: AuthExpiredException) {
            markSync(false)
            _loginState.value = LoginState.EXPIRED
            AppLog.add(LogEvent.SIGN_IN_EXPIRED)
            if (settings.value.notifyAlerts) Notifier.show(ctx, Notifier.CH_ALERTS, 10, ctx.getString(R.string.notif_reconnect_title), ctx.getString(R.string.notif_reconnect_text))
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            markSync(false)
            _lastError.value = e.message; lastFailure = e
            if (!statusOnly) pollEvcc(force, now)
            AppLog.add(if ((e as? app.plumen.api.ApiException)?.code == 429) LogEvent.LIMITED else LogEvent.FETCH_FAILED, AppLog.reason(e))
            null
        }
    }

    // ---------------- charging stops of the planned route ----------------

    private val stopsLock = Mutex()
    private val _stopsDone = MutableStateFlow<StopsDone?>(null)
    /** The charging stops behind the user; null until [stopsDone] has read it, or without any. */
    val stopsDoneNow: StateFlow<StopsDone?> = _stopsDone

    suspend fun stopsDone(): StopsDone? = _stopsDone.value ?: kv(StopsDone.KEY)?.let { decode(StopsDone.serializer(), it) }?.also { _stopsDone.compareAndSet(null, it) }

    /** Changes what is done of the route planned [at]. */
    suspend fun changeStops(at: Long, change: (StopsDone) -> StopsDone) = stopsLock.withLock {
        val old = stopsDone()?.takeIf { it.at == at } ?: StopsDone(at)
        val next = change(old)
        if (next != old) { _stopsDone.value = next; putKv(StopsDone.KEY, AppJson.encodeToString(StopsDone.serializer(), next)) }
    }

    private suspend fun followStops(s: VehicleStatus, now: Long) {
        val plan = withContext(Dispatchers.IO) { app.plumen.ui.screens.RouteStore(ctx).load(vehicleId, now) }?.planned ?: return
        // Also one that ran while the route was planned.
        val charges = db.charges().since(vehicleId, plan.at - 2 * 86400)
        val driven = app.plumen.car.AutoRoute.driven(plan, s.latitude, s.longitude).takeIf { (s.positionAt ?: 0) > plan.at }
        changeStops(plan.at) {
            it.follow(plan.places(), charges, s.odometerKm, driven)
                .charged(plan.places(), charges, plan.input.startSoc, plan.input.startOdo, plan.plan.road.km) { lat, lon -> app.plumen.car.AutoRoute.driven(plan, lat, lon) }
                .standing(plan.input.startOdo, s.odometerKm, s.soc).charging(plan.places(), s.soc, now)
        }
    }

    /** Whether this car can be believed about its cable; null before the first reading. */
    suspend fun cableTrust(): CableTrust? = kv(CableTrust.KEY + vehicleId)?.let { decode(CableTrust.serializer(), it) }

    /** Goes on learning with the reading [s]. The first time with what the car said in the last days. */
    private suspend fun learnCable(s: VehicleStatus, raw: JsonElement): CableTrust {
        val old = cableTrust()
        val home = if (settings.value.evccOn) home() else null
        // At home, evcc may wait for the sun or a cheap hour with the cable in; without a place that is unknown.
        fun waits(r: VehicleStatus) = CableTrust.mayWait(r, settings.value.chargeLimit) ||
            settings.value.evccOn && MyPlaces.atHome(home, r.latitude, r.longitude) != false
        val held = limitHold.value != null || (watch()?.lastStopTry ?: 0) > 0
        val before = old ?: withContext(Dispatchers.IO) {
            runCatching {
                rawStore.read(RawKind.STATUS, vehicleId, s.fetchedAt).fold(CableTrust()) { t, a ->
                    val j = a.json ?: return@fold t
                    val r = StatusParser.parse(j, a.at, settings.value.kwhCorrection, null)
                    t.next(r, StatusParser.cable(j), held || waits(r))
                }
            }.getOrDefault(CableTrust())
        }
        val next = before.next(s, StatusParser.cable(raw), held || waits(s))
        if (next != old) putKv(CableTrust.KEY + vehicleId, AppJson.encodeToString(CableTrust.serializer(), next))
        return next
    }

    /** The drive under way or the last one, see [LiveTrip]. */
    suspend fun liveTrip(): LiveTrip? = kv(LiveTrip.KEY + vehicleId)?.let { runCatching { AppJson.decodeFromString(LiveTrip.serializer(), it) }.getOrNull() }

    /** One of the smaller requests; the rest of the fetch goes on without it. */
    private suspend fun part(what: LogText, block: suspend () -> Unit) {
        val key = "part_failed:${what.name}:$vehicleId"
        // When alerts are asked for again is up to [alertsDue].
        if (what != LogText.ALERTS && !due(what)) return
        try {
            block()
            if (!kv(key).isNullOrEmpty()) putKv(key, "")
            found(what)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            if (keepNotFound(what, e)) AppLog.add(LogEvent.PART_FAILED, what.arg, AppLog.reason(e))
            // For the problem report; only the kind of error, its text could name the car.
            putKv(key, (e as? app.plumen.api.ApiException)?.short ?: e.javaClass.simpleName)
        }
    }

    // What the cloud does not have for this car (404) is not asked for with every fetch, see [NotFound].
    private fun notFoundKey(what: LogText) = "${NotFound.KEY}:${what.name}:$vehicleId"
    private suspend fun due(what: LogText) = NotFound.due(NotFound.decode(kv(notFoundKey(what))), nowSec())
    private suspend fun found(what: LogText) { if (!kv(notFoundKey(what)).isNullOrEmpty()) putKv(notFoundKey(what), "") }
    /** True when the failure [e] is to be logged. */
    private suspend fun keepNotFound(what: LogText, e: Exception): Boolean {
        val api = (e as? app.plumen.api.ApiException)?.takeIf { it.code == 404 } ?: return true
        val (next, log) = NotFound.after(NotFound.decode(kv(notFoundKey(what))), api.short, nowSec())
        putKv(notFoundKey(what), next.encode())
        return log
    }

    /** To find out who switched climate programs on or off. Only how many, never when they start. */
    private suspend fun logPrograms(before: VehicleStatus?, now: VehicleStatus) {
        val old = StatusParser.activePrograms(before?.programsJson ?: return)
        val new = StatusParser.activePrograms(now.programsJson)
        if (old == new) return
        val last = kv("climate_command:$vehicleId")?.split(';')?.takeIf { it.size == 2 }
            ?.let { (at, cmd) -> "${LogText.LAST_COMMAND.arg}: @command:$cmd, ${app.plumen.ui.Fmt.dateTime(at.toLongOrNull())}" }
        AppLog.add(LogEvent.PROGRAMS_CHANGED, old.toString(), new.toString(), last)
    }

    private fun logStatus(s: VehicleStatus, raw: JsonElement, changed: Boolean) {
        val range = s.rangeTotalKm
        AppLog.add(LogEvent.STATUS_READ,
            listOfNotNull(s.soc?.let { "${it.toInt()} %" } ?: s.fuelLevel?.let { "fuel ${it.toInt()} %" }, range?.let { "${it.toInt()} km" }).joinToString(", ").ifEmpty { "–" },
            if (s.latitude != null && s.longitude != null) "%.4f, %.4f".format(java.util.Locale.ROOT, s.latitude, s.longitude) else null)
        // Implausible values of the battery health are not shown (see StatusParser.health).
        val health = StatusParser.batteryLoad(raw)?.healthPct
        if (changed && health != null && health !in BatteryHealth.VALID) AppLog.add(LogEvent.HEALTH_DROPPED, "${health.toInt()} %", s.soh?.let { "→ ${it.toInt()} %" })
    }

    private fun logDone(r: ImportResult?) {
        if (r == null) AppLog.add(LogEvent.FETCH_DONE)
        else AppLog.add(LogEvent.FETCH_DONE_TRIPS, r.seen.toString(), r.added.toString(), (r.filled + r.extended + r.timesFixed).toString())
    }

    private suspend fun loadUsable() {
        val p = kv("usable:$vehicleId").orEmpty().split(';').mapNotNull { it.toDoubleOrNull() }
        _usable.value = if (p.size == 4) ChargeCalc.Usable(p[0], p[1].toLong(), p[2], p[3]) else null
    }

    /** Remembers for the 7-day view whether reading from the cloud worked today. */
    private suspend fun markSync(ok: Boolean) {
        val key = "raw:sync:$vehicleId"
        runCatching { putKv(key, app.plumen.domain.SyncDays.mark(kv(key), Stats.date(nowSec()), ok)) }
    }

    /** The battery levels the app calculates with, oldest first. */
    private suspend fun socLog(id: String = vehicleId, now: Long = nowSec()): List<SocPoint> =
        SocLog.recent(SocLog.decode(kv("${SocLog.KEY}:$id")), now)

    /** Keeps the last battery health the car reported; an answer without one changes nothing. */
    private suspend fun recordHealth(s: VehicleStatus) {
        val new = BatteryHealth(s.soh ?: return, s.updatedAt ?: s.fetchedAt ?: return, s.sohByResistance)
        val h = BatteryHealth.decode(kv("health:$vehicleId"))?.then(new) ?: new
        _health.value = h
        putKv("health:$vehicleId", h.encode())
    }

    /** The kept battery health. Once, it is looked for in what was stored before the app kept it. */
    private suspend fun loadHealth() {
        val id = vehicleId
        loadCarYears()
        if (id.isEmpty()) { _health.value = null; return }
        val saved = kv("health:$id")
        _health.value = if (saved != null) BatteryHealth.decode(saved) else {
            val found = withContext(Dispatchers.IO) {
                BatteryHealth.last(
                    SocLog.decode(kv("${SocLog.KEY}:$id")),
                    runCatching { rawStore.read(RawKind.STATUS, id, nowSec()) }.getOrDefault(emptyList()),
                )
            }
            putKv("health:$id", found?.encode().orEmpty())
            found
        }
    }

    private val _carYears = MutableStateFlow<Int?>(null)
    /** The age of the car in years as the person said, for comparing the battery health; null when not asked yet. */
    val carYears: StateFlow<Int?> = _carYears.asStateFlow()

    suspend fun setCarYears(years: Int) {
        val now = nowSec()
        putKv("car_new_at:$vehicleId", HealthForAge.newAt(years, now).toString())
        _carYears.value = years
    }

    private suspend fun loadCarYears() {
        _carYears.value = kv("car_new_at:$vehicleId")?.toLongOrNull()?.let { HealthForAge.years(it, nowSec()) }
    }

    private fun socPoint(s: VehicleStatus, raw: JsonElement): SocPoint? = s.updatedAt?.let { ts ->
        SocPoint(ts, s.soc ?: return null, s.charging, s.preconditioning, SocLog.mileageAt(ts, s.odometerKm, s.odometerAt), StatusParser.batteryLoad(raw), s.outsideTemp, s.remainingChargeSec.takeIf { s.charging })
    }

    /** [read] with what the readings before it tell: values that cannot be true are left out ([app.plumen.domain.ReadingCheck]), a level that cannot is held back once ([LevelDoubt]), and what the charging time counts to ([app.plumen.domain.ChargeTimes]). */
    private suspend fun withReadings(read: VehicleStatus, raw: JsonElement, now: Long): VehicleStatus {
        val prev = _status.value
        val clean = app.plumen.domain.ReadingCheck.clean(read, prev, app.plumen.domain.ReadingCheck.odo(kv("${app.plumen.domain.ReadingCheck.ODO}:$vehicleId")))
        clean.odo?.let { putKv("${app.plumen.domain.ReadingCheck.ODO}:$vehicleId", it.encode()) }
        val s = withLevel(clean.status, raw, now)
        // The same report read again counts once.
        val held = clean.held + setOfNotNull(app.plumen.domain.ReadingCheck.What.LEVEL.takeIf { s.levelHeld })
        if (held.isNotEmpty() && (prev == null || read.reportedAt != prev.reportedAt || read.updatedAt != prev.updatedAt)) "${app.plumen.domain.ReadingCheck.COUNTS}:$vehicleId".let { putKv(it, app.plumen.domain.ReadingCheck.count(kv(it), held)) }
        return s
    }

    private suspend fun withLevel(read: VehicleStatus, raw: JsonElement, now: Long): VehicleStatus {
        val p = socPoint(read, raw) ?: return read
        val log = SocLog.decode(kv("${SocLog.KEY}:$vehicleId"))
        val key = "${LevelDoubt.KEY}:$vehicleId"
        val held = LevelDoubt.decode(kv(key))
        LevelDoubt.of(log.maxByOrNull { it.ts }, p, held)?.let { d ->
            if (d != held) putKv(key, d.encode())
            return app.plumen.domain.ChargeTimes.with(read.copy(soc = d.kept, levelHeld = true), log)
        }
        return app.plumen.domain.ChargeTimes.with(read, SocLog.add(log, p, now))
    }

    private val _noLevel = MutableStateFlow<app.plumen.domain.NoLevel?>(null)
    /** How long this car has sent no battery level; null when it is not known, and for cars without a drive battery. */
    val noLevel: StateFlow<app.plumen.domain.NoLevel?> = _noLevel.asStateFlow()

    private suspend fun noteLevel(s: VehicleStatus, now: Long) {
        if (s.powertrain == app.plumen.domain.Powertrain.COMBUSTION) { _noLevel.value = null; return }
        val last = app.plumen.domain.NoLevel.decode(kv("${app.plumen.domain.NoLevel.KEY}:$vehicleId"))
        keepNoLevel(app.plumen.domain.NoLevel.after(last, s.soc != null, known = last == null && socLog(now = now).isNotEmpty(), now))
    }

    private suspend fun keepNoLevel(n: app.plumen.domain.NoLevel) {
        _noLevel.value = n
        putKv("${app.plumen.domain.NoLevel.KEY}:$vehicleId", n.encode())
    }

    private suspend fun loadNoLevel() {
        _noLevel.value = if (_status.value?.powertrain == app.plumen.domain.Powertrain.COMBUSTION) null else app.plumen.domain.NoLevel.decode(kv("${app.plumen.domain.NoLevel.KEY}:$vehicleId"))
    }

    /** The card about the missing level was closed, or asked for again. */
    suspend fun showNoLevel(show: Boolean) { _noLevel.value?.let { keepNoLevel(it.copy(closed = !show)) } }

    /** Adds [p] to the readings of 12 months, see [Readings]; the very first time also what [log] still has. */
    private suspend fun keepReading(p: SocPoint, log: List<SocPoint>, now: Long) {
        val begun = "${Readings.BEGUN}:$vehicleId"
        val new = if (kv(begun) == null) log else listOf(p)
        new.groupBy { Readings.key(it.ts, vehicleId) }.forEach { (key, points) ->
            val before = kv(key)
            val entry = points.fold(before) { e, x -> Readings.add(e, Readings.of(x)) ?: e }
            if (entry != null && entry != before) putKv(key, entry)
            if (before == null) db.kv().deleteBefore(Readings.KEY, Readings.oldest(now))
        }
        if (new === log) putKv(begun, "1")
    }

    /** Keeps the battery level of each reading (only on the phone, 14 days) for [estimateTrips] and problem reports. */
    private suspend fun recordSoc(s: VehicleStatus, raw: JsonElement, now: Long) {
        // Only with the car's own time: the fetch time of an old reading would place it wrongly.
        val ts = s.updatedAt ?: return
        if (s.levelHeld) return
        if (s.soc == null) {
            // Without a battery level only how warm it is, for [fillTemperatures]; the 0 is never read.
            val key = "${SocLog.TEMP_KEY}:$vehicleId"
            if (s.outsideTemp != null) putKv(key, SocLog.encode(SocLog.recent(SocLog.add(SocLog.decode(kv(key)), SocPoint(ts, 0.0, temp = s.outsideTemp), now), now)))
            return
        }
        val key = "${SocLog.KEY}:$vehicleId"
        val p = socPoint(s, raw) ?: return
        val log = SocLog.add(SocLog.decode(kv(key)), p, now)
        putKv(key, SocLog.encode(log))
        runCatching { keepReading(p, log, now) }
        // Not only the part the app calculates with: a charge of the time without the app open counts too.
        val rises = "${Capacity.KEY}:$vehicleId"
        val kept = Capacity.decode(kv(rises))
        Capacity.merge(kept, Capacity.rises(log)).takeIf { it != kept }?.let { putKv(rises, Capacity.encode(it)) }
        ChargeCalc.usable(SocLog.recent(log, now), if (s.kwhCorrected) StatusParser.KWH_FACTOR else 1.0, s.energyCapacityKwh)?.let {
            _usable.value = it
            putKv("usable:$vehicleId", "${it.kwh};${it.at};${it.leftKwh};${it.level}")
        }
    }

    /** Works out [capacity] again; the first time it is known is remembered, so that older estimates keep the size they were made with. */
    private suspend fun updateCapacity() {
        val id = vehicleId; val s = _status.value
        _capacity.value = when {
            id.isEmpty() -> null
            // The sample car has no wallbox: its battery size is given.
            demo -> s?.energyCapacityKwh?.let { Capacity(it, db.charges().all(id).size) }
            else -> runCatching {
                Capacity.of(db.charges().all(id), Capacity.decode(kv("${Capacity.KEY}:$id")), if (s?.kwhCorrected == true) StatusParser.KWH_FACTOR else 1.0, s?.energyCapacityKwh)
            }.getOrNull()
        }
        if (!demo && _capacity.value != null && kv("capacity_since:$id") == null) putKv("capacity_since:$id", nowSec().toString())
    }

    /**
     * Electric cars: trips of the last days without a consumption from the trip history get the
     * battery levels around them and, from a drop of 2 % on, the energy calculated from them
     * (marked as estimated; a measured value from the history replaces it later).
     */
    suspend fun estimateTrips(now: Long = nowSec()) {
        if (demo || vehicleId.isEmpty()) return
        if (_status.value?.powertrain != app.plumen.domain.Powertrain.ELECTRIC) return
        val log = socLog(now = now).takeIf { it.isNotEmpty() } ?: return
        val sizes = datedSizes()
        // One day more than the log reaches back, so a chain is never cut at its start.
        val trips = db.trips().since(vehicleId, minOf(now - SocLog.USE_SEC, log.first().ts) - 86400)
        // On the scale of the measured trips, where there are enough of them.
        val pack = if (fixedSize) null else Stats.packNow(db.trips().since(vehicleId, now - 366 * 86400L), now, sizes.now)
        val est = SocLog.estimateAll(log, trips, pack ?: sizes.now)
        // Trips from before the size was worked out from the charges keep what they were estimated with.
        val earlier = if (pack == null && sizes.before != sizes.now) SocLog.estimateAll(log, trips, sizes.before) else est
        // A trip that may still go on has no level at its end yet.
        // Trips of an older app version keep what was calculated with the nominal battery size.
        val since = chargesSince()
        val changed = trips.filter { (it.endTs <= now - TripImporter.RUNNING_SEC || SocLog.over(log, it)) && (it.startTs >= since || !it.kwhEstimated) }
            .mapNotNull { t ->
                val new = SocLog.apply(t, (if (t.startTs < sizes.chargesFrom) earlier else est)[t.id])?.let {
                    if (it.startTs < since && it.kwhEstimated) it.copy(packKwh = pack ?: if (it.startTs < sizes.chargesFrom) sizes.before else sizes.now) else it
                } ?: t
                new.takeIf { it != t }
            }
        updateTrips(changed)
    }

    /** Holds the reported energy of new trips against the battery, see [TripProof]. Trips from before this was there are not touched. */
    suspend fun proveTrips(now: Long = nowSec()) {
        if (demo || vehicleId.isEmpty() || _status.value?.powertrain != app.plumen.domain.Powertrain.ELECTRIC) return
        val key = "${TripProof.SINCE}:$vehicleId"
        val since = kv(key)?.toLongOrNull() ?: now.also { putKv(key, it.toString()) }
        proof(since)?.let { (log, trips, charges) -> updateTrips(TripProof.update(log, trips, charges, tripFactor(), capacityKwh, since, now)) }
    }

    /** Trips from before that whose reported energy is far off as well. Only a preview: the user decides, see [applyRecalc]. Reaches as far back as the readings, 14 days. */
    suspend fun proofPlan(now: Long = nowSec()): app.plumen.domain.TripRecalc.Plan? {
        if (demo || vehicleId.isEmpty() || _status.value?.powertrain != app.plumen.domain.Powertrain.ELECTRIC) return null
        val since = kv("${TripProof.SINCE}:$vehicleId")?.toLongOrNull() ?: return null
        return proof(0)?.let { (log, trips, charges) -> TripProof.plan(log, trips, charges, tripFactor(), capacityKwh, since, now) }
    }

    /** The readings, and the trips and charges of their time. */
    private suspend fun proof(since: Long): Triple<List<SocPoint>, List<Trip>, List<Charge>>? {
        // Cars that always report too little are worked out from the level anyway.
        if (_levelUse.value.on) return null
        // All 14 days: the older readings were only kept for this and for reports.
        val log = SocLog.decode(kv("${SocLog.KEY}:$vehicleId")).sortedBy { it.ts }
        val from = log.firstOrNull()?.ts ?: return null
        return Triple(log, db.trips().since(vehicleId, maxOf(from, since) - 86400), db.charges().since(vehicleId, from - 86400))
    }

    /** The battery size counts as it is: typed in, or the trips of this car measure too little (see [Stats.fullKwh]). */
    val fixedSize: Boolean get() = settings.value.batteryKwh > 0 || _levelUse.value.on

    /** Every car: the trip history does not say how warm it was, the car does on the way. */
    suspend fun fillTemperatures(now: Long = nowSec()) {
        if (demo || vehicleId.isEmpty()) return
        val log = (socLog(now = now) + SocLog.decode(kv("${SocLog.TEMP_KEY}:$vehicleId"))).filter { it.temp != null }
        val first = log.minOfOrNull { it.ts } ?: return
        updateTrips(db.trips().since(vehicleId, first - 86400).filter { it.temp == null && it.endTs <= now - TripImporter.RUNNING_SEC }
            .mapNotNull { t -> SocLog.temperature(log, t)?.let { t.copy(temp = it) } })
        fillFromAnswers(first, now)
    }

    /**
     * Trips from before the readings had a temperature: the raw answers of the last days still have it.
     * Only empty ones, each looked up once. [first]: from here on the readings have it themselves.
     */
    private suspend fun fillFromAnswers(first: Long, now: Long) {
        val id = vehicleId; val key = "${app.plumen.domain.TripTemps.TRIED}:$id"
        val open = db.trips().since(id, now - (app.plumen.domain.RawLog.DAYS + 1) * 86400L)
            .filter { it.temp == null && it.startTs < first && it.endTs <= now - TripImporter.RUNNING_SEC }
        val tried = kv(key).orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()
        if (open.all { it.id in tried }) return
        val temps = app.plumen.domain.TripTemps.find(open.filter { it.id !in tried }, rawStore.read(RawKind.STATUS, id, now))
        db.withTransaction {
            // Reading the answers takes a moment: only the temperature is set, in the trips as they are by now.
            db.trips().byIds(temps.keys.toList()).filter { it.temp == null }.forEach { db.trips().update(it.copy(temp = temps[it.id])) }
            putKv(key, open.joinToString(",") { it.id.toString() })
        }
    }

    /** Decides for the selected car whether its trips use the battery level, and does so for the new ones. */
    private suspend fun updateLevelUse() {
        val id = vehicleId; val s = _status.value
        val key = "${LevelUse.SINCE}:$id"
        if (demo || id.isEmpty() || s?.powertrain != app.plumen.domain.Powertrain.ELECTRIC) { _levelUse.value = LevelUse.State(); return }
        // With a correction chosen by hand the reported energy is what the user wants to see. Back on automatic it starts anew, for the trips from then on.
        if (settings.value.kwhCorrection != app.plumen.data.KwhCorrection.AUTOMATIC) {
            if (!kv(key).isNullOrEmpty()) putKv(key, "")
            _levelUse.value = LevelUse.State(); return
        }
        val before = kv(key)?.toLongOrNull()
        val trips = db.trips().all(id)
        val factor = tripFactor(); val size = capacityKwh
        val check = LevelUse.check(trips, factor, size, learned = settings.value.batteryKwh <= 0 && _capacity.value != null, typed = settings.value.batteryKwh > 0)
        val since = if (LevelUse.use(before != null, check)) before ?: nowSec() else null
        if (since != before) putKv(key, since?.toString().orEmpty())
        updateTrips(LevelUse.update(trips, since, size))
        val rises = Capacity.decode(kv("${Capacity.KEY}:$id"))
        _levelUse.value = LevelUse.State(
            since, check, kv("${LevelUse.TOLD}:$id") == "1", learning = size == null && LevelUse.looksLow(trips, factor),
            chargesLeft = if (settings.value.batteryKwh > 0) 0 else Capacity.missing(db.charges().all(id), rises, _capacity.value, s.energyCapacityKwh),
        )
    }

    /** The notice about it was closed; it does not come back. */
    suspend fun closeLevelNotice() {
        putKv("${LevelUse.TOLD}:$vehicleId", "1")
        _levelUse.value = _levelUse.value.copy(told = true)
    }

    private val levelsLock = Mutex()

    /**
     * Once for each car, in the background: reads the history again for the battery levels, which
     * versions before did not keep. The energy, times and distances of the saved trips stay.
     */
    suspend fun readLevels() {
        val vid = vehicleId
        if (demo || vid.isEmpty() || auth.state != LoginState.OK || _status.value?.powertrain != app.plumen.domain.Powertrain.ELECTRIC || !levelsLock.tryLock()) return
        try {
            val key = "${LevelUse.READ}:$vid"
            val tries = kv(key).orEmpty().split(';')
            val now = nowSec()
            if (tries[0] == "done" || (tries[0].toIntOrNull() ?: 0) >= TripImporter.TRIES || now - (tries.getOrNull(1)?.toLongOrNull() ?: 0) < 86400) return
            if (db.trips().all(vid).none { it.source == "cloud" }) return
            putKv(key, "${(tries[0].toIntOrNull() ?: 0) + 1};$now")
            val factor = tripFactor()
            val history = mutableListOf<app.plumen.db.Trip>()
            val whole = app.plumen.domain.TripHistoryReader(200, now) { span, next -> api.tripsPage(vid, span, next) }
                .read(now - TripImporter.MAX_DAYS * 86400L) { t -> TripImporter.parse(t, vid, factor)?.let { history += it } }
            lock.withLock {
                updateTrips(LevelUse.noted(db.trips().all(vid), history))
                if (whole) putKv(key, "done")
                if (vid == vehicleId) updateLevelUse()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            // Without internet it does not count as a try.
            if (e is java.io.IOException) putKv("${LevelUse.READ}:$vid", "")
            AppLog.add(LogEvent.TRIPS_FAILED, AppLog.reason(e))
        } finally { levelsLock.unlock() }
    }

    /** In one go, so that everything that shows the trips is worked out again only once. */
    private suspend fun updateTrips(changed: List<app.plumen.db.Trip>) {
        if (changed.isNotEmpty()) db.withTransaction { changed.forEach { db.trips().update(it) } }
    }

    /** [fillAll]: also fill missing consumption of older trips (the manual history import). */
    private suspend fun importTrips(days: Int = 40, fillAll: Boolean = false): ImportResult? {
        if (demo) return null
        if (vehicleId.isEmpty()) return null
        // Without any status it is unknown whether this car's energy values need the correction.
        if (_status.value == null) return null
        val now = nowSec()
        // Up to here the history was read to the end. Not known for imports of older versions: they are caught up on once.
        val doneTo = kv("import_done:$vehicleId")?.toLongOrNull()
        // Trips from a file do not count: the history may still have them, with all their values.
        val own = db.trips().all(vehicleId).filter { it.source != app.plumen.domain.TripFile.SOURCE }
        // Reach back to the oldest recent trip that still lacks its consumption (at most 48 h).
        val gap = db.trips().since(vehicleId, now - TripImporter.FILL_WINDOW_SEC).firstOrNull { TripImporter.hasGaps(it) }
        var since = if (doneTo != null || fillAll) TripImporter.importSince(now, days, doneTo ?: 0, fillAll, gap?.startTs)
            else TripImporter.catchUpSince(now, days, own)
        // The car is ahead of the last trip: the missing ones may only have reached the history late.
        val last = own.maxByOrNull { it.startTs }
        val odo = _status.value?.odometerKm
        if (last?.endOdo != null && odo != null && odo - last.endOdo > 0.5) since = minOf(since, maxOf(last.endTs - 600, now - days * 86400L))
        // What earlier imports have saved is not touched while catching up.
        val keepBefore = if (doneTo == null && !fillAll) (kv("import_at:$vehicleId")?.toLongOrNull() ?: 0) - TripImporter.FILL_WINDOW_SEC else Long.MIN_VALUE
        val factor = tripFactor()
        val vid = vehicleId
        val raw = mutableListOf<JsonElement>()
        val before = kv("raw:trips:$vid")
        val r = try {
            TripImporter(api, db.trips()).import(vid, since, factor, fillAll, now, keepBefore) { raw += it }.also { markSync(true); found(LogText.TRIPS) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            markSync(false)
            val gone = (e as? app.plumen.api.ApiException)?.code == 404
            if (keepNotFound(LogText.TRIPS, e)) {
                if (gone) AppLog.add(LogEvent.PART_FAILED, LogText.TRIPS.arg, AppLog.reason(e)) else AppLog.add(LogEvent.TRIPS_FAILED, AppLog.reason(e))
            }
            throw e
        } finally {
            // What was read is kept too when a later page failed.
            if (raw.isNotEmpty()) runCatching { putKv("raw:trips:$vid", app.plumen.domain.TripRawLog.add(kv("raw:trips:$vid"), raw, now)) }
        }
        logSkipped(raw, before)
        if (r.filled + r.extended > 0) runCatching {
            updateTrips(app.plumen.domain.ManualSoc.reshare(db.trips().all(vid), datedSizes()::at, db.charges().all(vid)))
        }
        runCatching { estimateTrips(now) }
        runCatching { proveTrips(now) }
        runCatching { updateLevelUse() }
        runCatching { keepStood(vid) }
        putKv("import_at:$vehicleId", now.toString())
        // Not read to the end: the next import starts at the same place, but not for ever.
        val tries = if (r.complete) 0 else (kv("import_tries:$vehicleId")?.toIntOrNull() ?: 0) + 1
        if (r.complete || tries >= TripImporter.TRIES) { putKv("import_done:$vehicleId", now.toString()); putKv("import_tries:$vehicleId", "0") }
        else putKv("import_tries:$vehicleId", tries.toString())
        // A trip that ended only just now is looked at again: it may have gone on, or its energy comes later.
        putKv("import_recheck:$vehicleId", r.runningEnd?.let { (it + TripImporter.RUNNING_SEC + 60).toString() }.orEmpty())
        putKv("import_result:$vehicleId", "${r.seen} read, ${r.added} added, ${r.filled} filled, ${r.extended} extended, ${r.timesFixed} times fixed, skipped ${r.skipped}, possible doubles ${r.possibleDoubles}, energy without correction ${r.uncorrected}, factor $factor, ${r.delivery}")
        // Only sums for the problem report, nothing about a single trip.
        if (fillAll) runCatching {
            putKv("${app.plumen.domain.EnergyCheck.KEY}:$vid", (app.plumen.domain.EnergyCheck.trips(raw) + listOfNotNull("not read to the end".takeIf { !r.complete })).joinToString("\n"))
        }
        return r
    }

    /** Keeps which trips began where the one before ended, see [app.plumen.domain.TripEnds.stood]: the readings that tell it are gone after 14 days. */
    private suspend fun keepStood(vid: String) {
        val log = SocLog.decode(kv("${SocLog.KEY}:$vid"))
        val from = log.minOfOrNull { it.ts } ?: return
        val kept = stood(kv("stood:$vid"))
        val all = kept + app.plumen.domain.TripEnds.stood(db.trips().since(vid, from), log)
        if (all != kept) putKv("stood:$vid", all.sorted().joinToString(","))
    }

    private fun stood(saved: String?): Set<Long> = saved.orEmpty().split(",").mapNotNull { it.toLongOrNull() }.toSet()

    /** The trips (by their start) that began where the one before ended. */
    fun stoodTrips(vid: String): Flow<Set<Long>> = db.kv().observe("stood:$vid").map { stood(it) }

    /** The altitude where the car stands, for the trip that ended there, see [app.plumen.domain.TripAltitude]. */
    private suspend fun keepAltitude(s: VehicleStatus) {
        if (s.altitude != null && s.altitude != 0.0 && app.plumen.domain.TripAltitude.real(s.altitude)) "${app.plumen.domain.TripAltitude.SEEN}:$vehicleId".let { if (kv(it) == null) putKv(it, "1") }
        val stop = app.plumen.domain.TripAltitude.stop(s, db.trips().since(vehicleId, nowSec() - 30 * 86400L)) ?: return
        val key = "${app.plumen.domain.TripAltitude.KEY}:$vehicleId"
        val list = app.plumen.domain.TripAltitude.decode(kv(key))
        val all = app.plumen.domain.TripAltitude.add(list, stop)
        if (all !== list) putKv(key, app.plumen.domain.TripAltitude.encode(all))
    }

    /** The altitudes of the car where it stood, and whether it ever reported another one than 0. */
    fun altitudes(vid: String): Flow<Pair<List<app.plumen.domain.TripAltitude.Stop>, Boolean>> = kotlinx.coroutines.flow.combine(
        db.kv().observe("${app.plumen.domain.TripAltitude.KEY}:$vid"), db.kv().observe("${app.plumen.domain.TripAltitude.SEEN}:$vid"),
    ) { l, seen -> app.plumen.domain.TripAltitude.decode(l) to (seen != null) }

    private val categories = Mutex()
    private suspend fun chosen(key: String, vid: String) = Commute.decode(kv("$key:$vid"))

    /** The category the user chose for the trips [ids]; from now on it stays. */
    suspend fun chooseCategory(ids: List<Long>, c: TripCategory) = categories.withLock {
        val vid = vehicleId
        val starts = db.trips().byIds(ids).map { it.startTs }.toSet()
        db.withTransaction {
            db.trips().setCategory(ids, c)
            putKv("${Commute.HAND}:$vid", Commute.encode(chosen(Commute.HAND, vid) + starts))
            putKv("${Commute.AUTO}:$vid", Commute.encode(chosen(Commute.AUTO, vid) - starts))
        }
    }

    /** The trips (by their start) that got their category by themselves. */
    fun autoCategories(vid: String): Flow<Set<Long>> = db.kv().observe("${Commute.AUTO}:$vid").map { Commute.decode(it) }

    private suspend fun commutes(vid: String, from: Long): Commute.Trips {
        val saved = db.trips().since(vid, from)
        val charges = db.charges().all(vid)
        val s = _status.value
        val parked = s?.latitude?.let { la -> s.longitude?.let { lo -> app.plumen.domain.TripEnds.Parked(la, lo, s.altitude, s.positionAt, s.odometerKm) } }
        val places = MyPlaces.decode(kv(MyPlaces.KEY))
        val sure = app.plumen.domain.EndCheck.sure(endChecks(vid).first())
        return Commute.Trips(
            app.plumen.domain.TripEnds.resolve(saved, parked, charges, stoodTrips(vid).first(), sure), places, settings.value.mergePauseMinutes, charges,
            chosen(Commute.HAND, vid), chosen(Commute.AUTO, vid), app.plumen.domain.TripEnds.unsure(saved, parked, charges, places, sure)?.id, nowSec(),
        )
    }

    /** Marks new direct trips between Home and Work as Tax, see [Commute]; only while it is switched on. */
    suspend fun markCommutes() = categories.withLock {
        val vid = vehicleId
        if (demo || vid.isEmpty()) return@withLock
        val key = "${Commute.FROM}:$vid"
        val places = MyPlaces.decode(kv(MyPlaces.KEY))
        val s = settings.value
        if (!s.commuteTax || Commute.ready(places) != Commute.Ready.YES) { if (kv(key) != null) db.kv().delete(key); return@withLock }
        val rule = Commute.rule(places, s.commuteFirst)
        val since = kv(key)?.split(';')?.takeIf { it.size == 2 && it[1] == rule }?.get(0)?.toLongOrNull() ?: nowSec().also { putKv(key, "$it;$rule") }
        val all = commutes(vid, since - 3 * 86400)
        val wrong = all.wrong(since); val new = all.new(s.commuteFirst, since)
        if (wrong.isEmpty() && new.isEmpty()) return@withLock
        db.withTransaction {
            if (wrong.isNotEmpty()) db.trips().setCategory(wrong.map { it.id }, TripCategory.PRIVATE)
            if (new.isNotEmpty()) db.trips().setCategory(new.map { it.id }, TripCategory.TAX)
            putKv("${Commute.AUTO}:$vid", Commute.encode(chosen(Commute.AUTO, vid) - wrong.map { it.startTs }.toSet() + new.map { it.startTs }))
        }
    }

    /** How many past trips could be marked as well, as the list shows them. */
    suspend fun pastCommutes(): Int = if (demo || Commute.ready(MyPlaces.decode(kv(MyPlaces.KEY))) != Commute.Ready.YES) 0 else commutes(vehicleId, 0).past(settings.value.commuteFirst).size

    /** Marks them, once the user said so. */
    suspend fun markPastCommutes() = categories.withLock {
        val vid = vehicleId
        val past = commutes(vid, 0).past(settings.value.commuteFirst).flatten()
        db.withTransaction {
            past.map { it.id }.chunked(500).forEach { db.trips().setCategory(it, TripCategory.TAX) }
            putKv("${Commute.AUTO}:$vid", Commute.encode(chosen(Commute.AUTO, vid) + past.map { it.startTs }))
        }
    }

    /** The trips whose reported end was held against the length of the road, see [app.plumen.domain.EndCheck]. */
    fun endChecks(vid: String): Flow<List<app.plumen.domain.EndCheck.Result>> = db.kv().observe("${app.plumen.domain.EndCheck.KEY}:$vid").map { app.plumen.domain.EndCheck.decode(it) }

    suspend fun keepEndCheck(vid: String, r: app.plumen.domain.EndCheck.Result) = "${app.plumen.domain.EndCheck.KEY}:$vid".let { key ->
        putKv(key, app.plumen.domain.EndCheck.encode(app.plumen.domain.EndCheck.add(app.plumen.domain.EndCheck.decode(kv(key)), r)))
    }

    /** Entries of the history that are no usable trip, once each: when they are new or changed. */
    private fun logSkipped(raw: List<JsonElement>, before: String?) {
        for (t in raw) {
            val why = TripImporter.unusable(t) ?: continue
            if (before != null && t is JsonObject && JsonObject(t.filterKeys { it != "_links" }).toString() in before) continue
            AppLog.add(LogEvent.TRIP_SKIPPED, listOfNotNull((t as? JsonObject)?.let { TripImporter.times(it) }?.first?.let { app.plumen.ui.Fmt.dateTime(it) }, why.arg).joinToString(" · "))
        }
    }

    /** The whole trip history, asked for by the user. Not at the same time as a poll or [cleanDoubles]. */
    suspend fun importHistory(): ImportResult? = lock.withLock {
        if (!demo) AppLog.add(LogEvent.FETCH_START, LogText.IMPORT.arg)
        importTrips(days = 400, fillAll = true).also {
            if (it == null) return@also
            logDone(it)
            putKv("import_uncorrected:$vehicleId", "${it.uncorrected} of ${it.seen} read")
        }
    }

    /** What the trips of a file would add; null when it belongs to another car. Nothing is changed. */
    suspend fun planTripFile(file: app.plumen.domain.TripFile.Rows, id: Long) =
        app.plumen.domain.TripFile.plan(file, db.trips().all(vehicleId), vehicleId, _status.value?.odometerKm, _status.value?.odometerAt, id)

    /** Adds the trips of a file that are not saved by now, all or nothing. Saved trips stay as they are. */
    suspend fun addTripFile(vid: String, file: app.plumen.domain.TripFile.Rows, id: Long): Int = lock.withLock {
        db.withTransaction {
            if (vid != vehicleId) return@withTransaction 0
            planTripFile(file, id)?.fresh.orEmpty().onEach { db.trips().insert(it) }.size
        }
    }

    /** Removes the trips that came with the file [id], and nothing else. */
    suspend fun removeTripFile(id: Long): Int = lock.withLock {
        db.withTransaction {
            val gone = db.trips().all(vehicleId).filter { it.source == app.plumen.domain.TripFile.SOURCE && it.fileId == id }
            gone.map { it.id }.chunked(500).forEach { db.trips().deleteByIds(it) }
            gone.forEach { db.kv().delete("soc:before:${it.id}") }
            gone.size
        }
    }

    /** The factor for energy values of the trip history (see StatusParser). */
    suspend fun tripFactor(): Double {
        val remembered = kv("kwh_corrected:$vehicleId")?.toBooleanStrictOrNull() ?: _status.value?.takeIf { it.energyCapacityKwh != null }?.kwhCorrected
        return StatusParser.tripFactor(settings.value.kwhCorrection, remembered)
    }

    /** Battery levels typed in by the user for the trips [ids] (one shown trip); null hands them back to the app. */
    suspend fun setTripSoc(ids: List<Long>, levels: Pair<Double, Double>?) {
        db.withTransaction {
            val trips = db.trips().byIds(ids)
            if (trips.isEmpty()) return@withTransaction
            // Levels a measured trip had before are kept: the app cannot calculate old ones again.
            if (levels != null) trips.filter { it.socEntry == null && app.plumen.domain.ManualSoc.measured(it) && (it.startSoc != null || it.endSoc != null) }
                .forEach { putKv("soc:before:${it.id}", "${it.startSoc ?: ""};${it.endSoc ?: ""}") }
            val dated = datedSizes()
            val next = if (levels == null) app.plumen.domain.ManualSoc.clear(trips).map { t ->
                val old = if (app.plumen.domain.ManualSoc.measured(t)) kv("soc:before:${t.id}")?.split(';') else null
                db.kv().delete("soc:before:${t.id}")
                if (old == null) t else t.copy(startSoc = old[0].toDoubleOrNull(), endSoc = old.getOrNull(1)?.toDoubleOrNull())
            } else {
                // On the same scale as the estimates of the app.
                val size = nowSec().let { evaluation(it).fullKwh(it) }
                app.plumen.domain.ManualSoc.set(trips, levels.first, levels.second, size).map { t ->
                    // Calculated with the size of today, however old the trip is.
                    if (t.kwhEstimated && (t.startTs < maxOf(dated.readingsFrom, dated.chargesFrom) || size != dated.at(trips.first().startTs))) t.copy(packKwh = size) else t
                }
            }
            next.forEach { db.trips().update(it) }
        }
        if (levels == null) { runCatching { estimateTrips() }; runCatching { updateLevelUse() } }
    }

    /** Saves [changes] of a [app.plumen.domain.TripRecalc.Plan], all or nothing. False without changing anything when one of the trips changed in the meantime. */
    suspend fun applyRecalc(changes: List<app.plumen.domain.TripRecalc.Change>): Boolean = lock.withLock {
        db.withTransaction {
            val saved = changes.map { it.before.id }.chunked(500).flatMap { db.trips().byIds(it) }.associateBy { it.id }
            if (changes.any { saved[it.before.id] != it.before }) return@withTransaction false
            changes.forEach { db.trips().update(it.after) }
            true
        }
    }

    /**
     * Removes the doubles of [plan], which was made from [trips] (all trips of the vehicle), all or
     * nothing. Returns false without changing anything when the trips changed in the meantime.
     */
    suspend fun cleanDoubles(vid: String, trips: List<Trip>, plan: app.plumen.domain.TripCleanup.Plan): Boolean = lock.withLock {
        val done = db.withTransaction {
            if (db.trips().all(vid).toSet() != trips.toSet()) return@withTransaction false
            plan.update.forEach { db.trips().update(it) }
            plan.delete.map { it.id }.chunked(500).forEach { db.trips().deleteByIds(it) }
            plan.delete.forEach { db.kv().delete("soc:before:${it.id}") }
            // The line of the last import shows what is left.
            db.kv().get("import_result:$vid")?.let { r ->
                val n = app.plumen.domain.TripCleanup.plan(db.trips().all(vid)).doubles
                putKv("import_result:$vid", r.replace(Regex("possible doubles \\d+"), "possible doubles $n"))
            }
            true
        }
        if (done) runCatching { estimateTrips() }
        done
    }

    /** The car has no service date: it was asked and said nothing, or the cloud has nothing for it (404). Not after other failures. */
    suspend fun serviceNotReported(): Boolean =
        app.plumen.domain.ServiceDue.notReported(kv("maintenance:$vehicleId") != null, kv("part_failed:${LogText.MAINTENANCE.name}:$vehicleId"))

    private suspend fun refreshMaintenance(now: Long) {
        val j = api.maintenance(vehicleId)
        keepRaw(RawKind.MAINTENANCE, vehicleId, j, now)
        val m = Maintenance(j.num("mileageBeforeMaintenance"), j.num("daysBeforeMaintenance"), now)
        val reset = ServiceReset.KEY + vehicleId
        val found = ServiceReset.decode(kv(reset))
        val old = kv("maintenance:$vehicleId")?.let { decode(Maintenance.serializer(), it) }
        val next = ServiceReset.next(found, old?.km, old?.days, m.km, m.days, Stats.date(now), _status.value?.odometerKm)
        if (next == null) db.kv().delete(reset) else if (next != found) putKv(reset, ServiceReset.encode(next))
        _maintenance.value = m
        putKv("maintenance:$vehicleId", AppJson.encodeToString(Maintenance.serializer(), m))
        putKv("maint_at:$vehicleId", now.toString())
        val soon = (m.km != null && m.km <= 1000) || (m.days != null && m.days <= 30)
        if (soon && settings.value.notifyService && kv("maint_notified:$vehicleId") == null) {
            Notifier.show(ctx, Notifier.CH_SERVICE, 20, ctx.getString(R.string.notif_service_title), ctx.getString(R.string.notif_service_text))
            putKv("maint_notified:$vehicleId", now.toString())
        }
        if (!soon) db.kv().delete("maint_notified:$vehicleId")
    }

    /** Also when asked for by hand: a car without alerts in the cloud answers with 404 every time. */
    private suspend fun alertsDue(now: Long): Boolean {
        val wait = CarAlerts.wait(kv("part_failed:${LogText.ALERTS.name}:$vehicleId"), kv("alerts_note:$vehicleId"), kv("alerts_link:$vehicleId"), had = kv("alerts_list:$vehicleId") != null)
        return now - (kv("alerts_at:$vehicleId")?.toLongOrNull() ?: 0) !in 0 until wait
    }

    private suspend fun refreshAlerts(now: Long) {
        // Also when it fails: not again with every fetch.
        putKv("alerts_at:$vehicleId", now.toString())
        var note = ""
        val j = try {
            try { api.alerts(vehicleId) } catch (e: app.plumen.api.ApiException) {
                // One car got 404 for every plain request; whether asking for the page helps shows only there.
                if (e.code == 404) api.alerts(vehicleId, paged = true) else throw e
            }
        } catch (e: app.plumen.api.ApiException) {
            // The list of vehicles says whether the cloud offers alerts for this car; it is only fetched at the sign-in.
            if (e.code == 404 && kv("alerts_link:$vehicleId") == null) runCatching { refreshVehicles() }
            if (!CarAlerts.isNone(e)) { putKv("alerts_note:$vehicleId", ""); throw e }
            note = "none (${e.short})"
            CarAlerts.NONE
        }
        putKv("alerts_note:$vehicleId", note)
        if (note.isEmpty()) putKv("alerts_list:$vehicleId", "1")
        keepRaw(RawKind.ALERTS, vehicleId, j, now)
        val u = CarAlerts.update(j, vehicleId, db.alerts().all(vehicleId), now)
        db.alerts().replace(vehicleId, u.alerts)
        if (settings.value.notifyAlerts) for (a in u.news) {
            val name = CarAlerts.name(a.type)?.let { ctx.getString(it) } ?: CarAlerts.plain(a.text)
            Notifier.show(ctx, Notifier.CH_ALERTS, 1000 + (a.key.hashCode() and 0xfff), ctx.getString(R.string.notif_alert_title),
                if (a.active) name else name + " · " + ctx.getString(R.string.alert_over))
        }
    }

    private val _alertsUnread = MutableStateFlow(false)
    /** The car's alerts could not be read; then "no alerts" would be a false all-clear. */
    val alertsUnread: StateFlow<Boolean> = _alertsUnread.asStateFlow()
    private suspend fun loadAlertsUnread() {
        _alertsUnread.value = CarAlerts.unread(kv("part_failed:${LogText.ALERTS.name}:$vehicleId"), kv("alerts_note:$vehicleId"), kv("alerts_link:$vehicleId"))
    }

    private val _missing = MutableStateFlow<Set<String>>(emptySet())
    /** Remote functions that the car's connected services do not include (see [app.plumen.domain.CarRights]). */
    val missing: StateFlow<Set<String>> = _missing.asStateFlow()
    private suspend fun loadMissing() { _missing.value = app.plumen.domain.CarRights.missing(kv("raw:rights:$vehicleId")) }

    /** Fetches the car's service rights again only when the stored copy is older than a day. */
    suspend fun rightsIfStale() {
        val now = nowSec()
        if (now - (kv("raw:rights:at:$vehicleId")?.toLongOrNull() ?: 0L) < 86400) return
        if (now - (kv("raw:rights:try:$vehicleId")?.toLongOrNull() ?: 0L) < 3600) return
        putKv("raw:rights:try:$vehicleId", now.toString())
        if (rights() != null) putKv("raw:rights:at:$vehicleId", (nowSec()).toString())
    }

    suspend fun rights(): String? = runCatching {
        val vin = vehicle?.vin ?: return null
        val j = api.rights(vin)
        putKv("raw:rights:$vehicleId", j.toString())
        loadMissing()
        j.toString()
    }.getOrNull()

    // ---------------- charging ----------------

    /**
     * A charging session lasts as long as the cable is plugged in: it starts when the car is
     * plugged in (or starts charging) and ends when it is unplugged. Its price is the average of
     * the prices at which the energy actually went in (updated on each poll while charging).
     */
    private var deduped = false

    /** Merges sessions that are the same plug-in recorded twice (see [ChargeDedupe]). */
    suspend fun dedupeCharges() {
        if (vehicleId.isEmpty()) return
        val dao = db.charges()
        val plan = ChargeDedupe.plan(dao.all(vehicleId))
        if (plan.empty) return
        db.withTransaction {
            plan.update.forEach { dao.update(it) }
            plan.delete.forEach { dao.deleteById(it) }
        }
    }

    /** Home charges are measured by evcc, so a charge without its session is not final. */
    private fun evccMeters(): Boolean = settings.value.let { it.evccOn && it.evccImport && it.evccUrl.isNotBlank() }

    private suspend fun trackCharging(prev: VehicleStatus?, new: VehicleStatus, now: Long) = chargeLock.withLock { track(prev, new, now) }

    /** When the car reported [new]. Its fetch time only when it says nothing newer than before a change of the cable. */
    private fun carTime(prev: VehicleStatus?, new: VehicleStatus, now: Long): Long {
        val at = new.updatedAt?.takeIf { it <= now } ?: return now
        val changed = prev != null && prev.connected != new.connected
        return if (changed && at <= (prev?.updatedAt ?: 0L)) now else at
    }

    private suspend fun track(prev: VehicleStatus?, new: VehicleStatus, now: Long) {
        val at = carTime(prev, new, now)
        val dao = db.charges()
        val running = dao.running(vehicleId)
        val connected = new.connected
        if (!deduped) { dedupeCharges(); deduped = true }
        if (connected && running == null) {
            // Plugged in: all tries again, also when an older session is continued below.
            saveWatch(ChargeWatchState(startedAt = now))
            // Still plugged in since the last session ended (no driving in between, e.g. an older
            // app version closed it at the end of charging): continue that session.
            val last = dao.lastFinished(vehicleId, now + 1)
            if (last != null && last.odometerKm != null && new.odometerKm != null && new.odometerKm - last.odometerKm < 0.5 &&
                now - (last.endTs ?: now) < 86400) {
                dao.update(last.copy(endTs = null, source = last.source ?: ChargeCalc.LEVEL))
                return track(prev, new, now)
            }
            // never record the same plug-in twice
            val same = dao.near(vehicleId, at - ChargeDedupe.WINDOW_SEC, at + ChargeDedupe.WINDOW_SEC).filterNot { ChargeCalc.onlyEvcc(it) }.maxByOrNull { it.startTs }
            if (same != null) {
                dao.update(same.copy(endTs = null, source = same.source ?: ChargeCalc.LEVEL))
                return track(prev, new, now)
            }
            val dc = chargeKind(new)
            val source = MyPlaces.priceSource(dc, MyPlaces.atHome(home(), new.latitude, new.longitude))
            // The car may have charged for some minutes before it reported again.
            val before = if (new.moving) null else ChargeCalc.arrived(socLog(), at, new.soc, new.odometerKm)
            dao.insert(Charge(vehicleId = vehicleId, startTs = at, socStart = before?.soc ?: new.soc, socEnd = new.soc, odometerKm = new.odometerKm,
                pricePerKwh = when (source) {
                    MyPlaces.Source.DC -> settings.value.dcPrice
                    MyPlaces.Source.AC_ROAD -> settings.value.acPrice
                    MyPlaces.Source.HOME -> homePrice(at, now)(at)
                }, latitude = new.latitude, longitude = new.longitude, dc = dc, chargeStartTs = at.takeIf { new.charging },
                source = ChargeCalc.LEVEL, provisional = source == MyPlaces.Source.HOME && evccMeters()))
            addChargeSample(at, at, new.soc, new.charging)
        } else if (running != null) {
            val before = dao.lastFinished(vehicleId, running.startTs)
            if (before != null && before.endTs != null && running.startTs - before.endTs!! < 86400 &&
                before.odometerKm != null && running.odometerKm != null && running.odometerKm - before.odometerKm < 0.5) {
                // one plug-in split in two (see above): join them into the earlier session
                dao.deleteById(running.id)
                dao.update(before.copy(endTs = null, socEnd = listOfNotNull(before.socEnd, running.socEnd).maxOrNull()))
                return track(prev, new, now)
            }
            val socEnd = listOfNotNull(new.soc, running.socEnd).maxOrNull()
            // AC/DC is only known while charging; once known (or set by the user) it stays.
            val dc = running.dc ?: chargeKind(new)
            val source = MyPlaces.priceSource(dc, chargeAtHome(running))
            if (connected && new.levelAt == new.updatedAt) addChargeSample(running.startTs, at, new.soc, new.charging)
            val end = if (connected) null else maxOf(at, running.startTs)
            val points = readings(running.copy(endTs = end))
            val window = ChargeCalc.window(points)
            // evcc's session was closed, but the car charges again: calculated from the level until the next one is there.
            val metered = running.source == ChargeCalc.EVCC && !(new.charging && at > (running.chargeEndTs ?: 0L) + 300)
            val battery = ChargeCalc.batteryKwh(points, running.socStart, socEnd, tripFactor(), capacityKwh)
            val chargeStart = ChargeCalc.startSoFar(points, new.charging, running.chargeStartTs)
            val c = running.copy(
                endTs = end, socEnd = socEnd, dc = dc,
                chargeStartTs = chargeStart,
                chargeEndTs = if (metered) running.chargeEndTs else if (new.charging) null else window.end ?: end?.takeIf { chargeStart != null },
                batteryKwh = battery?.takeIf { !metered || it <= running.meterKwh!! },
                kwh = if (metered) running.meterKwh else battery,
                source = if (metered) ChargeCalc.EVCC else ChargeCalc.LEVEL,
                provisional = !metered && source == MyPlaces.Source.HOME && evccMeters(),
            )
            val parts = if (metered || c.priceManual || source != MyPlaces.Source.HOME || (c.kwh ?: 0.0) <= 0.0) emptyList() else homeParts(c, points)
            dao.update(c.copy(
                pricePerKwh = when {
                    c.priceManual || metered -> c.pricePerKwh
                    source == MyPlaces.Source.DC -> settings.value.dcPrice
                    source == MyPlaces.Source.AC_ROAD -> settings.value.acPrice
                    else -> ChargeCalc.average(parts) ?: c.pricePerKwh
                },
                priceParts = if (metered) c.priceParts else ChargeCalc.encode(parts),
            ))
        }
        // Refuel: fuel level jumps by at least 8 points while parked.
        val pf = prev?.fuelLevel; val nf = new.fuelLevel
        if (pf != null && nf != null && nf - pf >= 8 && !new.moving)
            dao.insert(Charge(vehicleId = vehicleId, startTs = now, endTs = now, socStart = pf, socEnd = nf, odometerKm = new.odometerKm,
                pricePerKwh = settings.value.fuelPrice, latitude = new.latitude, longitude = new.longitude, kind = "refuel"))
    }

    private val tickLock = Mutex()

    /** Vehicle and time (seconds) of the last status read, only kept while the app runs. */
    @Volatile private var lastRead: Pair<String, Long>? = null

    private suspend fun watch(): ChargeWatchState? =
        kv("watch:$vehicleId")?.let { decode(ChargeWatchState.serializer(), it) }

    /**
     * Charge guard: reads the status and, while the car is plugged in, wakes it and stops charging
     * at the limit as [ChargeGuard] decides. Returns the next check, or null when the watch can end
     * (unplugged and parked). A failed request never ends it.
     */
    suspend fun chargeWatchTick(): WatchNext? = tickLock.withLock {
        if (demo) return@withLock null
        // Without a car only the question for one, see [CarLookup]; once there is one, go on with it.
        if (vehicleId.isEmpty() && refresh() == null) return@withLock null
        // The alarm, the planned check and the 15 minute run can come at the same moment: one read is enough.
        val justRead = lastRead?.let { (id, at) -> id == vehicleId && nowSec() - at in 0..JUST_READ } == true
        val fresh = if (justRead) _status.value else refresh()
        if (auth.state != LoginState.OK) return@withLock null
        val s = fresh ?: _status.value ?: return@withLock null
        val now = nowSec()
        val connected = s.plugged || s.charging
        // A sleeping phone reads the status only hours later; without this, a cable plugged in at night goes unnoticed.
        val guards = s.powertrain != app.plumen.domain.Powertrain.COMBUSTION && (settings.value.chargeLimit in 1..99 || settings.value.autoWake)
        loadHold()
        val held = _limitHold.value?.takeIf { it.at > 0 && ChargeGuard.driven(it.odo, s.odometerKm, s.moving) == false }?.at
        val parked = if (guards && !connected) ChargeGuard.parkedCheck(now, listOfNotNull(s.odometerAt, s.movingAt).maxOrNull(), held) else null
        if (fresh == null) return@withLock if (connected) WatchNext(180, now + 900) else parked?.let { WatchNext(it - now, it) }
        var w = watch() ?: ChargeWatchState(startedAt = now)
        restoreAfterLimit(s, w, now)
        if (s.inUse) return@withLock WatchNext(60, now + 900)
        if (!connected) {
            if (held != null && settings.value.autoWake && settings.value.chargeLimit in 1..99 && remote.block == app.plumen.remote.RemoteBlock.NONE &&
                ChargeGuard.wakeHeld(now, s.updatedAt ?: s.fetchedAt, w.lastWake, held) && !s.low12v) {
                saveWatch(w.copy(lastWake = now))
                logGuard(now, s, "wake, says no cable", send(Command.WAKE, background = true))
                return@withLock WatchNext(ChargeGuard.ANSWER, now + ChargeGuard.HELD_GAP, awaitCar = true)
            }
            // Parked: look again for the cable, and for the last trip until the history has it complete.
            val recheck = kv("import_recheck:$vehicleId")?.toLongOrNull()?.takeIf { it > now }
            val lastEnd = db.trips().since(vehicleId, now - 7 * 86400).filter { it.source != app.plumen.domain.TripFile.SOURCE }.mapNotNull { it.endOdo }.maxOrNull()
            val behind = TripImporter.behindFor(now, s.odometerKm, s.odometerAt, lastEnd)?.takeIf { it < 3600 }?.let { now + 300 }
            val at = listOfNotNull(recheck, behind, parked).minOrNull() ?: return@withLock null
            return@withLock WatchNext((at - now).coerceAtLeast(60), at + 60)
        }
        if (remote.block != app.plumen.remote.RemoteBlock.NONE) return@withLock WatchNext(if (s.charging) 120 else 900, null)

        if (!s.charging && w.lastStopTry > 0) {
            // The car confirms the stop: a charge that goes on later gets all tries again.
            if (w.stoppedAtSoc != null && settings.value.notifyCharging && !settings.value.remindLimit) notifyStopped(w.stoppedAtSoc!!, settings.value.chargeLimit)
            w = w.copy(stopTries = 0, lastStopTry = 0, stoppedAtSoc = null, lateStop = w.lateStop || w.stopTries > ChargeGuard.PAST_TRIES); saveWatch(w)
        }
        val goal = if (s.charging && s.dcCharging) Live.target(ctx, this, s, now) else null
        val limit = goal?.limit ?: settings.value.chargeLimit
        val log = socLog(now = now)
        val reported = s.levelAt ?: s.fetchedAt
        val input = ChargeGuard.Input(
            now = now, reportedAt = reported, soc = s.soc, limit = limit, charging = s.charging, dc = s.dcCharging,
            rate = ChargeGuard.rate(s, log), lastWake = w.lastWake, lastStop = w.lastStopTry, stopTries = w.stopTries,
            released = w.released, wakeIdle = settings.value.autoWake && !(s.cableDoubt && cableTrust()?.session?.let { now - it.since >= ChargeGuard.HELD_WAKE_FOR } == true),
            low12v = s.low12v, target = goal?.target?.soc ?: 0,
        )
        if (goal?.target != null && ChargeGuard.estimatedAt(input, goal.target.soc)) Live.targetReached(ctx, this, goal, about = true)
        val step = ChargeGuard.next(input)
        when (step.act) {
            ChargeGuard.Act.NONE -> if (step.gaveUp) logOnce(now, s, "no more wake-ups, car silent for a day") else if (step.spared) logOnce(now, s, "no wake-up, 12 V battery low")
            ChargeGuard.Act.WAKE -> {
                saveWatch(w.copy(lastWake = now))
                logGuard(now, s, "wake", send(Command.WAKE, background = true))
            }
            ChargeGuard.Act.STOP -> {
                if (w.stopTries == 2 && settings.value.notifyCharging)
                    Notifier.show(ctx, Notifier.CH_CHARGING, 30, ctx.getString(R.string.notif_limit_failed_title), ctx.getString(R.string.notif_limit_failed_text, limit))
                saveWatch(w.copy(stopTries = w.stopTries + 1, lastStopTry = now, stoppedAtSoc = s.soc))
                val time = holdForLimit(s, w)
                val sent = time ?: app.plumen.remote.RemoteControl.delayedTime(s)
                logGuard(now, s, "stop until %02d:%02d".format(java.util.Locale.ROOT, sent.first, sent.second), send(Command.CHARGE_STOP, delayedAt = time, background = true))
            }
        }
        WatchNext(step.delaySec, step.alarmAt, awaitCar = step.act != ChargeGuard.Act.NONE)
    }

    /** Shows a new charge limit at once, and lets the guard plan its next check with it. */
    suspend fun chargingSettingsChanged(limit: Boolean) {
        val s = _status.value ?: return
        if (demo) return
        Live.again(ctx, this, s, nowSec())
        if (limit && (s.plugged || s.charging)) Scheduler.chargeWatchNow(ctx)
    }

    private fun notifyStopped(soc: Double, limit: Int) = Notifier.show(ctx, Notifier.CH_CHARGING, 30,
        ctx.getString(R.string.notif_limit_title, soc.toInt()), ctx.getString(R.string.notif_limit_text, limit))

    /** The last guard commands for the problem report: when, level, age of the report, answer (no place, no VIN). */
    private suspend fun logGuard(now: Long, s: VehicleStatus, what: String, r: CommandResult) {
        val line = "${guardTime(now)} $what · ${s.soc?.toInt() ?: "–"} % · report ${(now - (s.levelAt ?: now)) / 60} min old · ${if (r.ok) "ok" else r.detail ?: r.error ?: r.code}"
        addGuardLine(line)
    }

    private fun guardTime(now: Long) = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH).format(java.time.Instant.ofEpochSecond(now).atZone(Stats.zone))

    private suspend fun guardLines() = kv("watch:log:$vehicleId").orEmpty().lines().filter { it.isNotBlank() }

    private suspend fun addGuardLine(line: String) = putKv("watch:log:$vehicleId", (guardLines() + line).takeLast(15).joinToString("\n"))

    /** Why the car is not woken now; once, not at every check. */
    private suspend fun logOnce(now: Long, s: VehicleStatus, what: String) {
        if (guardLines().lastOrNull()?.contains(what) == true) return
        addGuardLine("${guardTime(now)} $what · ${s.soc?.toInt() ?: "–"} %")
    }

    /** The user started charging by hand: if that is at the limit, it is on purpose and this charge goes on. */
    suspend fun startedByUser() {
        val s = _status.value ?: return
        val now = nowSec()
        val limit = settings.value.chargeLimit
        if (limit > 0 && (s.soc ?: return) >= limit - 1) saveWatch((watch() ?: ChargeWatchState(startedAt = now)).copy(released = true))
    }

    // ---------------- the car's own delayed charging while the limit holds ----------------

    private val _limitHold = MutableStateFlow<LimitHold?>(null)
    /** Set while the guard has changed the car's delayed charging; holds the user's own setting. */
    val limitHold: StateFlow<LimitHold?> = _limitHold.asStateFlow()

    private suspend fun loadHold() {
        _limitHold.value = kv("limit:hold:$vehicleId")?.takeIf { it.isNotEmpty() }?.let { decode(LimitHold.serializer(), it) }
    }

    suspend fun saveHold(h: LimitHold?) {
        putKv("limit:hold:$vehicleId", h?.let { AppJson.encodeToString(LimitHold.serializer(), it) }.orEmpty())
        _limitHold.value = h
    }

    /**
     * The start time to send with "stop" (null: the car's own one is far enough away), after
     * remembering the user's own setting.
     */
    private suspend fun holdForLimit(s: VehicleStatus, w: ChargeWatchState): Pair<Int, Int>? {
        val t = java.time.LocalTime.now(Stats.zone)
        val minute = t.hour * 60 + t.minute
        val tries = if (w.lateStop) ChargeGuard.PAST_TRIES else w.stopTries
        loadHold()
        val now = nowSec()
        _limitHold.value?.let { h ->
            // Still held from before: the own setting stays remembered, but from this stop on the car must be driven anew.
            saveHold(h.copy(plugAt = w.startedAt, tries = 0, cableTries = 0, odo = s.odometerKm, at = now))
            return ChargeGuard.holdTime(minute, null, tries)
        }
        val has = app.plumen.remote.RemoteControl.hasDelayedTime(s)
        val own = if (has) app.plumen.remote.RemoteControl.delayedTime(s) else null
        val on = settings.value.delayedStart ?: has
        val time = ChargeGuard.holdTime(minute, own, tries)
        if (time != null || !on) saveHold(LimitHold(w.startedAt, on, own?.first, own?.second, odo = s.odometerKm, at = now))
        return time
    }

    /** Driven since the stop: gives the car the user's own delayed charging back. Without a mileage, unplugged or plugged in anew has to do. */
    private suspend fun restoreAfterLimit(s: VehicleStatus, w: ChargeWatchState, now: Long) {
        loadHold()
        var h = _limitHold.value ?: return
        val connected = s.plugged || s.charging
        if (!connected && h.cableTries > 0) h = h.copy(cableTries = 0).also { saveHold(it) }
        val time = if (h.hour != null && h.minute != null) h.hour!! to h.minute!! else null
        if (ChargeGuard.restored(s, h.delayed, time, h.lastTry)) { saveHold(null); return }
        if (remote.block != app.plumen.remote.RemoteBlock.NONE) return
        if (!ChargeGuard.restoreNow(ChargeGuard.Restore(
                now, connected = connected, driven = ChargeGuard.driven(h.odo, s.odometerKm, s.moving) ?: (!connected || h.plugAt != w.startedAt), newPlugIn = h.plugAt != w.startedAt, delayed = h.delayed,
                soc = s.soc, limit = settings.value.chargeLimit, tries = if (connected) h.cableTries else h.tries, lastTry = h.lastTry))) return
        saveHold(if (connected) h.copy(cableTries = h.cableTries + 1, lastTry = now) else h.copy(tries = h.tries + 1, lastTry = now))
        val r = send(if (h.delayed) Command.CHARGE_STOP else Command.CHARGE_START, delayedAt = time, background = true)
        logGuard(now, s, "restore", r)
        if (r.ok) saveHold(null)
    }

    /**
     * "Plan departure" is gone: deletes saved plans and their alarms. Where a plan had changed the
     * car's delayed charging, the user's own setting goes back like after the charge limit.
     * An alarm that is not found here does nothing: its receiver no longer exists.
     */
    private suspend fun retireDepartures() {
        val now = nowSec()
        for (e in db.kv().startingWith("depart:")) {
            val vid = e.key.removePrefix("depart:")
            app.plumen.domain.OldDeparture.own(e.value, now)?.let { own ->
                if (kv("limit:hold:$vid").isNullOrEmpty())
                    putKv("limit:hold:$vid", AppJson.encodeToString(LimitHold.serializer(), LimitHold(0, own.delayed, own.hour, own.minute)))
                if (vid == vehicleId) settings.update { it.copy(delayedStart = own.delayed) }
            }
            db.kv().delete(e.key)
        }
        val am = ctx.getSystemService(android.app.AlarmManager::class.java) ?: return
        for (action in listOf("app.plumen.DEPART_CHARGE", "app.plumen.DEPART_CLIMATE", "app.plumen.DEPART_FINISH")) {
            val intent = android.content.Intent(action).setClassName(ctx, "app.plumen.sync.DepartReceiver")
            android.app.PendingIntent.getBroadcast(ctx, action.hashCode(), intent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
                ?.let { am.cancel(it); it.cancel() }
        }
    }

    private suspend fun saveWatch(w: ChargeWatchState) = putKv("watch:$vehicleId", AppJson.encodeToString(ChargeWatchState.serializer(), w))

    // ---------------- commands ----------------

    /**
     * [delayedAt]: new start time (hour, minute) for delayed charging, sent with a charge command.
     * [programs]: new preconditioning programs (command JSON) for [Command.PROGRAMS]. [onStep]: Stellantis has taken the command.
     */
    suspend fun send(cmd: Command, delayedAt: Pair<Int, Int>? = null, programs: String? = null, background: Boolean = false, onStep: (String?) -> Unit = {}): CommandResult {
        val time = delayedAt?.let { (h, m) -> "PT${h}H${m}M" }
        fun applied(s: VehicleStatus) = s.let { if (time != null) it.copy(nextDelayedTime = time) else it }
            .let { if (programs != null) it.copy(programsJson = programs) else it }
        if (app.plumen.BuildConfig.BESIDE && !demo) return CommandResult(false, error = "rejected")
        if (demo) return sendDemo(cmd).also { r -> if (r.ok) _status.value = _status.value?.let(::applied) }
        val vin = vehicle?.vin ?: return CommandResult(false, error = "no_vehicle")
        val status = _status.value?.let(::applied)
        AppLog.add(LogEvent.COMMAND_SENT, AppLog.command(cmd))
        if (cmd == Command.CLIMATE_ON || cmd == Command.CLIMATE_OFF || cmd == Command.PROGRAMS) putKv("climate_command:$vehicleId", "${nowSec()};${cmd.name}")
        val r = withServices(remote.send(cmd, status, vin, background, onStep))
        if (r.ok) AppLog.add(LogEvent.COMMAND_ACCEPTED, AppLog.command(cmd))
        else if (r.underway) AppLog.add(LogEvent.COMMAND_UNDERWAY, AppLog.command(cmd))
        else AppLog.add(LogEvent.COMMAND_FAILED, AppLog.command(cmd), when (r.error) {
            "no_answer" -> LogText.NO_ANSWER.arg; "not_ready" -> LogText.NOT_READY.arg; "limit" -> LogText.COMMAND_LIMIT.arg; "rejected" -> LogText.REJECTED.arg
            else -> listOfNotNull(r.code, r.detail ?: r.reason ?: r.error).joinToString(" · ")
        })
        // Only the command and its outcome: the request itself holds a token.
        keepRaw(RawKind.COMMANDS, vehicleId, buildJsonObject {
            put("command", cmd.name); time?.let { put("startTime", it) }
            put("accepted", r.ok); put("code", r.code); put("error", r.error); r.detail?.let { put("detail", it) }; r.reason?.let { put("reason", it) }
        }, nowSec())
        if (r.ok) {
            val before = _status.value
            _status.value = _status.value?.let(::applied)
            _status.value?.let { logPrograms(before, it) }
            when (cmd) {
                Command.LOCK -> _status.value = _status.value?.copy(doorsLocked = true)
                Command.UNLOCK -> _status.value = _status.value?.copy(doorsLocked = false)
                else -> Unit
            }
        }
        // A function the car does not have says nothing about remote control itself.
        // Still under way is no failure: the car may have done it.
        if (r.ok || !r.notSupported && !r.underway) keepFault(r.takeIf { !it.ok }?.let { report(cmd, it) }, r.ok)
        putKv("last_command", "${nowSec()};${cmd.name};${r.ok};${r.detail ?: listOfNotNull(r.error, r.code?.takeIf { !r.ok }?.let { "code $it" }, r.reason).joinToString(" · ")}")
        return r
    }

    private val CHARGES_SINCE = "charges:since"
    private val FAULT = "command:fault"
    private val _commandFault = MutableStateFlow<CommandReport?>(null)
    /** The last command when it failed; null again as soon as one works. */
    val commandFault: StateFlow<CommandReport?> = _commandFault.asStateFlow()

    private val FAULT_SEEN = "command:fault_seen"
    private val _faultSeen = MutableStateFlow<Long?>(null)
    /** Which failure ([CommandReport.atMs]) was put away on the vehicle page. The report itself stays, Settings still shows it. */
    val faultSeen: StateFlow<Long?> = _faultSeen.asStateFlow()

    suspend fun seeFault(f: CommandReport) {
        _faultSeen.value = f.atMs
        putKv(FAULT_SEEN, f.atMs.toString())
    }

    private fun report(cmd: Command, r: CommandResult): CommandReport? =
        CommandProblem.of(r)?.let { CommandReport(cmd, r.steps.firstOrNull()?.atMs ?: System.currentTimeMillis(), it, r.steps, auth.brand.label) }

    /** The server lets the app in but not listen for answers: with no remote service in the car's rights, that is most likely why. */
    private suspend fun withServices(r: CommandResult): CommandResult =
        if (!r.ok && CommandProblem.isListeningRefused(r.detail) && withoutRemote()) r.copy(noServices = true) else r

    private suspend fun keepFault(f: CommandReport?, worked: Boolean) {
        if (f == null && !worked) return // nothing was sent
        _commandFault.value = f
        putKv(FAULT, f?.let { AppJson.encodeToString(CommandReport.serializer(), it) }.orEmpty())
    }

    /** After the set-up: connects to the command server without sending a command. Returns what went wrong, or null when it works. */
    suspend fun checkRemote(again: Boolean = false): CommandReport? {
        val r = withServices(if (again) remote.checkAgain() else remote.check())
        val f = if (r.ok) null else CommandReport(null, r.steps.first().atMs, CommandProblem.of(r) ?: CommandProblem.CONNECTION, r.steps, auth.brand.label)
        AppLog.add(if (f == null) LogEvent.REMOTE_CHECKED else LogEvent.REMOTE_CHECK_FAILED, r.detail ?: r.error)
        keepFault(f, worked = true)
        return f
    }

    /** The car shows the last command although Stellantis never sent the final answer. */
    suspend fun confirmedByCar(cmd: Command, lastAnswer: String?, seconds: Long) {
        keepRaw(RawKind.COMMANDS, vehicleId, buildJsonObject {
            put("command", cmd.name); put("accepted", true); put("shownByCar", true); put("lastAnswer", lastAnswer); put("seconds", seconds)
        }, nowSec())
        AppLog.add(LogEvent.COMMAND_ACCEPTED, AppLog.command(cmd))
        keepFault(null, worked = true)
        putKv("last_command", "${nowSec()};${cmd.name};true;")
    }

    private suspend fun loadFault() {
        val f = kv(FAULT)?.takeIf { it.isNotEmpty() }?.let { decode(CommandReport.serializer(), it) }
        val stale = f != null && (f.onlyInterim || f.onlyThisCommand)
        if (f?.onlyThisCommand == true) remote.forgetRefusal()
        if (stale) putKv(FAULT, "")
        _faultSeen.value = kv(FAULT_SEEN)?.toLongOrNull()
        _commandFault.value = f?.takeIf { !stale }
    }

    // ---------------- key/value helpers ----------------

    /** A stored value; null when it cannot be read. */
    private fun <T> decode(type: kotlinx.serialization.DeserializationStrategy<T>, text: String): T? = runCatching { AppJson.decodeFromString(type, text) }.getOrNull()

    /** Battery level at each poll during a charge ("ts:soc;ts:soc…"), for the charge curve. */
    private suspend fun addChargeSample(startTs: Long, ts: Long, soc: Double?, charging: Boolean) {
        if (soc == null) return
        // Whether it charged at each of them, kept with the charge because the log only knows the last days.
        val said = socLog().filter { it.ts in startTs..ts }.associate { it.ts to it.charging } +
            app.plumen.domain.ChargeSections.decode(kv("charging:$vehicleId:$startTs")) + (ts to charging)
        putKv("charging:$vehicleId:$startTs", app.plumen.domain.ChargeSections.encode(said))
        val key = "samples:$vehicleId:$startTs"
        val old = kv(key).orEmpty()
        val last = old.substringAfterLast(';').substringAfter(':', "").toDoubleOrNull()
        if (last != null && old.substringAfterLast(';').substringBefore(':').toLongOrNull() == ts) return
        putKv(key, (if (old.isEmpty()) "" else "$old;") + "$ts:${"%.1f".format(java.util.Locale.ROOT, soc)}")
    }

    /** The charge curve points (time, battery %) of a charge, oldest first. */
    suspend fun chargeSamples(c: app.plumen.db.Charge): List<Pair<Long, Double>> =
        kv("samples:${c.vehicleId}:${c.startTs}").orEmpty().split(';').mapNotNull {
            val t = it.substringBefore(':').toLongOrNull(); val v = it.substringAfter(':', "").toDoubleOrNull()
            if (t != null && v != null) t to v else null
        }

    /** Sections and pauses of [c]; every place that shows its charging time or average power takes the pauses from here. */
    suspend fun chargeCourse(c: app.plumen.db.Charge): app.plumen.domain.ChargeSections.Course {
        if (c.kind != "charge") return app.plumen.domain.ChargeSections.Course()
        val gain = (c.socEnd ?: 0.0) - (c.socStart ?: 0.0)
        val capacity = c.batteryKwh?.takeIf { gain >= 5 }?.let { it / gain * 100 } ?: capacityKwh
        // The energy of all sections adds up to that of the charge.
        val energy = c.kwh ?: capacity?.let { it * gain / 100 }?.takeIf { it > 0 }
        val charging = app.plumen.domain.ChargeSections.decode(kv("charging:${c.vehicleId}:${c.startTs}"))
        return app.plumen.domain.ChargeSections.course(ChargeCalc.curve(chargeSamples(c), capacity, c.dc), charging, c.chargeStartTs, c.chargeEndTs, energy, c.dc == true, running = c.endTs == null, arrived = c.socStart, left = c.socEnd)
    }

    // ---------------- my places (Home, Work, own places; kv, so they are in the backup) ----------------

    /** Saved places, Home and Work first; follows restores of a backup too. */
    val places: Flow<List<MyPlace>> =
        db.kv().observe(MyPlaces.KEY).map { MyPlaces.sorted(MyPlaces.decode(it)) }

    suspend fun savePlace(p: MyPlace) =
        putKv(MyPlaces.KEY, MyPlaces.encode(MyPlaces.put(MyPlaces.decode(kv(MyPlaces.KEY)), p)))

    suspend fun deletePlace(id: String) =
        putKv(MyPlaces.KEY, MyPlaces.encode(MyPlaces.remove(MyPlaces.decode(kv(MyPlaces.KEY)), id)))

    // ---------------- service log (own entries per car; kv, so they are in the backup) ----------------

    private val logLock = Mutex()

    /** Newest first; follows restores of a backup too. The demo car starts with two made-up entries. */
    fun serviceLog(vid: String): Flow<List<ServiceEntry>> = db.kv().observe(ServiceLog.KEY + vid).map { stored(vid, it) }

    private fun stored(vid: String, json: String?) =
        if (json == null && vid == DemoData.VEHICLE_ID) DemoData.serviceLog(java.time.LocalDate.now(Stats.zone)) else ServiceLog.sorted(ServiceLog.decode(json))

    private suspend fun changeLog(vid: String, change: (List<ServiceEntry>) -> List<ServiceEntry>) = logLock.withLock {
        val key = ServiceLog.KEY + vid
        val now = kv(key)
        if (ServiceLog.readable(now)) putKv(key, ServiceLog.encode(change(stored(vid, now))))
    }

    suspend fun saveService(vid: String, e: ServiceEntry) = changeLog(vid) { ServiceLog.put(it, e.copy(changed = nowSec())) }
    suspend fun deleteService(vid: String, id: String) = changeLog(vid) { ServiceLog.remove(it, id) }

    /** The car's service counter was set back, and nobody answered yet. */
    fun serviceReset(vid: String): Flow<ServiceReset.Found?> = db.kv().observe(ServiceReset.KEY + vid).map { ServiceReset.decode(it) }

    suspend fun answerServiceReset(vid: String) {
        val key = ServiceReset.KEY + vid
        ServiceReset.decode(kv(key))?.let { putKv(key, ServiceReset.encode(it.copy(answered = true))) }
    }

    /** "Remind me again" of the service logs: once per entry, 30 days before. Needs no answer from the car. */
    suspend fun remindService() {
        if (demo || !settings.value.notifyService) return
        val today = java.time.LocalDate.now(Stats.zone)
        for (row in db.kv().startingWith(ServiceLog.KEY)) {
            val vid = row.key.removePrefix(ServiceLog.KEY)
            if (vid == DemoData.VEHICLE_ID) continue
            val all = ServiceLog.decode(row.value)
            val car = _vehicles.value.takeIf { it.size > 1 }?.firstOrNull { it.id == vid }?.label
            for (e in ServiceLog.toRemind(all, today)) {
                val due = e.due ?: continue
                val what = ServiceLog.open(e, all).joinToString(", ") { ctx.getString(it.label) }
                val text = ctx.getString(R.string.svc_notif_text, what, app.plumen.ui.Fmt.monthYear(due))
                Notifier.show(ctx, Notifier.CH_SERVICE, 10_000 + (e.id.hashCode() and 0xfff), ctx.getString(R.string.svc_notif_title), listOfNotNull(car, text).joinToString(" · "))
                changeLog(vid) { l -> l.map { if (it.id == e.id) it.copy(reminded = due.toString()) else it } }
            }
        }
    }

    /** The car's connected services are known and hold nothing for remote control. */
    suspend fun withoutRemote(): Boolean = app.plumen.domain.CarRights.withoutRemote(kv("raw:rights:$vehicleId"))

    suspend fun kv(key: String): String? = db.kv().get(key)
    suspend fun putKv(key: String, value: String) = db.kv().put(KeyValue(key, value, nowSec()))

    // ---------------- demo mode ----------------

    /** Switches to the sample vehicle; seeds the sample trips and charges once. */
    suspend fun enterDemo() = lock.withLock {
        // Store all sample data in one transaction first, then switch: the screens see the complete
        // data set at once instead of a few hundred half-finished updates.
        if (db.trips().all(DemoData.VEHICLE_ID).isEmpty()) {
            val h = DemoData.history(Stats.zone, java.time.LocalDate.now(Stats.zone), settings.value.electricityPrice)
            db.withTransaction {
                h.trips.forEach { db.trips().insert(it) }
                h.charges.forEach { db.charges().insert(it) }
                putKv("demo:soc", h.soc.toString()); putKv("demo:odo", h.odometer.toString())
            }
        }
        applyDemo()
        settings.update { it.copy(demo = true, selectedVehicleId = DemoData.VEHICLE_ID) }
        updateCapacity()
        putKv("climate_quiet:$vehicleId", ""); loadClimateQuiet()
    }

    /** Back to the real account (the sample data stays stored under its own vehicle id). */
    suspend fun exitDemo() = lock.withLock {
        settings.update { it.copy(demo = false, selectedVehicleId = "") }
        _status.value = null; _maintenance.value = null; _capacity.value = null
        _vehicles.value = kv("vehicles")?.let { decode(ListSerializer(StoredVehicle.serializer()), it) }.orEmpty()
        _vehicles.value.firstOrNull()?.let { select(it.id) }
        // Started in the demo, [load] did not get this far.
        _loaded.value = true
    }

    private suspend fun applyDemo() {
        val now = nowSec()
        val soc = kv("demo:soc")?.toDoubleOrNull() ?: 64.0
        val odo = kv("demo:odo")?.toDoubleOrNull() ?: 23_480.0
        _vehicles.value = listOf(DemoData.vehicle)
        _status.value = DemoData.status(now, soc, charging = false, plugged = true, climate = false, odometer = odo).copy(doorsLocked = true)
        _maintenance.value = DemoData.maintenance(now)
    }

    private suspend fun sendDemo(cmd: Command): CommandResult {
        kotlinx.coroutines.delay(1500)
        val s = _status.value ?: return CommandResult(false, error = "not_ready")
        _status.value = DemoData.after(cmd, s, nowSec())
        return CommandResult(true, "0")
    }
}

/** Seconds in which a check uses the status that was just read. */
private const val JUST_READ = 20L
