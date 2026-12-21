package app.plumen.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App lock with the phone's own unlock (fingerprint, face or device PIN). The app never sees the
 * biometric data; Android only reports success. An unlock stays valid for a few minutes.
 */
object AppLock {
    /** One request to unlock; [onOk] runs after a successful unlock. */
    class Request(val title: Int, val onOk: () -> Unit)

    private var unlockedAt = 0L
    private val _requests = MutableSharedFlow<Request>(extraBufferCapacity = 4)
    val requests = _requests.asSharedFlow()
    /** True while the whole app is covered (lock on opening). */
    private val _locked = MutableStateFlow(false)
    val locked = _locked.asStateFlow()

    fun valid(graceMin: Int) = System.currentTimeMillis() - unlockedAt < graceMin * 60_000L

    fun lockApp() { _locked.value = true }

    /** Runs [onOk] right away when still unlocked, otherwise after the user unlocks. */
    fun guard(graceMin: Int, title: Int, onOk: () -> Unit) {
        if (valid(graceMin)) onOk() else _requests.tryEmit(Request(title, onOk))
    }

    fun available(activity: FragmentActivity) =
        BiometricManager.from(activity).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    /** Shows the system unlock dialog. Without any screen lock on the phone, it lets the user in. */
    fun prompt(activity: FragmentActivity, title: String, subtitle: String, onOk: () -> Unit) {
        if (!available(activity)) { unlockedAt = System.currentTimeMillis(); _locked.value = false; onOk(); return }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlockedAt = System.currentTimeMillis()
                _locked.value = false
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
