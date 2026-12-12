package app.helsing85.finance.core.backup

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The optional encryption of Talarek's own backups: AES-256-GCM, with a key from PBKDF2-HMAC-SHA256 over the password.
 * The layout is the magic, the iteration count, the salt and the nonce, all authenticated, then the ciphertext and tag.
 * The manifest is inside, so an encrypted backup reveals nothing but its size and file name.
 */
internal object BackupEncryption {
    const val DEFAULT_ITERATIONS = 600_000
    private const val MAX_ITERATIONS = 20_000_000
    private val MAGIC = "TALAREK1".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private val HEADER_BYTES = MAGIC.size + Int.SIZE_BYTES + SALT_BYTES + NONCE_BYTES

    fun isEncrypted(start: ByteArray): Boolean =
        start.size >= MAGIC.size && MAGIC.indices.all { start[it] == MAGIC[it] }

    val magicSize: Int get() = MAGIC.size

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteArrayOutputStream(HEADER_BYTES).apply {
            write(MAGIC)
            write(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(iterations).array())
            write(salt)
            write(nonce)
        }.toByteArray()
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, iterations)
        cipher.updateAAD(header)
        return header + cipher.doFinal(plain)
    }

    /** Throws [BackupException] for a wrong password or any change to the file, which the two cannot be told apart from. */
    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        if (file.size < HEADER_BYTES) throw BackupException(BackupProblem.DAMAGED, "The encrypted file is cut short")
        val buffer = ByteBuffer.wrap(file, MAGIC.size, Int.SIZE_BYTES)
        val iterations = buffer.int
        if (iterations !in 1..MAX_ITERATIONS) throw BackupException(BackupProblem.DAMAGED, "The encrypted file's header is wrong")
        val saltStart = MAGIC.size + Int.SIZE_BYTES
        val salt = file.copyOfRange(saltStart, saltStart + SALT_BYTES)
        val nonce = file.copyOfRange(saltStart + SALT_BYTES, HEADER_BYTES)
        val cipher = cipher(Cipher.DECRYPT_MODE, password, salt, nonce, iterations)
        cipher.updateAAD(file, 0, HEADER_BYTES)
        try {
            return cipher.doFinal(file, HEADER_BYTES, file.size - HEADER_BYTES)
        } catch (error: AEADBadTagException) {
            throw BackupException(BackupProblem.WRONG_PASSWORD_OR_DAMAGED, "It does not decrypt", error)
        } catch (error: GeneralSecurityException) {
            throw BackupException(BackupProblem.WRONG_PASSWORD_OR_DAMAGED, "It does not decrypt", error)
        }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray, iterations: Int): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(deriveKey(password, salt, iterations), "AES"), GCMParameterSpec(TAG_BITS, nonce))
        }
}
