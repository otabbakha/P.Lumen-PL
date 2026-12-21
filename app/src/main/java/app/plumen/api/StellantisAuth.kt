package app.plumen.api

import app.plumen.core.str
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Base64

enum class LoginState { NONE, OK, EXPIRED }

class AuthExpiredException : Exception("expired")

/**
 * OAuth login exactly like the official app: the user signs in on the brand's login page in the
 * browser, the page redirects to <brand scheme>://oauth2redirect/<country>?code=... (mymap:// for Peugeot), and the code is
 * exchanged for tokens here. Credentials never pass through any third-party server.
 */
class StellantisAuth(private val settings: Settings, private val store: SecureStore) {
    private val mutex = Mutex()

    val brand get() = Brands.byId(settings.value.brandId)
    /** Country actually used for the login: the chosen one if the brand serves it. */
    val country: String get() = brand.countryOrDefault(settings.value.country)
    /** Client id, secret and locale of the brand's official app in that country. */
    val login: CountryLogin get() = brand.login(settings.value.country)

    val state: LoginState
        get() = runCatching { LoginState.valueOf(store.get(SecureStore.LOGIN_STATE) ?: "NONE") }.getOrDefault(LoginState.NONE)

    val account: String get() = store.get(SecureStore.ACCOUNT).orEmpty()

    fun authorizeUrl(): String {
        val b = brand
        val q = linkedMapOf(
            "client_id" to login.clientId,
            "response_type" to "code",
            "redirect_uri" to b.redirectUri(country),
            "scope" to "openid profile email",
            "locale" to login.locale,
        )
        return b.oauthBase + "/authorize?" + q.entries.joinToString("&") { "${it.key}=${Http.enc(it.value)}" }
    }

    /** Accepts the bare code or the complete redirect address (mymap://…, mymacsdk://…). */
    fun extractCode(input: String): String? {
        val raw = input.trim()
        val m = Regex("""[?&]code=([^&#\s]+)""").find(raw)
        val code = if (m != null) java.net.URLDecoder.decode(m.groupValues[1], "UTF-8") else raw
        return code.takeIf { Regex("""[A-Za-z0-9._~\-]{8,600}""").matches(it) }
    }

    suspend fun exchangeCode(input: String) {
        val code = extractCode(input) ?: throw ApiException("code")
        val r = Http.postForm(
            brand.oauthBase + "/access_token", mapOf("Authorization" to basic()),
            mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to brand.redirectUri(country)),
        )
        if (!r.ok || !storeTokens(r)) throw ApiException("login", r.code)
        store.put(SecureStore.ACCOUNT, maskedEmail(r.obj.str("id_token")))
        store.put(SecureStore.LOGIN_STATE, LoginState.OK.name)
    }

    /** A valid access token; refreshes on its own. Throws [AuthExpiredException] when Stellantis rejects the refresh token. */
    suspend fun accessToken(forceRefresh: Boolean = false): String = mutex.withLock {
        val access = store.get(SecureStore.ACCESS_TOKEN)
        if (!forceRefresh && access != null && System.currentTimeMillis() / 1000 < store.getLong(SecureStore.TOKEN_EXPIRY)) return access
        val refresh = store.get(SecureStore.REFRESH_TOKEN) ?: throw AuthExpiredException()
        val r = Http.postForm(
            brand.oauthBase + "/access_token", mapOf("Authorization" to basic()),
            mapOf("grant_type" to "refresh_token", "refresh_token" to refresh),
        )
        if (r.ok && storeTokens(r)) return store.get(SecureStore.ACCESS_TOKEN)!!
        val err = r.obj.str("error")
        if (r.code in listOf(400, 401) && err in listOf("invalid_grant", "invalid_client", "unauthorized_client")) {
            store.put(SecureStore.LOGIN_STATE, LoginState.EXPIRED.name)
            throw AuthExpiredException()
        }
        throw ApiException("refresh", r.code)
    }

    fun signOut() {
        store.clear(SecureStore.ACCESS_TOKEN, SecureStore.REFRESH_TOKEN, SecureStore.TOKEN_EXPIRY, SecureStore.ACCOUNT)
        store.put(SecureStore.LOGIN_STATE, LoginState.NONE.name)
    }

    private fun storeTokens(r: HttpResult): Boolean {
        val o = r.obj ?: return false
        val access = o.str("access_token") ?: return false
        store.put(SecureStore.ACCESS_TOKEN, access)
        o.str("refresh_token")?.let { store.put(SecureStore.REFRESH_TOKEN, it) }
        val expiresIn = o.str("expires_in")?.toLongOrNull() ?: 3600
        store.putLong(SecureStore.TOKEN_EXPIRY, System.currentTimeMillis() / 1000 + expiresIn - 120)
        return true
    }

    private fun basic() = "Basic " + Base64.getEncoder().encodeToString("${login.clientId}:${login.clientSecret}".toByteArray())

    companion object {
        /** "john.doe@example.com" → "john…@example.com" (only for display). */
        fun maskedEmail(idToken: String?): String = try {
            val payload = idToken!!.split(".")[1]
            val json = String(Base64.getUrlDecoder().decode(payload.padEnd((payload.length + 3) / 4 * 4, '=')))
            val email = Regex(""""email"\s*:\s*"([^"]+)"""").find(json)!!.groupValues[1]
            val (user, domain) = email.split("@", limit = 2)
            user.take(4) + "…@" + domain
        } catch (_: Exception) { "" }
    }
}
