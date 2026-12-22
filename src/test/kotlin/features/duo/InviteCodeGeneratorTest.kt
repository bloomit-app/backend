package features.duo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests for the invite codes of the shared tree */

class InviteCodeGeneratorTest {
    private val generator = InviteCodeGenerator()

    @Test
    fun `codes have 6 characters from the readable alphabet`() {
        repeat(500) {
            val code = generator.generate()
            assertEquals(InviteCodeGenerator.LENGTH, code.length)
            assertTrue(InviteCodeGenerator.isWellFormed(code), code)
        }
    }

    @Test
    fun `codes are not repeated in a small sample`() {
        val codes = List(1_000) { generator.generate() }.toSet()
        assertTrue(codes.size > 990)
    }

    @Test
    fun `typed codes are normalized`() {
        assertEquals("ABC234", InviteCodeGenerator.normalize(" abc-234 "))
    }

    @Test
    fun `confusing characters are refused`() {
        assertFalse(InviteCodeGenerator.isWellFormed("ABCD0O"))
        assertFalse(InviteCodeGenerator.isWellFormed("ABCDI1"))
        assertFalse(InviteCodeGenerator.isWellFormed("ABC23"))
    }
}
