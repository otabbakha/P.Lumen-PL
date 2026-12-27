package app.plumen.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.yield

/**
 * App lock with the phone's own unlock (fingerprint, face or device PIN). The app never sees the
 * biometric data; Android only reports success. An unlock stays valid for a few minutes.
 */
object AppLock {
    /** One request to unlock; [onOk] runs after a successful unlock. */
    class Request(val title: Int, val at: Long, val onOk: () -> Unit)

    private var unlockedAt = 0L
    /** Keeps a request that comes before the screen is there, as with a shortcut while the app is closed. */
    private val requests = Channel<Request>(4, BufferOverflow.DROP_OLDEST)
    /** True while the whole app is covered (lock on opening). */
    private val _locked = MutableStateFlow(false)
    val locked = _locked.asStateFlow()

    fun valid(graceMin: Int) = System.currentTimeMillis() - unlockedAt < graceMin * 60_000L

    fun lockApp() { _locked.value = true }

    /** Runs [onOk] right away when still unlocked, otherwise after the user unlocks. */
    fun guard(graceMin: Int, title: Int, onOk: () -> Unit) {
        if (valid(graceMin)) onOk() else requests.trySend(Request(title, System.currentTimeMillis(), onOk))
    }

    /** While the screen is visible: gives the waiting requests to [ask], one after the other. */
    suspend fun serve(now: () -> Long = System::currentTimeMillis, ask: (Request) -> Unit) {
        yield() // The lock on opening comes first.
        while (true) {
            _locked.first { !it }
            val r = requests.receive()
            when {
                now() - r.at > WAIT_MS -> Unit
                unlockedAt >= r.at -> r.onOk() // Opening the app has just been confirmed: not a second time.
                else -> ask(r)
            }
        }
    }

    internal fun unlocked() { unlockedAt = System.currentTimeMillis(); _locked.value = false }

    /** Nobody expects a command any more that was asked for longer ago. */
    private const val WAIT_MS = 60_000L

    fun available(activity: FragmentActivity) =
        BiometricManager.from(activity).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    /** Shows the system unlock dialog. Without any screen lock on the phone, it lets the user in. */
    fun prompt(activity: FragmentActivity, title: String, subtitle: String, onOk: () -> Unit) {
        if (!available(activity)) { unlocked(); onOk(); return }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked()
                onOk()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(info)
    }
}
