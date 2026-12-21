/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import app.plumen.api.StellantisApi
import app.plumen.core.AppJson
import app.plumen.core.str
import app.plumen.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLSocketFactory

/** Daily one-time-code budget is used up. */
class CodeLimitException : Exception("limit")

/** Stellantis refused the enrolment or the tokens; a new set-up is needed. */
class RemoteRejectedException(message: String) : Exception(message)

/** Cached remote access token and refresh token (epoch seconds), stored as JSON under [SecureStore.MQTT]. */
@Serializable
internal data class TokenCache(
    val access: String? = null,
    val accessUntil: Long = 0,
    val refresh: String? = null,
    val refreshUntil: Long = 0,
)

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

    fun markRejected() = store.put(SecureStore.REMOTE_REJECTED, "1")

    fun clearCache() = store.clear(SecureStore.MQTT)

    suspend fun token(force: Boolean): RemoteToken = withContext(Dispatchers.IO) {
        val now = nowSec()
        var cache = load()
        val cached = cache.access
        if (!force && cached != null && now < cache.accessUntil) return@withContext RemoteToken(cached, false)

        val refresh = cache.refresh
        if (refresh != null && now < cache.refreshUntil) {
            val body = buildJsonObject { put("grant_type", "refresh_token"); put("refresh_token", refresh) }.toString()
            val r = api.remoteAccessToken(body)
            accept(r.code, r.obj?.str("access_token"), r.obj?.str("expires_in"), r.obj?.str("refresh_token"), cache)
                ?.let { return@withContext RemoteToken(it, true) }
            if (r.code in REJECT_CODES) {
                // The refresh token is no longer accepted: forget it and fall back to a one-time code.
                cache = cache.copy(refresh = null, refreshUntil = 0)
                save(cache)
            } else {
                throw IOException("remote token HTTP ${r.code}")
            }
        }

        val code = newCode()
        val body = buildJsonObject { put("grant_type", "password"); put("password", code) }.toString()
        val r = api.remoteAccessToken(body)
        accept(r.code, r.obj?.str("access_token"), r.obj?.str("expires_in"), r.obj?.str("refresh_token"), cache)
            ?.let { return@withContext RemoteToken(it, true) }
        if (r.code in REJECT_CODES) {
            markRejected()
            throw RemoteRejectedException("remote token HTTP ${r.code}")
        }
        throw IOException("remote token HTTP ${r.code}")
    }

    /** Stores a successful answer and returns its access token, or null when it was no success. */
    private fun accept(code: Int, access: String?, expiresIn: String?, refresh: String?, old: TokenCache): String? {
        if (code !in 200..299 || access.isNullOrEmpty()) return null
        val now = nowSec()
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

    /** Generates one one-time code, persisting the authenticator state and the daily counter. */
    private suspend fun newCode(): String {
        if (codesToday >= DAILY_CODES) throw CodeLimitException()
        val raw = store.get(SecureStore.OTP_STATE) ?: throw RemoteRejectedException("not set up")
        val state = AppJson.decodeFromString(AuthenticatorState.serializer(), raw)
        val (code, next) = try {
            authenticator.nextCode(state)
        } catch (e: AuthenticatorRejectedException) {
            markRejected()
            throw RemoteRejectedException(e.message ?: "authenticator")
        }
        store.put(SecureStore.OTP_STATE, AppJson.encodeToString(AuthenticatorState.serializer(), next))
        val day = today()
        val used = if (store.getLong(SecureStore.OTP_DAY) == day) store.getLong(SecureStore.OTP_COUNT) else 0L
        store.putLong(SecureStore.OTP_DAY, day)
        store.putLong(SecureStore.OTP_COUNT, used + 1)
        return code
    }

    private fun load(): TokenCache =
        store.get(SecureStore.MQTT)?.let { runCatching { AppJson.decodeFromString(TokenCache.serializer(), it) }.getOrNull() }
            ?: TokenCache()

    private fun save(c: TokenCache) = store.put(SecureStore.MQTT, AppJson.encodeToString(TokenCache.serializer(), c))

    private fun nowSec() = System.currentTimeMillis() / 1000
    private fun today() = LocalDate.now().toEpochDay()

    companion object {
        const val DAILY_CODES = 6
        val REJECT_CODES = setOf(400, 401, 403)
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
    private val waiters = ConcurrentHashMap<String, Channel<String>>()

    /**
     * Publishes [payload] and waits for the final return code of [correlationId].
     * Returns null when no final answer arrived in time; throws on transport errors.
     */
    suspend fun request(customer: String, token: String, service: String, correlationId: String, payload: String): String? =
        withContext(Dispatchers.IO) {
            val c = connected(customer, token)
            val inbox = Channel<String>(Channel.UNLIMITED)
            waiters[correlationId] = inbox
            try {
                c.publish(TOPIC_FROM + customer + service, MqttMessage(payload.toByteArray(Charsets.UTF_8)).apply { qos = 0 })
                withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
                    var code = inbox.receive()
                    while (code in INTERIM) code = inbox.receive()
                    code
                }
            } finally {
                waiters.remove(correlationId)
            }
        }

    @Synchronized
    private fun connected(customer: String, token: String): MqttClient {
        val existing = client
        if (existing != null && existing.isConnected && clientToken == token) return existing
        closeNow()
        val id = "pl" + UUID.randomUUID().toString().replace("-", "").take(20)
        val c = MqttClient(BROKER, id, MemoryPersistence())
        c.setCallback(object : MqttCallback {
            override fun connectionLost(cause: Throwable?) {
                val err = IOException("MQTT connection lost", cause)
                waiters.values.forEach { it.close(err) }
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) {
                val text = message?.payload?.toString(Charsets.UTF_8) ?: return
                val json = runCatching { AppJson.parseToJsonElement(text) }.getOrNull() ?: return
                val cid = json.str("correlation_id") ?: return
                val code = json.str("return_code") ?: json.str("process_code") ?: return
                waiters[cid]?.trySend(code)
            }

            override fun deliveryComplete(token: IMqttDeliveryToken?) {}
        })
        val opts = MqttConnectOptions().apply {
            mqttVersion = MqttConnectOptions.MQTT_VERSION_3_1_1
            isCleanSession = true
            keepAliveInterval = 120
            connectionTimeout = 20
            userName = USERNAME
            password = token.toCharArray()
            socketFactory = SSLSocketFactory.getDefault()
        }
        try {
            c.connect(opts)
            c.subscribe(TOPIC_TO + customer + "/#", 0)
        } catch (e: Exception) {
            runCatching { c.close() }
            throw IOException("MQTT connect failed", e)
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
        const val ANSWER_TIMEOUT_MS = 60_000L
        val INTERIM = setOf("900", "901")
    }
}
