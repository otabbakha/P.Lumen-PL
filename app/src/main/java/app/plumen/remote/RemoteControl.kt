/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import app.plumen.api.LoginState
import app.plumen.api.StellantisApi
import app.plumen.api.StellantisAuth
import app.plumen.core.AppJson
import app.plumen.core.isoDurationSeconds
import app.plumen.data.SecureStore
import app.plumen.domain.VehicleStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Remote control of the vehicle: enrolment of the authenticator, remote access tokens and
 * commands over MQTT. Commands are serialised; all blocking work runs on [Dispatchers.IO].
 */
class RemoteControl(
    private val auth: StellantisAuth,
    private val api: StellantisApi,
    private val store: SecureStore,
    http: OkHttpClient,
) {
    private val authenticator = Authenticator(http)
    private val tokens = TokenProvider(api, store, authenticator)
    private val link = MqttLink()
    private val mutex = Mutex()

    val block: RemoteBlock
        get() = when {
            auth.state != LoginState.OK -> RemoteBlock.NOT_CONNECTED
            store.get(SecureStore.REMOTE_REJECTED) != null -> RemoteBlock.REJECTED
            store.get(SecureStore.OTP_STATE) == null || store.get(SecureStore.CUSTOMER_ID) == null -> RemoteBlock.NOT_SET_UP
            else -> RemoteBlock.NONE
        }

    /** For the problem report: whether the last connection could ask for smaller packets. */
    val smallPackets: Boolean? get() = SmallSegments.applied

    val codesToday: Int get() = tokens.codesToday

    /** For the problem report: how the last one-time code was made, also when it worked. */
    val lastCode: String? get() = tokens.lastCode

    /** For the problem report: whether the set-up kept on this phone is complete; sends nothing. */
    val setupSummary: String?
        get() = store.get(SecureStore.OTP_STATE)?.let { raw ->
            runCatching { AppJson.decodeFromString(AuthenticatorState.serializer(), raw).summary }.getOrDefault("unreadable")
        }

    /** Enrolment steps 1 and 2: remember the customer number and have the SMS code sent. */
    suspend fun requestSms() = withContext(Dispatchers.IO) {
        // A second set-up would end the one of the usual P.Lumen on the same phone.
        check(!app.plumen.BuildConfig.BESIDE) { "Not in this version" }
        requireCode()
        store.put(SecureStore.CUSTOMER_ID, fetchCustomerId())
        api.requestSmsCode()
    }

    /** Stellantis has no customer number for the account: without one there is no remote control. */
    class NoCustomerException : IllegalStateException("No customer number for this account")

    /**
     * A new set-up needs a one-time code for its first access. Without one left today it would only
     * replace an access that may still work.
     */
    private fun requireCode() { if (codesToday >= TokenProvider.DAILY_CODES) throw CodeLimitException() }

    /**
     * Enrolment steps 3–5. Throws [CodeLimitException] before anything is changed when no one-time code is left today, and [AuthenticatorRejectedException] when the SMS code or the PIN is
     * refused; an earlier set-up then stays as it was. [check] has to follow.
     */
    suspend fun activate(sms: String, pin: String) {
        if (!SMS_PATTERN.matches(sms) || !PIN_PATTERN.matches(pin)) throw AuthenticatorRejectedException("format", AuthenticatorRejectedException.Reason.WRONG)
        mutex.withLock {
            requireCode()
            withContext(Dispatchers.IO) {
                if (store.get(SecureStore.CUSTOMER_ID) == null) store.put(SecureStore.CUSTOMER_ID, fetchCustomerId())
                val state = authenticator.activate(sms, pin)
                store.put(SecureStore.OTP_STATE, AppJson.encodeToString(AuthenticatorState.serializer(), state))
                store.clear(SecureStore.REMOTE_REJECTED, SecureStore.REMOTE_CHECKED, SecureStore.MQTT, SecureStore.CODE_FALLBACK_AT, SecureStore.CODE_FAILED_AT)
                link.closeNow()
            }
        }
    }

    /** Whether a connection check or a command has worked since the set-up. */
    val checked: Boolean get() = store.get(SecureStore.REMOTE_CHECKED) != null

    /**
     * Enrolment step 6 and the proof that it works: gets the remote access, connects to the command
     * server and subscribes. Sends no command, so nothing happens at the car.
     */
    suspend fun check(): CommandResult = mutex.withLock {
        val start = StepAt(ReportStep.ACTIVATED, System.currentTimeMillis())
        val r = withContext(Dispatchers.IO) {
            guarded { customer ->
                link.check(customer, tokens.token(force = true).value)
                CommandResult(true)
            }
        }
        if (r.ok) store.put(SecureStore.REMOTE_CHECKED, "1")
        val last = CommandProblem.lastStep(r)?.takeIf { !r.ok }?.let { StepAt(it, System.currentTimeMillis(), r.detail) }
        r.copy(steps = listOfNotNull(start, last))
    }

    /** Set up on this phone, even when Stellantis refused it last time: the check can run again without a new SMS. */
    val canCheck: Boolean get() = auth.state == LoginState.OK && store.get(SecureStore.OTP_STATE) != null && store.get(SecureStore.CUSTOMER_ID) != null

    /** The check once more with the set-up as it is; at most one one-time code. */
    suspend fun checkAgain(): CommandResult {
        val refused = store.get(SecureStore.REMOTE_REJECTED)
        store.clear(SecureStore.REMOTE_REJECTED)
        // Without a code left nothing was tried, so the refusal still stands.
        return check().also { if (it.error == "limit") store.put(SecureStore.REMOTE_REJECTED, refused) }
    }

    /** Takes back a refusal that an older version noted although only one command was refused ([CommandReport.onlyThisCommand]). */
    fun forgetRefusal() = store.clear(SecureStore.REMOTE_REJECTED)

    /** Keeps the remote access from running out while nobody uses it. Sends nothing to the car and uses no one-time code. */
    suspend fun keepAlive() {
        if (block != RemoteBlock.NONE) return
        mutex.withLock { if (tokens.keepAlive()) link.closeNow() }
    }

    /** Deletes the authenticator state, cached tokens and the rejected marker; closes MQTT. */
    fun reset() {
        store.clear(SecureStore.OTP_STATE, SecureStore.MQTT, SecureStore.REMOTE_REJECTED, SecureStore.REMOTE_CHECKED, SecureStore.CODE_NOTE)
        link.closeInBackground()
    }

    fun disconnect() = link.closeInBackground()

    /** [background]: sent by the app itself (charge guard), not by the user. [onStep]: Stellantis has taken the command; gets the answer, such as "code 903". */
    suspend fun send(cmd: Command, status: VehicleStatus?, vin: String, background: Boolean = false, onStep: (String?) -> Unit = {}): CommandResult = mutex.withLock {
        val steps = mutableListOf(StepAt(ReportStep.STARTED, System.currentTimeMillis()))
        val note = { s: ReportStep, detail: String? ->
            steps += StepAt(s, System.currentTimeMillis(), detail)
            if (s in ReportStep.TAKEN) onStep(detail)
        }
        val r = run(cmd, status, vin, background, note)
        if (r.ok) store.put(SecureStore.REMOTE_CHECKED, "1")
        CommandProblem.lastStep(r)?.let { note(it, r.detail ?: r.code?.takeIf { c -> c != "0" && !r.underway }?.let { c -> listOfNotNull("code $c", r.reason).joinToString(" · ") }) }
        r.copy(steps = steps)
    }

    private suspend fun run(cmd: Command, status: VehicleStatus?, vin: String, background: Boolean, note: (ReportStep, String?) -> Unit): CommandResult =
        withContext(Dispatchers.IO) { guarded { customer -> exchange(cmd, status, vin, customer, background, note) } }

    /** Runs [work] with the customer number when remote control is set up; what goes wrong becomes a result. */
    private suspend fun guarded(work: suspend (String) -> CommandResult): CommandResult {
        when (block) {
            RemoteBlock.NONE -> Unit
            RemoteBlock.REJECTED -> return CommandResult(false, error = "rejected")
            else -> return CommandResult(false, error = "not_ready")
        }
        val customer = store.get(SecureStore.CUSTOMER_ID) ?: return CommandResult(false, error = "not_ready")
        return try {
            work(customer)
        } catch (e: CancellationException) {
            throw e
        } catch (_: CodeLimitException) {
            CommandResult(false, error = "limit")
        } catch (e: RemoteRejectedException) {
            CommandResult(false, error = "rejected", detail = e.message)
        } catch (e: IOException) {
            CommandResult(false, error = "network", detail = RemoteFault.describe(e))
        } catch (e: Exception) {
            CommandResult(false, error = "failed", detail = RemoteFault.describe(e))
        }
    }

    // ---------------------------------------------------------------- internals

    private suspend fun fetchCustomerId(): String =
        api.customerId()?.takeIf { it.isNotBlank() } ?: throw NoCustomerException()

    private suspend fun exchange(cmd: Command, status: VehicleStatus?, vin: String, customer: String, background: Boolean, note: (ReportStep, String?) -> Unit): CommandResult {
        var reason: String? = null
        val r = CommandExchange(
            token = { force ->
                tokens.token(force, background).also { if (it.fresh) link.closeNow() } // the open connection uses the old password
            },
            request = { token ->
                val now = Instant.now()
                val cid = UUID.randomUUID().toString().replace("-", "") + STAMP.format(now)
                link.request(customer, token, cmd.service, cid, buildRequest(cmd, status, vin, customer, token, cid, now),
                    if (background) AnswerWait.BACKGROUND else AnswerWait.USER, onStep = { note(ReportStep.of(it), "code $it") }, onSent = { note(ReportStep.SENT, null) }, onReason = { reason = it })
            },
            close = { link.closeNow() },
            mayRenew = { tokens.mayRenew() },
            note = note,
        ).run()
        return if (r.ok || r.code == null) r else r.copy(reason = reason)
    }

    internal companion object {
        val SMS_PATTERN = Regex("[A-Za-z0-9]{4,12}")
        val PIN_PATTERN = Regex("[0-9]{4}")

        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(ZoneOffset.UTC)
        val REQ_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

        fun errorFor(code: String): String = when (code) {
            "300" -> "refused"
            "500" -> "vehicle_error"
            "113" -> "unknown_vehicle"
            else -> "failed"
        }

        /** Four empty preconditioning programs, sent when the vehicle's programs are unknown. */
        fun emptyPrograms(): JsonObject = buildJsonObject {
            for (i in 1..4) {
                put("program$i", buildJsonObject {
                    put("day", JsonArray(List(7) { JsonPrimitive(0) }))
                    put("hour", 34)
                    put("minute", 7)
                    put("on", 0)
                })
            }
        }

        fun programsOf(status: VehicleStatus?): JsonElement =
            status?.programsJson
                ?.let { runCatching { AppJson.parseToJsonElement(it) }.getOrNull() }
                ?.takeIf { it is JsonObject && it.isNotEmpty() }
                ?: emptyPrograms()

        /** True only for a real start time; the car sends "PT0S" (00:00) when nothing is set. */
        fun hasDelayedTime(status: VehicleStatus?): Boolean = (isoDurationSeconds(status?.nextDelayedTime) ?: 0L) > 0L

        /** The delayed start time ("PT22H30M" → 22, 30); 23:00 is suggested while the car has none. */
        fun delayedTime(status: VehicleStatus?): Pair<Int, Int> {
            val s = isoDurationSeconds(status?.nextDelayedTime)?.takeIf { it > 0L } ?: return 23 to 0
            return (s / 3600).toInt() to ((s % 3600) / 60).toInt()
        }

        fun parameters(cmd: Command, status: VehicleStatus?): JsonObject = when (cmd) {
            Command.CLIMATE_ON, Command.CLIMATE_OFF -> buildJsonObject {
                put("asap", if (cmd == Command.CLIMATE_ON) "activate" else "deactivate")
                put("programs", programsOf(status))
            }
            Command.CHARGE_START, Command.CHARGE_STOP -> {
                val (h, m) = delayedTime(status)
                buildJsonObject {
                    put("program", buildJsonObject { put("hour", h); put("minute", m) })
                    put("type", if (cmd == Command.CHARGE_START) "immediate" else "delayed")
                }
            }
            Command.WAKE -> buildJsonObject { put("action", "state") }
            Command.PROGRAMS -> buildJsonObject {
                put("asap", if (status?.preconditioning == true) "activate" else "deactivate")
                put("programs", programsOf(status))
            }
            Command.HORN -> buildJsonObject { put("nb_horn", 2); put("action", "activate") }
            Command.LIGHTS -> buildJsonObject { put("duration", 10); put("action", "activate") }
            Command.LOCK -> buildJsonObject { put("action", "lock") }
            Command.UNLOCK -> buildJsonObject { put("action", "unlock") }
        }

        fun buildRequest(
            cmd: Command, status: VehicleStatus?, vin: String, customer: String,
            token: String, correlationId: String, now: Instant,
        ): String = buildJsonObject {
            put("access_token", token)
            put("customer_id", customer)
            put("correlation_id", correlationId)
            put("req_date", REQ_DATE.format(now))
            put("vin", vin)
            put("req_parameters", parameters(cmd, status))
        }.toString()
    }
}
