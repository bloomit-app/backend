package admin

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts the TOTP secrets of the admins with AES-256-GCM before they go to the database.
 * The key (ADMIN_SECRET_KEY, 32 random bytes in base64) lives only in the server environment,
 * so a copy of the database alone does not give the second factor.
 */

class SecretBox(base64Key: String) {
    private val key: SecretKeySpec
    private val random = SecureRandom()

    init {
        val bytes = try {
            Base64.getDecoder().decode(base64Key.trim())
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("ADMIN_SECRET_KEY must be base64 (openssl rand -base64 32)")
        }
        require(bytes.size == KEY_BYTES) { "ADMIN_SECRET_KEY must be 32 bytes once decoded (openssl rand -base64 32)" }
        key = SecretKeySpec(bytes, "AES")
    }

    fun encrypt(plain: ByteArray): String {
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(AAD)
        return Base64.getEncoder().encodeToString(iv + cipher.doFinal(plain))
    }

    fun decrypt(encoded: String): ByteArray {
        val data = Base64.getDecoder().decode(encoded)
        require(data.size > IV_BYTES) { "Encrypted value too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES))
        cipher.updateAAD(AAD)
        return cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        val AAD = "bloomit-admin-totp-v1".toByteArray()
    }
}
