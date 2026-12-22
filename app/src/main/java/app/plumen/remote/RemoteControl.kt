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

    /** Enrolment steps 1 and 2: remember the customer number and have the SMS code sent. */
    suspend fun requestSms() = withContext(Dispatchers.IO) {
        store.put(SecureStore.CUSTOMER_ID, fetchCustomerId())
        api.requestSmsCode()
    }

    /** Enrolment steps 3–6. Throws with a readable message when anything fails. */
    suspend fun activate(sms: String, pin: String) {
        require(SMS_PATTERN.matches(sms)) { "The SMS code must be 4 to 12 letters or digits" }
        require(PIN_PATTERN.matches(pin)) { "The PIN must be exactly 4 digits" }
        mutex.withLock {
            withContext(Dispatchers.IO) {
                if (store.get(SecureStore.CUSTOMER_ID) == null) store.put(SecureStore.CUSTOMER_ID, fetchCustomerId())
                val state = try {
                    authenticator.activate(sms, pin)
                } catch (e: AuthenticatorRejectedException) {
                    throw IllegalStateException("Activation refused (${e.message})", e)
                }
                store.put(SecureStore.OTP_STATE, AppJson.encodeToString(AuthenticatorState.serializer(), state))
                store.clear(SecureStore.REMOTE_REJECTED, SecureStore.MQTT, SecureStore.CODE_FALLBACK_AT, SecureStore.CODE_FAILED_AT)
                link.closeNow()
                try {
                    tokens.token(force = true)
                } catch (e: CodeLimitException) {
                    throw IllegalStateException("Daily limit of one-time codes reached", e)
                } catch (e: RemoteRejectedException) {
                    throw IllegalStateException("Remote access token refused (${e.message})", e)
                }
            }
        }
    }

    /** Deletes the authenticator state, cached tokens and the rejected marker; closes MQTT. */
    fun reset() {
        store.clear(SecureStore.OTP_STATE, SecureStore.MQTT, SecureStore.REMOTE_REJECTED)
        link.closeInBackground()
    }

    fun disconnect() = link.closeInBackground()

    /** [background]: sent by the app itself (charge guard), not by the user. */
    suspend fun send(cmd: Command, status: VehicleStatus?, vin: String, background: Boolean = false): CommandResult = mutex.withLock {
        val steps = mutableListOf(StepAt(ReportStep.STARTED, System.currentTimeMillis()))
        val note = { s: ReportStep, detail: String? -> steps += StepAt(s, System.currentTimeMillis(), detail) }
        val r = run(cmd, status, vin, background, note)
        CommandProblem.lastStep(r)?.let { note(it, r.detail ?: r.code?.takeIf { c -> c != "0" }?.let { c -> "code $c" }) }
        r.copy(steps = steps)
    }

    private suspend fun run(cmd: Command, status: VehicleStatus?, vin: String, background: Boolean, note: (ReportStep, String?) -> Unit): CommandResult {
        return withContext(Dispatchers.IO) {
            when (block) {
                RemoteBlock.NONE -> Unit
                RemoteBlock.REJECTED -> return@withContext CommandResult(false, error = "rejected")
                else -> return@withContext CommandResult(false, error = "not_ready")
            }
            val customer = store.get(SecureStore.CUSTOMER_ID) ?: return@withContext CommandResult(false, error = "not_ready")
            try {
                exchange(cmd, status, vin, customer, background, note)
            } catch (e: CancellationException) {
                throw e
            } catch (_: CodeLimitException) {
                CommandResult(false, error = "limit")
            } catch (_: RemoteRejectedException) {
                CommandResult(false, error = "rejected")
            } catch (e: IOException) {
                CommandResult(false, error = "network", detail = RemoteFault.describe(e))
            } catch (e: Exception) {
                CommandResult(false, error = "failed", detail = RemoteFault.describe(e))
            }
        }
    }

    // ---------------------------------------------------------------- internals

    private suspend fun fetchCustomerId(): String =
        api.customerId()?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("No customer number for this account")

    private suspend fun exchange(cmd: Command, status: VehicleStatus?, vin: String, customer: String, background: Boolean, note: (ReportStep, String?) -> Unit): CommandResult =
        CommandExchange(
            token = { force ->
                tokens.token(force, background).also { if (it.fresh) link.closeNow() } // the open connection uses the old password
            },
            request = { token ->
                val now = Instant.now()
                val cid = UUID.randomUUID().toString().replace("-", "") + STAMP.format(now)
                link.request(customer, token, cmd.service, cid, buildRequest(cmd, status, vin, customer, token, cid, now)) { note(ReportStep.SENT, null) }
            },
            close = { link.closeNow() },
            markRejected = { tokens.markRejected() },
            mayRenew = { tokens.mayRenew() },
            note = note,
        ).run()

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

        /** Hour and minute of the next delayed charge ("PT22H30M" → 22, 30); 23:00 when unknown. */
        /** True only for a real start time; the car sends "PT0S" (00:00) when nothing is set. */
        fun hasDelayedTime(status: VehicleStatus?): Boolean = (isoDurationSeconds(status?.nextDelayedTime) ?: 0L) > 0L

        /** The delayed start time; 23:00 is suggested while the car has none. */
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
