package app.helsing85.finance.core.platform

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.helsing85.finance.core.sftp.ServerKey
import app.helsing85.finance.core.sftp.SftpLogin
import app.helsing85.finance.core.sftp.SftpServer
import app.helsing85.finance.core.sftp.SshKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

internal val Context.sftpStore by preferencesDataStore(name = "sftp_settings")

enum class SftpMethod { PASSWORD, KEY }

/** What is uploaded on its own. Snapshots taken before an import, restore or migration never are. */
enum class UploadKind { MANUAL_BACKUP, AUTOMATIC_BACKUP, EXPORT, REPORT_EXPORT }

data class SftpPreferences(
    val host: String = "",
    val port: Int = 22,
    val user: String = "",
    val folder: String = "",
    val method: SftpMethod = SftpMethod.PASSWORD,
    val hasPassword: Boolean = false,
    /** The line for the server's `authorized_keys`, once a key is made. */
    val publicKey: String? = null,
    val trusted: ServerKey? = null,
    val send: Set<UploadKind> = emptySet(),
) {
    val server: SftpServer get() = SftpServer(host.trim(), port, user.trim(), folder.trim())

    /** Enough to try a connection. */
    val isComplete: Boolean
        get() = host.isNotBlank() && user.isNotBlank() && port in 1..65535 &&
            (if (method == SftpMethod.PASSWORD) hasPassword else publicKey != null)
}

/**
 * The SFTP server and what goes there. Off until set up: nothing is uploaded until the user ticks a kind of file. The
 * password and the private key are sealed with a key the Android Keystore holds, so a copy of the settings is useless.
 */
class SftpSettings(private val context: Context) {
    private val box = SecretBox("talarek-sftp")

    val preferences: Flow<SftpPreferences> = context.sftpStore.data.map { stored ->
        SftpPreferences(
            host = stored[HOST].orEmpty(),
            port = stored[PORT] ?: 22,
            user = stored[USER].orEmpty(),
            folder = stored[FOLDER].orEmpty(),
            method = stored[METHOD]?.let { runCatching { SftpMethod.valueOf(it) }.getOrNull() } ?: SftpMethod.PASSWORD,
            hasPassword = stored[SEALED_PASSWORD] != null,
            publicKey = stored[PUBLIC_KEY]?.takeIf { stored[SEALED_PRIVATE_KEY] != null },
            trusted = trustedOf(stored),
            send = UploadKind.entries.filter { stored[sendKey(it)] == true }.toSet(),
        )
    }

    /** A different server is a different machine, so its key must be trusted anew. */
    suspend fun setServer(host: String, port: Int, user: String, folder: String) {
        context.sftpStore.edit {
            if (it[HOST] != host || (it[PORT] ?: 22) != port) forgetTrust(it)
            it[HOST] = host
            it[PORT] = port
            it[USER] = user
            it[FOLDER] = folder
        }
    }

    suspend fun setMethod(method: SftpMethod) {
        context.sftpStore.edit { it[METHOD] = method.name }
    }

    suspend fun setPassword(password: CharArray) {
        context.sftpStore.edit { it[SEALED_PASSWORD] = box.seal(password) }
    }

    /** Makes a new key for this phone, replacing any earlier one; the server then no longer accepts the old one. */
    suspend fun newKey(comment: String): String {
        val key = SshKeys.generate(comment)
        context.sftpStore.edit {
            it[SEALED_PRIVATE_KEY] = box.seal(String(key.privateKey, Charsets.US_ASCII).toCharArray())
            it[PUBLIC_KEY] = key.publicKey
        }
        return key.publicKey
    }

    suspend fun trust(key: ServerKey) {
        context.sftpStore.edit {
            it[TRUSTED_TYPE] = key.type
            it[TRUSTED_KEY] = key.base64
        }
    }

    /** The next connection asks again whether to trust the server; nothing is sent until the user does. */
    suspend fun forgetTrust() {
        context.sftpStore.edit { forgetTrust(it) }
    }

    /** Deletes the saved password; nothing is sent with it until one is typed again. */
    suspend fun forgetPassword() {
        context.sftpStore.edit { it.remove(SEALED_PASSWORD) }
    }

    /**
     * Deletes this phone's key, both halves; nothing is sent with a key until a new one is made. Its line stays in the
     * server's `authorized_keys` until the user removes it there.
     */
    suspend fun forgetKey() {
        context.sftpStore.edit {
            it.remove(SEALED_PRIVATE_KEY)
            it.remove(PUBLIC_KEY)
        }
    }

    suspend fun setSend(kind: UploadKind, on: Boolean) {
        context.sftpStore.edit { it[sendKey(kind)] = on }
    }

    /** Null when the secret is missing or cannot be opened, as after the phone was restored: it must be given again. */
    suspend fun login(): SftpLogin? {
        val stored = context.sftpStore.data.first()
        return when (preferences.first().method) {
            SftpMethod.PASSWORD -> stored[SEALED_PASSWORD]?.let(box::open)?.let { SftpLogin.Password(it) }
            SftpMethod.KEY -> stored[SEALED_PRIVATE_KEY]?.let(box::open)?.let { SftpLogin.Key(String(it).toByteArray(Charsets.US_ASCII)) }
        }
    }

    private fun trustedOf(stored: Preferences): ServerKey? {
        val type = stored[TRUSTED_TYPE] ?: return null
        val key = stored[TRUSTED_KEY] ?: return null
        return ServerKey(type, key)
    }

    private fun forgetTrust(stored: MutablePreferences) {
        stored.remove(TRUSTED_TYPE)
        stored.remove(TRUSTED_KEY)
    }

    private companion object {
        val HOST = stringPreferencesKey("host")
        val PORT = intPreferencesKey("port")
        val USER = stringPreferencesKey("user")
        val FOLDER = stringPreferencesKey("folder")
        val METHOD = stringPreferencesKey("method")
        val SEALED_PASSWORD = stringPreferencesKey("sealed_password")
        val SEALED_PRIVATE_KEY = stringPreferencesKey("sealed_private_key")
        val PUBLIC_KEY = stringPreferencesKey("public_key")
        val TRUSTED_TYPE = stringPreferencesKey("trusted_type")
        val TRUSTED_KEY = stringPreferencesKey("trusted_key")

        fun sendKey(kind: UploadKind) = booleanPreferencesKey("send_${kind.name.lowercase()}")
    }
}
