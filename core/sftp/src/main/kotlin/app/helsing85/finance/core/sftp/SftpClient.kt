package app.helsing85.finance.core.sftp

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Base64

/** Where files go: [folder] is absolute when it starts with "/", otherwise inside the user's home; empty is the home. */
data class SftpServer(val host: String, val port: Int = 22, val user: String, val folder: String = "")

sealed interface SftpLogin {
    class Password(val password: CharArray) : SftpLogin

    /** [privateKey] as written by [SshKeys.generate]. */
    class Key(val privateKey: ByteArray) : SftpLogin
}

/** A server's public key, as the SSH protocol sends it. */
data class ServerKey(val type: String, val base64: String) {
    /** As `ssh-keygen -lf` prints it, so the user can compare it with the server. */
    val fingerprint: String
        get() {
            val digest = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(base64))
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        }

    companion object {
        fun of(blob: ByteArray): ServerKey {
            val length = ((blob[0].toInt() and 0xFF) shl 24) or ((blob[1].toInt() and 0xFF) shl 16) or
                ((blob[2].toInt() and 0xFF) shl 8) or (blob[3].toInt() and 0xFF)
            val type = String(blob, 4, length.coerceIn(0, blob.size - 4), Charsets.US_ASCII)
            return ServerKey(type, Base64.getEncoder().encodeToString(blob))
        }
    }
}

sealed interface SftpResult {
    data object Done : SftpResult

    /** The server is new: nothing was sent. The user compares [key]'s fingerprint with the server and trusts it. */
    data class UnknownServer(val key: ServerKey) : SftpResult

    /** The server presented another key than the trusted one: nothing was sent until the user trusts the new one. */
    data class ChangedServer(val key: ServerKey, val trusted: ServerKey) : SftpResult

    data class Failed(val reason: SftpFailure, val detail: String? = null) : SftpResult
}

enum class SftpFailure { CONNECT, LOGIN, FOLDER, WRITE }

/**
 * Logs in to an SFTP server and writes files there. Every call makes its own connection and closes it. A server is
 * trusted only by the key the user accepted; there is no "trust anything".
 */
class SftpClient(private val timeoutMillis: Int = 20_000) {
    /** Logs in, opens (or creates) the folder, and writes and deletes a small file. */
    fun test(server: SftpServer, login: SftpLogin, trusted: ServerKey?): SftpResult =
        withFolder(server, login, trusted) { channel ->
            val name = ".talarek-test-${System.currentTimeMillis()}"
            try {
                channel.put(ByteArrayInputStream("Talarek connection test\n".toByteArray()), name, ChannelSftp.OVERWRITE)
                channel.rm(name)
                SftpResult.Done
            } catch (error: SftpException) {
                SftpResult.Failed(SftpFailure.WRITE, error.message)
            }
        }

    /**
     * Uploads [source] as [name], replacing a file of that name. It is written as `name.part` first and renamed when
     * complete, so an interrupted upload never leaves a damaged file under the real name.
     */
    fun upload(server: SftpServer, login: SftpLogin, trusted: ServerKey?, name: String, source: () -> InputStream): SftpResult =
        withFolder(server, login, trusted) { channel ->
            val part = "$name.part"
            try {
                source().use { channel.put(it, part, ChannelSftp.OVERWRITE) }
                try {
                    channel.rename(part, name)
                } catch (_: SftpException) {
                    // Servers without POSIX rename refuse to replace a file.
                    runCatching { channel.rm(name) }
                    channel.rename(part, name)
                }
                SftpResult.Done
            } catch (error: SftpException) {
                runCatching { channel.rm(part) }
                SftpResult.Failed(SftpFailure.WRITE, error.message)
            } catch (error: java.io.IOException) {
                runCatching { channel.rm(part) }
                SftpResult.Failed(SftpFailure.WRITE, error.message)
            }
        }

    private fun withFolder(server: SftpServer, login: SftpLogin, trusted: ServerKey?, block: (ChannelSftp) -> SftpResult): SftpResult {
        val keys = TrustedKey(trusted)
        val jsch = JSch()
        var session: Session? = null
        var channel: ChannelSftp? = null
        try {
            session = jsch.getSession(server.user, server.host, server.port)
            session.setHostKeyRepository(keys)
            session.setConfig("StrictHostKeyChecking", "yes")
            // Ask for the trusted key's type first, so a server with several keys shows the one the user accepted.
            trusted?.let { key ->
                val offered = session.getConfig("server_host_key").split(',').filter { it.isNotBlank() }
                if (key.type in offered) session.setConfig("server_host_key", (listOf(key.type) + (offered - key.type)).joinToString(","))
            }
            when (login) {
                is SftpLogin.Password -> {
                    session.userInfo = PasswordAnswers(login.password)
                    session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
                }
                is SftpLogin.Key -> {
                    jsch.addIdentity("talarek", login.privateKey.copyOf(), null, null)
                    session.setConfig("PreferredAuthentications", "publickey")
                }
            }
            session.timeout = timeoutMillis
            try {
                session.connect(timeoutMillis)
            } catch (error: JSchException) {
                keys.presented?.let { presented ->
                    if (trusted == null) return SftpResult.UnknownServer(presented)
                    if (presented != trusted) return SftpResult.ChangedServer(presented, trusted)
                }
                return SftpResult.Failed(classify(error), error.message)
            }
            channel = session.openChannel("sftp") as ChannelSftp
            channel.connect(timeoutMillis)
            try {
                enter(channel, server.folder)
            } catch (error: SftpException) {
                return SftpResult.Failed(SftpFailure.FOLDER, error.message)
            }
            return block(channel)
        } catch (error: JSchException) {
            return SftpResult.Failed(classify(error), error.message)
        } finally {
            channel?.disconnect()
            session?.disconnect()
        }
    }

    /** Goes into [folder], creating what is missing. */
    private fun enter(channel: ChannelSftp, folder: String) {
        val path = folder.trim()
        if (path.startsWith("/")) channel.cd("/")
        for (part in path.split('/').filter { it.isNotEmpty() }) {
            try {
                channel.cd(part)
            } catch (_: SftpException) {
                channel.mkdir(part)
                channel.cd(part)
            }
        }
    }

    private fun classify(error: JSchException): SftpFailure {
        val cause = error.cause
        val message = error.message.orEmpty()
        return when {
            cause is UnknownHostException || cause is ConnectException || cause is SocketTimeoutException ||
                cause is NoRouteToHostException || message.startsWith("timeout") || message.contains("socket is not established") -> SftpFailure.CONNECT
            message.contains("Auth fail") || message.contains("Auth cancel") ||
                message.contains("Too many authentication failures") -> SftpFailure.LOGIN
            else -> SftpFailure.CONNECT
        }
    }
}

/** Accepts exactly one key, and remembers the key the server presented so that it can be shown to the user. */
private class TrustedKey(private val trusted: ServerKey?) : HostKeyRepository {
    var presented: ServerKey? = null
        private set

    override fun check(host: String?, key: ByteArray): Int {
        val key = ServerKey.of(key)
        presented = key
        return when {
            trusted == null -> HostKeyRepository.NOT_INCLUDED
            key == trusted -> HostKeyRepository.OK
            else -> HostKeyRepository.CHANGED
        }
    }

    override fun add(hostkey: com.jcraft.jsch.HostKey?, ui: UserInfo?) = Unit

    override fun remove(host: String?, type: String?) = Unit

    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit

    override fun getKnownHostsRepositoryID(): String = "talarek"

    override fun getHostKey(): Array<com.jcraft.jsch.HostKey> = emptyArray()

    override fun getHostKey(host: String?, type: String?): Array<com.jcraft.jsch.HostKey> = emptyArray()
}

/**
 * Gives the password once, by either method, so that a wrong one fails at once instead of being tried until the
 * server disconnects. Every other question is refused.
 */
private class PasswordAnswers(private val password: CharArray) : UserInfo, UIKeyboardInteractive {
    private var given = false

    private fun once(): Boolean = !given.also { given = true }

    override fun getPassphrase(): String? = null

    override fun getPassword(): String = String(password)

    override fun promptPassword(message: String?) = once()

    override fun promptPassphrase(message: String?) = false

    override fun promptYesNo(message: String?) = false

    override fun showMessage(message: String?) = Unit

    override fun promptKeyboardInteractive(
        destination: String?,
        name: String?,
        instruction: String?,
        prompt: Array<out String>,
        echo: BooleanArray,
    ): Array<String>? = if (prompt.isEmpty()) emptyArray() else if (once()) Array(prompt.size) { String(password) } else null
}
