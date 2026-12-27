package admin

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Time based one time passwords (RFC 6238, HMAC-SHA1, 6 digits, 30 seconds), as in Google Authenticator or Aegis */

object Totp {
    const val PERIOD_SECONDS = 30L
    private const val DIGITS = 6
    private const val SECRET_BYTES = 20
    private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val random = SecureRandom()

    fun newSecret(): ByteArray = ByteArray(SECRET_BYTES).also { random.nextBytes(it) }

    fun stepAt(epochSeconds: Long): Long = epochSeconds / PERIOD_SECONDS

    fun codeAt(secret: ByteArray, step: Long, digits: Int = DIGITS): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secret, "HmacSHA1"))
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array())
        val offset = hash.last().toInt() and 0x0f
        val binary = ((hash[offset].toInt() and 0x7f) shl 24) or
            ((hash[offset + 1].toInt() and 0xff) shl 16) or
            ((hash[offset + 2].toInt() and 0xff) shl 8) or
            (hash[offset + 3].toInt() and 0xff)
        var modulo = 1
        repeat(digits) { modulo *= 10 }
        return (binary % modulo).toString().padStart(digits, '0')
    }

    /**
     * Returns the time step that matches the code, or null.
     * One step before and after are accepted for clock drift. A step at or before lastUsedStep is refused,
     * so a code seen by someone else can't be used a second time.
     */
    fun verify(secret: ByteArray, code: String, epochSeconds: Long, lastUsedStep: Long): Long? {
        val clean = code.filter { it.isDigit() }
        if (clean.length != DIGITS) return null
        val now = stepAt(epochSeconds)
        for (step in (now - 1)..(now + 1)) {
            if (step <= lastUsedStep) continue
            val expected = codeAt(secret, step).toByteArray(StandardCharsets.US_ASCII)
            if (MessageDigest.isEqual(expected, clean.toByteArray(StandardCharsets.US_ASCII))) return step
        }
        return null
    }

    fun otpauthUri(issuer: String, account: String, secret: ByteArray): String {
        fun enc(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")
        return "otpauth://totp/${enc(issuer)}:${enc(account)}?secret=${base32(secret)}" +
            "&issuer=${enc(issuer)}&algorithm=SHA1&digits=$DIGITS&period=$PERIOD_SECONDS"
    }

    fun base32(bytes: ByteArray): String {
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                out.append(BASE32[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) out.append(BASE32[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }

    fun base32Decode(text: String): ByteArray {
        val clean = text.uppercase().filter { it != '=' && !it.isWhitespace() }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (char in clean) {
            val value = BASE32.indexOf(char)
            require(value >= 0) { "Invalid base32 character" }
            buffer = (buffer shl 5) or value
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
        }
        return out.toByteArray()
    }
}
