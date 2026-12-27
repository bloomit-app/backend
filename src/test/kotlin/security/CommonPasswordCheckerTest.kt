package security

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests for the local list of passwords that are too common */

class CommonPasswordCheckerTest {
    private val checker = CommonPasswordChecker(blocklist = setOf("password123", "soleil2024"))

    @Test
    fun `listed passwords are refused whatever the case`() {
        assertTrue(checker.isTooCommon("password123"))
        assertTrue(checker.isTooCommon("Soleil2024"))
    }

    @Test
    fun `passwords with 3 different characters or fewer are refused`() {
        assertTrue(checker.isTooCommon("aaaaaaaa"))
        assertTrue(checker.isTooCommon("abcabcabc"))
    }

    @Test
    fun `a long passphrase is accepted`() {
        assertFalse(checker.isTooCommon("a-long-garden-passphrase"))
    }

    @Test
    fun `the bundled list loads`() {
        assertTrue(CommonPasswordChecker().isTooCommon("00080000killers"))
    }
}
