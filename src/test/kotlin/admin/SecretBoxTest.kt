package admin

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** Tests for the encryption of the TOTP secrets */

class SecretBoxTest {
    private val key = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })

    @Test
    fun `encrypt then decrypt gives the secret back, with a new IV each time`() {
        val box = SecretBox(key)
        val secret = Totp.newSecret()
        val first = box.encrypt(secret)
        assertNotEquals(first, box.encrypt(secret))
        assertContentEquals(secret, box.decrypt(first))
    }

    @Test
    fun `another key or a changed value is refused`() {
        val encrypted = SecretBox(key).encrypt(byteArrayOf(1, 2, 3))
        val otherKey = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })
        assertFailsWith<Exception> { SecretBox(otherKey).decrypt(encrypted) }
        val bytes = Base64.getDecoder().decode(encrypted)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        assertFailsWith<Exception> { SecretBox(key).decrypt(Base64.getEncoder().encodeToString(bytes)) }
    }

    @Test
    fun `a key that is not 32 bytes is refused`() {
        assertFailsWith<IllegalArgumentException> { SecretBox(Base64.getEncoder().encodeToString(ByteArray(16))) }
        assertFailsWith<IllegalArgumentException> { SecretBox("not base64 !") }
    }
}
