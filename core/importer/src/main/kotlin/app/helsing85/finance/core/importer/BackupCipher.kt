package app.helsing85.finance.core.importer

import java.security.MessageDigest

/**
 * The key the old app derives from a backup password: BouncyCastle's `PBEWithSHA256And256BitAES-CBC-BC`, which is the
 * PKCS#12 key derivation (RFC 7292, appendix B) with SHA-256. Written here because modern Android no longer offers it.
 * The backup itself is plain AES in ECB mode with PKCS#5 padding. Talarek only ever reads this format.
 */
object BackupCipher {
    const val TRANSFORMATION = "AES/ECB/PKCS5Padding"

    private val SALT = "Gn1MJ4'&rs6#0ons{.:q}\$(._=+G_uRv".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 256
    private const val KEY_BYTES = 32
    private const val HASH_BYTES = 32
    private const val BLOCK_BYTES = 64
    private const val KEY_MATERIAL_ID: Byte = 1

    fun deriveKey(password: CharArray): ByteArray {
        // PKCS#12 passwords are UTF-16BE with a terminating NUL.
        val passwordBytes = ByteArray((password.size + 1) * 2)
        password.forEachIndexed { index, char ->
            passwordBytes[index * 2] = (char.code ushr 8).toByte()
            passwordBytes[index * 2 + 1] = char.code.toByte()
        }

        val diversifier = ByteArray(BLOCK_BYTES) { KEY_MATERIAL_ID }
        val input = repeatToBlocks(SALT) + repeatToBlocks(passwordBytes)
        val sha256 = MessageDigest.getInstance("SHA-256")

        sha256.update(diversifier)
        var hash = sha256.digest(input)
        repeat(ITERATIONS - 1) { hash = sha256.digest(hash) }
        check(hash.size == HASH_BYTES && KEY_BYTES <= HASH_BYTES) { "One round must give the whole key" }
        return hash.copyOf(KEY_BYTES)
    }

    /** Repeats [bytes] up to the next whole number of blocks. */
    private fun repeatToBlocks(bytes: ByteArray): ByteArray {
        val length = BLOCK_BYTES * ((bytes.size + BLOCK_BYTES - 1) / BLOCK_BYTES)
        return ByteArray(length) { bytes[it % bytes.size] }
    }
}
