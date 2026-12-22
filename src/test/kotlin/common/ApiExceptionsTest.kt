package common

import io.ktor.http.HttpStatusCode
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Tests for API error types and for date and time zone parsing */

class ApiExceptionsTest {
    @Test
    fun `validation exception is 422 and keeps field errors`() {
        val error = FieldError("displayName", "invalid_format", "bad")
        val e = ValidationException(listOf(error))
        assertEquals(HttpStatusCode.UnprocessableEntity, e.status)
        assertEquals("validation_failed", e.code)
        assertEquals(listOf(error), e.errors)
    }

    @Test
    fun `conflict, unauthorized, forbidden and not found use the right status`() {
        assertEquals(HttpStatusCode.Conflict, ConflictException("c", "m").status)
        assertEquals(HttpStatusCode.Unauthorized, UnauthorizedException("c", "m").status)
        assertEquals(HttpStatusCode.Forbidden, ForbiddenException("c", "m").status)
        assertEquals(HttpStatusCode.NotFound, NotFoundException("c", "m").status)
    }

    @Test
    fun `premium required is a 403 with its own code`() {
        val e = PremiumRequiredException()
        assertEquals(HttpStatusCode.Forbidden, e.status)
        assertEquals("premium_required", e.code)
    }

    @Test
    fun `dates are parsed only in the ISO format`() {
        assertEquals(LocalDate.of(2026, 12, 24), "2026-12-24".toLocalDateOrNull())
        assertNull("24/12/2026".toLocalDateOrNull())
        assertNull("2026-02-30".toLocalDateOrNull())
        assertNull((null as String?).toLocalDateOrNull())
    }

    @Test
    fun `requireLocalDate names the field in the error`() {
        val e = assertFailsWith<ValidationException> { "nope".requireLocalDate("from") }
        assertEquals("from", e.errors?.single()?.field)
    }

    @Test
    fun `time zones are parsed by name`() {
        assertEquals("Europe/Brussels", "Europe/Brussels".toZoneIdOrNull()?.id)
        assertNull("Mars/Olympus".toZoneIdOrNull())
        assertNull("".toZoneIdOrNull())
    }
}
