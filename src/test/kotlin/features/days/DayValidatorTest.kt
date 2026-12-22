package features.days

import common.ValidationException
import database.tables.HabitType
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Tests for the dates and values accepted for a day */

class DayValidatorTest {
    private val today = LocalDate.of(2026, 12, 22)

    @Test
    fun `today, tomorrow and old days are accepted`() {
        DayValidator.checkDate(today, today)
        DayValidator.checkDate(today.plusDays(1), today)
        DayValidator.checkDate(today.minusDays(DayValidator.MAX_DAYS_BACK), today)
    }

    @Test
    fun `days too far in the future or the past are refused`() {
        assertFailsWith<ValidationException> { DayValidator.checkDate(today.plusDays(2), today) }
        assertFailsWith<ValidationException> { DayValidator.checkDate(today.minusDays(DayValidator.MAX_DAYS_BACK + 1), today) }
    }

    @Test
    fun `habit keys are read without case`() {
        val values = DayValidator.parseValues(mapOf("steps" to 4_200.0, "WATER" to 1.25))
        assertEquals(mapOf(HabitType.STEPS to 4_200.0, HabitType.WATER to 1.25), values)
    }

    @Test
    fun `unknown habits, negative and absurd values are refused together`() {
        val e = assertFailsWith<ValidationException> {
            DayValidator.parseValues(mapOf("coffee" to 3.0, "STEPS" to -1.0, "SLEEP" to 30.0))
        }
        val codes = e.errors.orEmpty().associate { it.field to it.code }
        assertEquals("unknown_habit", codes["values.coffee"])
        assertEquals("invalid_value", codes["values.STEPS"])
        assertEquals("too_high", codes["values.SLEEP"])
    }

    @Test
    fun `infinite values are refused`() {
        val e = assertFailsWith<ValidationException> { DayValidator.parseValues(mapOf("WATER" to Double.POSITIVE_INFINITY)) }
        assertTrue(e.errors.orEmpty().any { it.code == "invalid_value" })
    }
}
