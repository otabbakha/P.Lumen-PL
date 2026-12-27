package app.plumen.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted storage for everything secret: OAuth tokens, the remote-control key (inWebo state
 * including the PIN), the MQTT token and the customer id. Backed by the Android Keystore.
 */
class SecureStore internal constructor(
    private val prefs: SharedPreferences,
    /** Set when the storage could not be opened, for the problem report. */
    val trouble: String? = null,
) {
    private constructor(opened: SecureOpen.Opened) : this(opened.prefs, opened.trouble)
    constructor(context: Context) : this(SecureOpen.open(
        create = { create(context) },
        wipe = {
            context.deleteSharedPreferences(FILE)
            java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
        },
        failures = context.getSharedPreferences("secure_state", Context.MODE_PRIVATE),
    ))

    /** Null also when the value can no longer be decrypted: then it has to be set up anew. */
    fun get(key: String): String? = try { prefs.getString(key, null) } catch (e: SecurityException) { null }
    fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
    fun getLong(key: String): Long = try { prefs.getLong(key, 0L) } catch (e: SecurityException) { 0L }
    fun putLong(key: String, value: Long) = prefs.edit().putLong(key, value).apply()
    fun clear(vararg keys: String) = prefs.edit().apply { keys.forEach { remove(it) } }.apply()

    companion object {
        private const val FILE = "secure"
        private fun create(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
            context,
            FILE,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

        const val ACCESS_TOKEN = "access_token"
        const val REFRESH_TOKEN = "refresh_token"
        const val TOKEN_EXPIRY = "token_expiry"
        const val ACCOUNT = "account"
        const val LOGIN_STATE = "login_state"
        /** When the account was signed in (epoch seconds); missing for sign-ins from before this was stored. */
        const val LOGIN_AT = "login_at"
        /** When the browser was last opened for a sign-in (epoch seconds); 0 once its answer came. */
        const val LOGIN_ASKED_AT = "login_asked_at"
        /** Brand and country the current tokens were issued for (their client id). */
        const val LOGIN_BRAND = "login_brand"
        const val LOGIN_COUNTRY = "login_country"
        const val OTP_STATE = "otp_state"
        const val MQTT = "mqtt"
        const val CUSTOMER_ID = "customer_id"
        const val OTP_DAY = "otp_day"
        const val OTP_COUNT = "otp_count"
        /** When a remote access token was last issued, and when a one-time code was last used or useless (epoch seconds). */
        const val MQTT_RENEWED_AT = "mqtt_renewed_at"
        const val CODE_FALLBACK_AT = "code_fallback_at"
        const val CODE_FAILED_AT = "code_failed_at"
        /** How the last one-time code was made (rounds, format, length), never the code. */
        const val CODE_NOTE = "code_note"
        const val REMOTE_REJECTED = "remote_rejected"
        /** Set once a connection check or a command has worked since the set-up. */
        const val REMOTE_CHECKED = "remote_checked"
        const val GITHUB_TOKEN = "github_token"
    }
}
