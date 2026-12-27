package app.plumen.api

import app.plumen.core.str
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Base64

enum class LoginState { NONE, OK, EXPIRED }

class AuthExpiredException : Exception("expired")

/** The sign-in came back from another brand's app than the one chosen ([brand] = that other brand). */
class WrongBrandException(val brand: String) : Exception("brand $brand")

/**
 * OAuth login exactly like the official app: the user signs in on the brand's login page in the
 * browser, the page redirects to <brand scheme>://oauth2redirect/<country>?code=... (mymap:// for Peugeot), and the code is
 * exchanged for tokens here. Credentials never pass through any third-party server.
 */
class StellantisAuth(private val settings: Settings, private val store: SecureStore) {
    private val mutex = Mutex()

    init {
        // Sign-ins from before brand and country were stored all used Peugeot with the legacy
        // client id. Record that once, so a later country change can't break the token refresh.
        if (state != LoginState.NONE && store.get(SecureStore.LOGIN_BRAND) == null) {
            val peugeot = Brands.byId("peugeot")
            val c = peugeot.countryOrDefault(settings.value.country)
            val legacy = peugeot.login(c).clientId == LEGACY_CLIENT_ID
            store.put(SecureStore.LOGIN_BRAND, peugeot.id)
            store.put(SecureStore.LOGIN_COUNTRY, if (legacy) c else "gb")
        }
    }

    /** Brand and country chosen in the settings; used for the next sign-in. */
    val chosenBrand get() = Brands.byId(settings.value.brandId)
    val chosenCountry: String get() = chosenBrand.countryOrDefault(settings.value.country)

    /**
     * Brand and country of the current sign-in. Tokens only work with the client id they were
     * issued for, so a later change in the settings applies from the next sign-in on.
     * (Installations from before this was stored fall back to the settings, as before.)
     */
    val brand: BrandConfig get() = store.get(SecureStore.LOGIN_BRAND)?.let { Brands.byId(it) } ?: chosenBrand
    val country: String get() = brand.countryOrDefault(store.get(SecureStore.LOGIN_COUNTRY) ?: settings.value.country)
    /** Client id, secret and locale of the brand's official app in that country. */
    val login: CountryLogin get() = brand.login(country)

    /** True when the settings name another brand or country than the current sign-in. */
    val choiceDiffers: Boolean get() = state != LoginState.NONE && (chosenBrand.id != brand.id || chosenCountry != country)

    val state: LoginState
        get() = runCatching { LoginState.valueOf(store.get(SecureStore.LOGIN_STATE) ?: "NONE") }.getOrDefault(LoginState.NONE)

    val account: String get() = store.get(SecureStore.ACCOUNT).orEmpty()

    /** Epoch seconds of the sign-in; null when it was not stored yet. */
    val signedInAt: Long? get() = store.getLong(SecureStore.LOGIN_AT).takeIf { it > 0 }

    /** The address for the browser. From now on the answer to it is expected, see [answerExpected]. */
    fun startSignIn(now: Long = System.currentTimeMillis() / 1000): String {
        store.putLong(SecureStore.LOGIN_ASKED_AT, now)
        return authorizeUrl()
    }

    /** Whether a sign-in that comes from outside answers one that was started here. It may take a while: a new password, a code by mail. */
    fun answerExpected(now: Long = System.currentTimeMillis() / 1000): Boolean = now - store.getLong(SecureStore.LOGIN_ASKED_AT) in 0..ANSWER_SEC

    /** The answer has come: no other one is expected. */
    fun answerTaken() = store.putLong(SecureStore.LOGIN_ASKED_AT, 0)

    internal fun authorizeUrl(): String {
        val b = chosenBrand
        val l = b.login(chosenCountry)
        val q = linkedMapOf(
            "client_id" to l.clientId,
            "response_type" to "code",
            "redirect_uri" to b.redirectUri(chosenCountry),
            "scope" to "openid profile email",
            "locale" to l.locale,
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

    /** The brand whose official app uses the scheme of a pasted redirect address, if any. */
    fun brandOfRedirect(input: String): BrandConfig? {
        val scheme = Regex("""^([a-z]+)://""").find(input.trim())?.groupValues?.get(1) ?: return null
        return Brands.all.firstOrNull { it.scheme == scheme }
    }

    suspend fun exchangeCode(input: String) {
        val b = chosenBrand
        val c = chosenCountry
        brandOfRedirect(input)?.let { if (it.id != b.id) throw WrongBrandException(it.appName) }
        val code = extractCode(input) ?: throw ApiException("code")
        val l = b.login(c)
        val r = Http.postForm(
            b.oauthBase + "/access_token", mapOf("Authorization" to basic(l)),
            mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to b.redirectUri(c)),
        )
        if (!r.ok || !storeTokens(r)) throw ApiException("login", r.code)
        store.put(SecureStore.LOGIN_BRAND, b.id)
        store.put(SecureStore.LOGIN_COUNTRY, c)
        store.put(SecureStore.ACCOUNT, maskedEmail(r.obj.str("id_token")))
        store.putLong(SecureStore.LOGIN_AT, System.currentTimeMillis() / 1000)
        store.put(SecureStore.LOGIN_STATE, LoginState.OK.name)
    }

    /** A valid access token; refreshes on its own. Throws [AuthExpiredException] when Stellantis rejects the refresh token. */
    suspend fun accessToken(forceRefresh: Boolean = false): String = mutex.withLock {
        val access = store.get(SecureStore.ACCESS_TOKEN)
        if (!forceRefresh && access != null && System.currentTimeMillis() / 1000 < store.getLong(SecureStore.TOKEN_EXPIRY)) return access
        val refresh = store.get(SecureStore.REFRESH_TOKEN) ?: throw AuthExpiredException()
        val r = Http.postForm(
            brand.oauthBase + "/access_token", mapOf("Authorization" to basic(login)),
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
        store.clear(SecureStore.ACCESS_TOKEN, SecureStore.REFRESH_TOKEN, SecureStore.TOKEN_EXPIRY, SecureStore.ACCOUNT, SecureStore.LOGIN_BRAND, SecureStore.LOGIN_COUNTRY, SecureStore.LOGIN_AT)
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

    private fun basic(l: CountryLogin) = "Basic " + Base64.getEncoder().encodeToString("${l.clientId}:${l.clientSecret}".toByteArray())

    companion object {
        private const val ANSWER_SEC = 3600L
        /** Client id every Peugeot sign-in used before brand and country were stored. */
        private const val LEGACY_CLIENT_ID = "1eebc2d5-5df3-459b-a624-20abfcf82530"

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
