package app.helsing85.finance.feature.datatools

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.platform.SendNow
import app.helsing85.finance.core.platform.SftpMethod
import app.helsing85.finance.core.platform.SftpPreferences
import app.helsing85.finance.core.platform.SftpSettings
import app.helsing85.finance.core.platform.SftpUploads
import app.helsing85.finance.core.platform.UploadKind
import app.helsing85.finance.core.sftp.ServerKey
import app.helsing85.finance.core.sftp.SftpClient
import app.helsing85.finance.core.sftp.SftpFailure
import app.helsing85.finance.core.sftp.SftpResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the user is typing; saved as it changes. The port stays text so a half-typed one is not lost. */
@Immutable
data class SftpForm(val host: String = "", val port: String = "22", val user: String = "", val folder: String = "", val password: String = "")

sealed interface SftpMessage {
    data object Testing : SftpMessage

    data object Works : SftpMessage

    data class Failed(val reason: SftpFailure) : SftpMessage

    data object Incomplete : SftpMessage

    /** The password or key could not be opened, as after the phone was restored. */
    data object SecretLost : SftpMessage

    data class Queued(val name: String) : SftpMessage

    data object NothingToSend : SftpMessage
}

/** A server key waiting for the user's decision; [previous] is set when it replaces a trusted one. */
@Immutable
data class TrustQuestion(val key: ServerKey, val previous: ServerKey?)

@Immutable
data class SftpUiState(
    val form: SftpForm = SftpForm(),
    val preferences: SftpPreferences = SftpPreferences(),
    val message: SftpMessage? = null,
    val trust: TrustQuestion? = null,
)

@HiltViewModel
class SftpViewModel @Inject constructor(
    private val settings: SftpSettings,
    private val uploads: SftpUploads,
) : ViewModel() {
    private val form = MutableStateFlow<SftpForm?>(null)
    private val message = MutableStateFlow<SftpMessage?>(null)
    private val trust = MutableStateFlow<TrustQuestion?>(null)

    init {
        viewModelScope.launch {
            val stored = settings.preferences.first()
            form.value = SftpForm(stored.host, stored.port.toString(), stored.user, stored.folder)
        }
    }

    val state: StateFlow<SftpUiState?> = combine(form, settings.preferences, message, trust) { form, preferences, message, trust ->
        form?.let { SftpUiState(it, preferences, message, trust) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun edit(change: (SftpForm) -> SftpForm) {
        val current = form.value ?: return
        val changed = change(current)
        form.value = changed
        message.value = null
        viewModelScope.launch {
            val port = changed.port.toIntOrNull()
            if (port != null) settings.setServer(changed.host.trim(), port, changed.user.trim(), changed.folder.trim())
            if (changed.password != current.password && changed.password.isNotEmpty()) settings.setPassword(changed.password.toCharArray())
        }
    }

    fun setMethod(method: SftpMethod) {
        message.value = null
        viewModelScope.launch { settings.setMethod(method) }
    }

    fun newKey() {
        viewModelScope.launch { withContext(Dispatchers.Default) { settings.newKey("talarek@${Build.MODEL.replace(' ', '-')}") } }
    }

    fun setSend(kind: UploadKind, on: Boolean) {
        viewModelScope.launch { settings.setSend(kind, on) }
    }

    fun test() {
        viewModelScope.launch {
            val preferences = settings.preferences.first()
            if (!preferences.isComplete) {
                message.value = SftpMessage.Incomplete
                return@launch
            }
            val login = settings.login() ?: run {
                message.value = SftpMessage.SecretLost
                return@launch
            }
            message.value = SftpMessage.Testing
            val result = withContext(Dispatchers.IO) { SftpClient().test(preferences.server, login, preferences.trusted) }
            message.value = when (result) {
                SftpResult.Done -> SftpMessage.Works
                is SftpResult.Failed -> SftpMessage.Failed(result.reason)
                is SftpResult.UnknownServer -> null.also { trust.value = TrustQuestion(result.key, null) }
                is SftpResult.ChangedServer -> null.also { trust.value = TrustQuestion(result.key, result.trusted) }
            }
        }
    }

    /** Trusts the key the user compared, then tests again with it. */
    fun trust(key: ServerKey) {
        trust.value = null
        viewModelScope.launch {
            settings.trust(key)
            test()
        }
    }

    fun forgetTrust() {
        message.value = null
        viewModelScope.launch { settings.forgetTrust() }
    }

    fun forgetPassword() {
        message.value = null
        viewModelScope.launch { settings.forgetPassword() }
    }

    fun forgetKey() {
        message.value = null
        viewModelScope.launch { settings.forgetKey() }
    }

    fun dismissTrust() {
        trust.value = null
    }

    fun sendLast(kind: UploadKind) {
        viewModelScope.launch {
            message.value = when (val result = uploads.sendLast(kind)) {
                is SendNow.Queued -> SftpMessage.Queued(result.name)
                SendNow.Nothing -> SftpMessage.NothingToSend
                SendNow.NotSetUp -> SftpMessage.Incomplete
            }
        }
    }
}
