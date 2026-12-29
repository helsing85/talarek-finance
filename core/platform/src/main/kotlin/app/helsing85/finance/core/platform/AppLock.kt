package app.helsing85.finance.core.platform

import android.app.KeyguardManager
import android.content.Context
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.fragment.app.FragmentActivity
import app.helsing85.finance.core.domain.security.Autolock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

internal val Context.lockStore by preferencesDataStore(name = "lock_settings")

data class LockPreferences(
    /** Talarek asks for the fingerprint or the phone's screen lock. Off until turned on. */
    val on: Boolean = false,
    val autolock: Autolock = Autolock.DEFAULT,
    /** Screens stay out of screenshots, recordings and the recent apps' picture. On at first, as in the old app. */
    val secureWindow: Boolean = true,
)

class LockSettings(private val context: Context) {
    val preferences: Flow<LockPreferences> = context.lockStore.data.map { stored ->
        LockPreferences(
            on = stored[ON] ?: false,
            autolock = stored[AUTOLOCK]?.takeIf { it >= -1 }?.let(::Autolock) ?: Autolock.DEFAULT,
            secureWindow = stored[SECURE_WINDOW] ?: true,
        )
    }

    suspend fun setOn(on: Boolean) {
        context.lockStore.edit { it[ON] = on }
    }

    suspend fun setAutolock(autolock: Autolock) {
        context.lockStore.edit { it[AUTOLOCK] = autolock.minutes }
    }

    suspend fun setSecureWindow(on: Boolean) {
        context.lockStore.edit { it[SECURE_WINDOW] = on }
    }

    private companion object {
        val ON = booleanPreferencesKey("on")
        val AUTOLOCK = intPreferencesKey("autolock_minutes")
        val SECURE_WINDOW = booleanPreferencesKey("secure_window")
    }
}

/**
 * Whether the screens are hidden behind the lock. It lives as long as the app's process, so a new process starts
 * locked when the lock is on, and leaving the app and coming back locks after the chosen time.
 */
class AppLock(private val settings: LockSettings) {
    /** Null until the first start has read the settings, so nothing shows before it is known. */
    private val _locked = MutableStateFlow<Boolean?>(null)
    val locked: StateFlow<Boolean?> = _locked.asStateFlow()

    private var leftAt: Long? = null

    /** The app came to the front at [now], in milliseconds of the elapsed-time clock. */
    suspend fun onReturn(now: Long) {
        val preferences = settings.preferences.first()
        val left = leftAt
        when {
            !preferences.on -> _locked.value = false
            _locked.value == null -> _locked.value = true
            left != null && preferences.autolock.locksOnReturn(left, now) -> _locked.value = true
        }
        leftAt = null
    }

    /** The app went to the background at [now]. */
    fun onLeave(now: Long) {
        leftAt = now
    }

    fun unlock() {
        _locked.value = false
    }

    companion object {
        /** The phone has a screen lock, which the lock needs to fall back on. */
        fun canLock(context: Context): Boolean = ContextCompat.getSystemService(context, KeyguardManager::class.java)?.isDeviceSecure == true

        /**
         * Asks for the fingerprint or the screen lock, then calls [onSuccess]. A cancel or an error calls [onError] with
         * its `BiometricPrompt.ERROR_` code; a fingerprint that does not match leaves the prompt open and calls nothing.
         */
        fun ask(activity: FragmentActivity, title: String, onError: (Int) -> Unit = {}, onSuccess: () -> Unit) {
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onError(errorCode)
                },
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                // Weak biometrics with the screen lock work on every version; strong ones with it do not on Android 9 and 10.
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build()
            prompt.authenticate(info)
        }
    }
}
