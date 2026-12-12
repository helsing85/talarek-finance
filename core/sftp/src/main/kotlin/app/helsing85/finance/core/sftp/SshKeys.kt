package app.helsing85.finance.core.sftp

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream

/** A key for this phone: [privateKey] stays on it, [publicKey] is the line for the server's `authorized_keys`. */
class SshKey(val privateKey: ByteArray, val publicKey: String)

object SshKeys {
    /** ECDSA P-256, which every Android version here can sign with; Ed25519 is not available on all of them. */
    fun generate(comment: String): SshKey {
        val pair = KeyPair.genKeyPair(JSch(), KeyPair.ECDSA, 256)
        try {
            val private = ByteArrayOutputStream().also { pair.writePrivateKey(it) }.toByteArray()
            val public = ByteArrayOutputStream().also { pair.writePublicKey(it, comment) }.toString(Charsets.US_ASCII.name()).trim()
            return SshKey(private, public)
        } finally {
            pair.dispose()
        }
    }
}
