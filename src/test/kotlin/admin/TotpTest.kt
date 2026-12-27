package admin

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests for the TOTP codes of the admin panel (RFC 6238) */

class TotpTest {
    // Secret of the RFC 6238 test vectors (SHA-1)
    private val rfcSecret = "12345678901234567890".toByteArray()

    @Test
    fun `codes match the RFC 6238 test vectors`() {
        assertEquals("94287082", Totp.codeAt(rfcSecret, Totp.stepAt(59), digits = 8))
        assertEquals("07081804", Totp.codeAt(rfcSecret, Totp.stepAt(1_111_111_109), digits = 8))
        assertEquals("14050471", Totp.codeAt(rfcSecret, Totp.stepAt(1_111_111_111), digits = 8))
        assertEquals("287082", Totp.codeAt(rfcSecret, Totp.stepAt(59)))
    }

    @Test
    fun `a code is accepted one step before and after, not two`() {
        val now = 1_700_000_000L
        val step = Totp.stepAt(now)
        assertNotNull(Totp.verify(rfcSecret, Totp.codeAt(rfcSecret, step - 1), now, 0))
        assertNotNull(Totp.verify(rfcSecret, Totp.codeAt(rfcSecret, step + 1), now, 0))
        assertNull(Totp.verify(rfcSecret, Totp.codeAt(rfcSecret, step - 2), now, 0))
    }

    @Test
    fun `a used step can't be used again`() {
        val now = 1_700_000_000L
        val step = Totp.stepAt(now)
        val code = Totp.codeAt(rfcSecret, step)
        assertEquals(step, Totp.verify(rfcSecret, code, now, step - 1))
        assertNull(Totp.verify(rfcSecret, code, now, step))
    }

    @Test
    fun `wrong or malformed codes are refused`() {
        assertNull(Totp.verify(rfcSecret, "12345", 59, 0))
        assertNull(Totp.verify(rfcSecret, "abcdef", 59, 0))
        val right = Totp.codeAt(rfcSecret, Totp.stepAt(59))
        val wrong = right.map { if (it == '9') '0' else it + 1 }.joinToString("")
        assertNull(Totp.verify(rfcSecret, wrong, 59, 0))
    }

    @Test
    fun `spaces in a typed code are ignored`() {
        val code = Totp.codeAt(rfcSecret, Totp.stepAt(59))
        assertNotNull(Totp.verify(rfcSecret, code.substring(0, 3) + " " + code.substring(3), 59, 0))
    }

    @Test
    fun `base32 round trip and otpauth uri`() {
        val secret = Totp.newSecret()
        assertContentEquals(secret, Totp.base32Decode(Totp.base32(secret)))
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", Totp.base32(rfcSecret))
        val uri = Totp.otpauthUri("Bloomit Admin", "lea@example.com", rfcSecret)
        assertTrue(uri.startsWith("otpauth://totp/Bloomit%20Admin:lea%40example.com?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"))
    }
}
