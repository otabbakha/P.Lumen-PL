/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import app.plumen.api.HttpResult
import app.plumen.api.StellantisApi
import app.plumen.core.AppJson
import app.plumen.core.str
import app.plumen.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.net.InetAddress
import java.net.Socket
import java.security.SecureRandom
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLSocketFactory

/** One-time codes that Stellantis gives per day. */
const val DAILY_CODES = 6

/** Daily one-time-code budget is used up. */
class CodeLimitException : Exception("limit")

/** Stellantis refused the enrolment or the tokens. [message]: step and technical reason, shown in the details. */
class RemoteRejectedException(message: String) : Exception(message)

/** Known explanations next to an error name. Any other text is left out: it could repeat something secret. */
private val KNOWN_TEXTS = listOf("grant is invalid", "The provided access grant is invalid, expired, or revoked.")

/** Status and the error name of an answer, such as "HTTP 400 · invalid_grant"; of its text only [KNOWN_TEXTS]. */
internal fun refusal(code: Int, error: String?, text: String? = null): String =
    listOfNotNull(
        "HTTP $code",
        error?.takeIf { Regex("[a-z_]{3,40}|[0-9]{3,6}").matches(it) },
        KNOWN_TEXTS.firstOrNull { it.trimEnd('.').equals(text?.trim()?.trimEnd('.'), ignoreCase = true) },
    ).joinToString(" · ")

private fun refusal(r: HttpResult) = refusal(r.code, r.obj?.str("error") ?: r.obj?.str("code"), r.obj?.str("error_description"))

/** The reason of a refused one-time code with how it was made: tells an unusable code from an account that is refused. */
internal fun codeRefusal(refusal: String, note: String, triesToday: Int, renewed: Boolean): String =
    listOfNotNull("one-time sign-in: $refusal", note, "try $triesToday of ${TokenProvider.DAILY_CODES} today", if (renewed) "account sign-in renewed" else null).joinToString(" · ")

/** Cached remote access token and refresh token (epoch seconds), stored as JSON under [SecureStore.MQTT]. */
@Serializable
internal data class TokenCache(
    val access: String? = null,
    val accessUntil: Long = 0,
    val refresh: String? = null,
    val refreshUntil: Long = 0,
) {
    /**
     * Whether the refresh token should be used now so that it does not run out. Other clients have seen it
     * refused after about a day, and then only a new one-time code helps.
     */
    fun renewalDue(now: Long): Boolean = refresh != null && now < refreshUntil && now >= refreshUntil - TokenProvider.REFRESH_LIFETIME + RENEW_EVERY

    companion object {
        const val RENEW_EVERY = 8 * 3600L
    }
}

/**
 * Decides when a one-time code may be used, so that a night of server errors does not take all
 * [TokenProvider.DAILY_CODES] of them. The times are stored: background jobs often run in a new process.
 */
internal class CodeBudget(private val usedToday: Int, private val fallbackAt: Long, private val failedAt: Long, private val now: Long) {
    private fun recent(at: Long) = now - at in 0 until PAUSE

    /** Not again for a while after a code brought a server error. */
    fun allowsCode(): Boolean = !recent(failedAt)

    /**
     * A code although the refresh token was not refused, only answered with a server error: once per
     * [PAUSE] whether it helps or not, and in the background only while [RESERVE] codes stay left.
     */
    fun allowsFallback(background: Boolean): Boolean =
        allowsCode() && !recent(fallbackAt) && (!background || TokenProvider.DAILY_CODES - usedToday > RESERVE)

    companion object {
        const val PAUSE = 1800L
        const val RESERVE = 2
    }
}

/** A remote access token; [fresh] is true when it was just issued (MQTT must reconnect). */
internal class RemoteToken(val value: String, val fresh: Boolean)

/**
 * Obtains remote access tokens (spec section 4): cache → refresh token → new one-time code.
 * Keeps the daily code counter and writes the "rejected" marker.
 */
internal class TokenProvider(
    private val api: StellantisApi,
    private val store: SecureStore,
    private val authenticator: Authenticator,
) {
    val codesToday: Int
        get() = if (store.getLong(SecureStore.OTP_DAY) == today()) store.getLong(SecureStore.OTP_COUNT).toInt() else 0

    /** How the last one-time code was made, without anything secret; for the problem report. */
    val lastCode: String? get() = store.get(SecureStore.CODE_NOTE)

    fun markRejected() = store.put(SecureStore.REMOTE_REJECTED, "1")

    /** False shortly after a new token: when the broker is down, more tokens do not help. */
    fun mayRenew(): Boolean = nowSec() - store.getLong(SecureStore.MQTT_RENEWED_AT) !in 0 until RENEW_PAUSE

    /** [background]: no user is waiting, so some one-time codes are left for them (see [CodeBudget]). */
    suspend fun token(force: Boolean, background: Boolean = false): RemoteToken = withContext(Dispatchers.IO) {
        val now = nowSec()
        var cache = load()
        val cached = cache.access
        if (!force && cached != null && now < cache.accessUntil) return@withContext RemoteToken(cached, false)

        val refresh = cache.refresh
        if (refresh != null && now < cache.refreshUntil) {
            val body = buildJsonObject { put("grant_type", "refresh_token"); put("refresh_token", refresh) }.toString()
            val r = remoteStep("sign-in") { api.remoteAccessToken(body) }.result
            accept(r.code, r.obj?.str("access_token"), r.obj?.str("expires_in"), r.obj?.str("refresh_token"), cache)
                ?.let { return@withContext RemoteToken(it, true) }
            if (r.code in REJECT_CODES) {
                // The refresh token is no longer accepted: forget it and fall back to a one-time code.
                cache = cache.copy(refresh = null, refreshUntil = 0)
                save(cache)
            } else if (r.code in BUSY_CODES || !budget().allowsFallback(background)) {
                throw RemoteFault("sign-in", refusal(r))
            } else {
                // Any other answer: the server does not take this refresh token now, a one-time code may still work.
                store.putLong(SecureStore.CODE_FALLBACK_AT, nowSec())
            }
        }

        if (!budget().allowsCode()) throw RemoteFault("one-time access", "paused after a server error")
        val made = remoteStep("one-time access") { newCode() }
        val body = buildJsonObject { put("grant_type", "password"); put("password", made.code) }.toString()
        val answer = remoteStep("one-time sign-in") { api.remoteAccessToken(body) }
        val r = answer.result
        accept(r.code, r.obj?.str("access_token"), r.obj?.str("expires_in"), r.obj?.str("refresh_token"), cache)
            ?.let { return@withContext RemoteToken(it, true) }
        if (r.code in REJECT_CODES) {
            markRejected()
            throw RemoteRejectedException(codeRefusal(refusal(r), made.note, codesToday, answer.renewed))
        }
        store.putLong(SecureStore.CODE_FAILED_AT, nowSec())
        throw RemoteFault("one-time sign-in", refusal(r))
    }

    /**
     * Uses the refresh token before it runs out, never a one-time code. True when there is a new
     * access token (MQTT must reconnect).
     */
    suspend fun keepAlive(): Boolean = withContext(Dispatchers.IO) {
        val cache = load()
        if (!cache.renewalDue(nowSec())) return@withContext false
        val body = buildJsonObject { put("grant_type", "refresh_token"); put("refresh_token", cache.refresh) }.toString()
        val r = api.remoteAccessToken(body).result
        if (accept(r.code, r.obj?.str("access_token"), r.obj?.str("expires_in"), r.obj?.str("refresh_token"), cache) != null) return@withContext true
        // A 403 can come from something in front of the server and says nothing about the token: tried again next time.
        if (r.code in REJECT_CODES && r.code != 403) save(cache.copy(refresh = null, refreshUntil = 0))
        false
    }

    /** Stores a successful answer and returns its access token, or null when it was no success. */
    private fun accept(code: Int, access: String?, expiresIn: String?, refresh: String?, old: TokenCache): String? {
        if (code !in 200..299 || access.isNullOrEmpty()) return null
        val now = nowSec()
        store.putLong(SecureStore.MQTT_RENEWED_AT, now)
        val ttl = expiresIn?.toLongOrNull() ?: 3600L
        save(
            TokenCache(
                access = access,
                accessUntil = now + ttl - 120,
                refresh = refresh?.takeIf { it.isNotEmpty() } ?: old.refresh,
                refreshUntil = if (!refresh.isNullOrEmpty()) now + REFRESH_LIFETIME else old.refreshUntil,
            )
        )
        return access
    }

    private fun budget() = CodeBudget(codesToday, store.getLong(SecureStore.CODE_FALLBACK_AT), store.getLong(SecureStore.CODE_FAILED_AT), nowSec())

    /** Generates one one-time code, persisting the authenticator state and the daily counter. */
    private suspend fun newCode(): OneTimeCode {
        if (codesToday >= DAILY_CODES) throw CodeLimitException()
        val raw = store.get(SecureStore.OTP_STATE) ?: throw RemoteRejectedException("not set up")
        val state = AppJson.decodeFromString(AuthenticatorState.serializer(), raw)
        // Codes are made from K1 and the secret; without them they can only be wrong: do not spend one.
        // K1 comes with the answer to ActionFinalize, encrypted with the local key (Authenticator.synchronise);
        // the state starts without one, so an activation that worked has always stored it.
        if (state.k1.isEmpty() || state.secVal.isEmpty()) {
            markRejected()
            throw RemoteRejectedException("set-up incomplete: missing ${state.missing.joinToString()}")
        }
        val made = try {
            authenticator.nextCode(state)
        } catch (e: AuthenticatorRejectedException) {
            markRejected()
            throw RemoteRejectedException("one-time access: ${e.code ?: e.message}")
        }
        store.put(SecureStore.OTP_STATE, AppJson.encodeToString(AuthenticatorState.serializer(), made.state))
        val day = today()
        val used = if (store.getLong(SecureStore.OTP_DAY) == day) store.getLong(SecureStore.OTP_COUNT) else 0L
        store.putLong(SecureStore.OTP_DAY, day)
        store.putLong(SecureStore.OTP_COUNT, used + 1)
        store.put(SecureStore.CODE_NOTE, made.note)
        if (made.code == null) {
            markRejected()
            throw RemoteRejectedException("one-time access: ${made.note}")
        }
        return made
    }

    private fun load(): TokenCache =
        store.get(SecureStore.MQTT)?.let { runCatching { AppJson.decodeFromString(TokenCache.serializer(), it) }.getOrNull() }
            ?: TokenCache()

    private fun save(c: TokenCache) = store.put(SecureStore.MQTT, AppJson.encodeToString(TokenCache.serializer(), c))

    private fun nowSec() = System.currentTimeMillis() / 1000
    private fun today() = LocalDate.now().toEpochDay()

    companion object {
        const val DAILY_CODES = app.plumen.remote.DAILY_CODES
        val REJECT_CODES = setOf(400, 401, 403)
        /** The server is overloaded or asks to wait: no reason to spend a one-time code. */
        val BUSY_CODES = setOf(429, 502, 503, 504)
        const val RENEW_PAUSE = 120L
        const val REFRESH_LIFETIME = 3L * 24 * 3600 - 3600
    }
}

/**
 * MQTT connection to the remote-services broker (spec section 5). One request at a time is
 * expected (the caller serialises commands); answers are matched by correlation id.
 */
internal class MqttLink {
    private var client: MqttClient? = null
    private var clientToken: String? = null
    private var usedAt = 0L

    private class Waiter(val inbox: Channel<String>, val onReason: (String?) -> Unit)
    private val waiters = ConcurrentHashMap<String, Waiter>()

    /**
     * Publishes [payload] and waits for the answer to [correlationId] (see [Answers.final]); [onReason] gets the
     * reason of each answer, before the answer itself counts;
     * throws on transport errors.
     */
    suspend fun request(customer: String, token: String, service: String, correlationId: String, payload: String, wait: AnswerWait, onStep: (String) -> Unit, onSent: () -> Unit, onReason: (String?) -> Unit): String? =
        withContext(Dispatchers.IO) {
            val c = connected(customer, token)
            val inbox = Channel<String>(Channel.UNLIMITED)
            waiters[correlationId] = Waiter(inbox, onReason)
            try {
                remoteStep("MQTT send") {
                    c.publish(TOPIC_FROM + customer + service, MqttMessage(payload.toByteArray(Charsets.UTF_8)).apply { qos = 0 })
                }
                onSent()
                Answers.final(inbox, wait, onStep)
            } finally {
                waiters.remove(correlationId)
            }
        }

    /** Connects and subscribes on a new connection, without sending anything. Throws when either is refused. */
    suspend fun check(customer: String, token: String) = withContext(Dispatchers.IO) { closeNow(); connected(customer, token); Unit }

    @Synchronized
    private fun connected(customer: String, token: String): MqttClient {
        val existing = client
        // An unused connection may be dead without the phone knowing (other network, sleep): open a new one.
        val idle = SystemClock.elapsedRealtime() - usedAt
        usedAt = SystemClock.elapsedRealtime()
        if (existing != null && existing.isConnected && clientToken == token && idle < REUSE_MS) return existing
        closeNow()
        val callback = object : MqttCallback {
            override fun connectionLost(cause: Throwable?) {
                val err = RemoteFault(RemoteFault.ANSWER, RemoteFault.reason(cause), cause)
                waiters.values.forEach { it.inbox.close(err) }
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) {
                val text = message?.payload?.toString(Charsets.UTF_8) ?: return
                val json = runCatching { AppJson.parseToJsonElement(text) }.getOrNull() ?: return
                val cid = json.str("correlation_id") ?: return
                val code = json.str("return_code") ?: json.str("process_code") ?: return
                val reason = json.str("reason")
                waiters[cid]?.run { onReason(Answers.plainReason(reason)); inbox.trySend(Answers.code(code, reason)) }
            }

            override fun deliveryComplete(token: IMqttDeliveryToken?) {}
        }
        val opts = mqttOptions(token).apply { socketFactory = SmallSegments(SSLSocketFactory.getDefault() as SSLSocketFactory) }
        val c = try {
            openMqtt(BROKER, opts, callback)
        } catch (e: Exception) {
            throw RemoteFault("MQTT connect", RemoteFault.reason(e), e)
        }
        try {
            c.subscribe(TOPIC_TO + customer + "/#", 0)
        } catch (e: Exception) {
            runCatching { c.close() }
            throw RemoteFault("MQTT subscribe", RemoteFault.reason(e), e)
        }
        client = c
        clientToken = token
        return c
    }

    /** Closes the connection on the calling thread. */
    @Synchronized
    fun closeNow() {
        val c = client ?: return
        client = null
        clientToken = null
        runCatching { if (c.isConnected) c.disconnect(1000) }
        runCatching { c.close() }
    }

    /** Detaches the connection and closes it on a background thread (safe from the main thread). */
    @Synchronized
    fun closeInBackground() {
        val c = client ?: return
        client = null
        clientToken = null
        Thread {
            runCatching { if (c.isConnected) c.disconnect(1000) }
            runCatching { c.close() }
        }.apply { isDaemon = true }.start()
    }

    companion object {
        const val BROKER = "ssl://mwa.mpsa.com:8885"
        const val USERNAME = "IMA_OAUTH_ACCESS_TOKEN"
        const val TOPIC_FROM = "psa/RemoteServices/from/cid/"
        const val TOPIC_TO = "psa/RemoteServices/to/cid/"
        const val REUSE_MS = 90_000L
    }
}

internal fun mqttOptions(token: String) = MqttConnectOptions().apply {
    mqttVersion = MqttConnectOptions.MQTT_VERSION_3_1_1
    isCleanSession = true
    keepAliveInterval = 120
    connectionTimeout = 20
    userName = MqttLink.USERNAME
    password = token.toCharArray()
}

/**
 * Opens a connection without a client id, so the broker assigns one (MQTT 3.1.1, clean session).
 * Only when the broker refuses exactly that (code 2), a second try names a random id.
 */
internal fun openMqtt(broker: String, options: MqttConnectOptions, callback: MqttCallback): MqttClient {
    fun open(id: String): MqttClient {
        val c = MqttClient(broker, id, MemoryPersistence())
        c.setCallback(callback)
        try {
            c.connect(options)
        } catch (e: Exception) {
            runCatching { c.close() }
            throw e
        }
        return c
    }
    return try {
        open("")
    } catch (e: MqttException) {
        if (e.reasonCode != MqttException.REASON_CODE_INVALID_CLIENT_ID.toInt()) throw e
        try { open(randomClientId()) } catch (second: MqttException) { throw second.apply { addSuppressed(e) } }
    }
}

/** 22 letters and digits: MQTT 3.1.1 obliges every broker to allow up to 23 of them. */
internal fun randomClientId(): String {
    val random = SecureRandom()
    return String(CharArray(22) { ID_CHARS[random.nextInt(ID_CHARS.length)] })
}

private const val ID_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

/**
 * Asks for slightly smaller TCP packets. Assumption, not proven: other clients do the same because the
 * broker seems to drop full-size packets. The connection works the same when the system refuses it.
 */
internal class SmallSegments(private val ssl: SSLSocketFactory) : SSLSocketFactory() {
    override fun createSocket(): Socket = ssl.createSocket().also { s ->
        runCatching {
            s.tcpNoDelay = true // creates the descriptor of the unconnected socket
            ParcelFileDescriptor.fromSocket(s).use { Os.setsockoptInt(it.fileDescriptor, OsConstants.IPPROTO_TCP, TCP_MAXSEG, MAX_SEGMENT) }
        }.also { applied = it.isSuccess }
    }

    override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket = ssl.createSocket(s, host, port, autoClose)
    override fun createSocket(host: String?, port: Int): Socket = ssl.createSocket(host, port)
    override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int): Socket = ssl.createSocket(host, port, local, localPort)
    override fun createSocket(host: InetAddress?, port: Int): Socket = ssl.createSocket(host, port)
    override fun createSocket(host: InetAddress?, port: Int, local: InetAddress?, localPort: Int): Socket = ssl.createSocket(host, port, local, localPort)
    override fun getDefaultCipherSuites(): Array<String> = ssl.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = ssl.supportedCipherSuites

    companion object {
        private const val TCP_MAXSEG = 2 // linux/tcp.h; not in OsConstants
        private const val MAX_SEGMENT = 1400

        /** Whether the last connection took the setting; null before the first one. For the problem report. */
        @Volatile var applied: Boolean? = null
            private set
    }
}
