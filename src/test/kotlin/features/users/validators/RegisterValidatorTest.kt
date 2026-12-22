package features.users.validators

import common.FieldError
import common.ValidationException
import features.users.RegisterRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Tests for registration rules: email, password, display name, terms and time zone */

class RegisterValidatorTest {
    private fun request(
        email: String = "lea@example.com",
        password: String = "a-long-passphrase",
        displayName: String = "Lea",
        termsAccepted: Boolean = true,
        timezone: String? = "Europe/Brussels",
    ) = RegisterRequest(email, password, displayName, termsAccepted, timezone)

    private fun errorsOf(request: RegisterRequest): List<FieldError> =
        assertFailsWith<ValidationException> { RegisterValidator.validate(request) }.errors.orEmpty()

    private fun List<FieldError>.has(field: String, code: String) = any { it.field == field && it.code == code }

    @Test
    fun `valid request is cleaned`() {
        val user = RegisterValidator.validate(request(email = "  Lea@Example.COM ", displayName = "  Lea  "))
        assertEquals("lea@example.com", user.email)
        assertEquals("Lea", user.displayName)
        assertEquals("Europe/Brussels", user.timezone)
    }

    @Test
    fun `missing time zone falls back to UTC`() {
        assertEquals("UTC", RegisterValidator.validate(request(timezone = null)).timezone)
    }

    @Test
    fun `unknown time zone is refused`() {
        assertTrue(errorsOf(request(timezone = "Moon/Base")).has("timezone", "invalid_timezone"))
    }

    @Test
    fun `email must look like an email`() {
        for (bad in listOf("", "no-at-sign", "a@b", "two@@example.com", "space in@example.com")) {
            assertTrue(errorsOf(request(email = bad)).has("email", "invalid_format"), "email '$bad'")
        }
    }

    @Test
    fun `password length is checked in characters`() {
        assertTrue(errorsOf(request(password = "short")).has("password", "too_short"))
        assertTrue(errorsOf(request(password = "a".repeat(129))).has("password", "too_long"))
        RegisterValidator.validate(request(password = "a".repeat(128)))
    }

    @Test
    fun `display name must be 1 to 40 characters without control characters`() {
        for (bad in listOf("", "   ", "a".repeat(41), "bad\u0007name")) {
            assertTrue(errorsOf(request(displayName = bad)).has("displayName", "invalid_format"), "name '$bad'")
        }
        RegisterValidator.validate(request(displayName = "a".repeat(40)))
    }

    @Test
    fun `terms must be accepted`() {
        assertTrue(errorsOf(request(termsAccepted = false)).has("termsAccepted", "must_be_accepted"))
    }

    @Test
    fun `all errors are returned at once`() {
        val errors = errorsOf(request(email = "bad", password = "x", displayName = "", termsAccepted = false))
        assertEquals(setOf("email", "password", "displayName", "termsAccepted"), errors.map { it.field }.toSet())
    }

    @Test
    fun `toString hides email and password`() {
        val text = request(email = "secret@example.com", password = "my-secret-pass").toString()
        assertTrue("secret@example.com" !in text && "my-secret-pass" !in text)
    }
}
