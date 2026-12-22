package features.duo

import java.security.SecureRandom

/** Short invite codes that are easy to read aloud (no 0, O, 1, I or L) */

class InviteCodeGenerator(private val random: SecureRandom = SecureRandom()) {
    fun generate(): String = buildString(LENGTH) {
        repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }

    companion object {
        const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        const val LENGTH = 6

        /** Upper case without spaces or dashes, so "abc-234" and "ABC234" are the same code */
        fun normalize(raw: String): String = raw.uppercase().filter { it.isLetterOrDigit() }

        fun isWellFormed(code: String): Boolean = code.length == LENGTH && code.all { it in ALPHABET }
    }
}
