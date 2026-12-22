package features.days

import common.FieldError
import common.ValidationException
import database.tables.HabitType
import features.habits.HabitRules
import java.time.LocalDate

/** Checks dates and values sent for a day */

object DayValidator {
    // Old days can be sent once, when a user moves to Premium and uploads the history of the phone
    const val MAX_DAYS_BACK = 400L
    const val MAX_BATCH_SIZE = 400

    fun checkDate(day: LocalDate, today: LocalDate, field: String = "date") {
        // One day ahead is allowed because the phone and the server may not agree on midnight
        if (day.isAfter(today.plusDays(1)) || day.isBefore(today.minusDays(MAX_DAYS_BACK))) {
            throw ValidationException(field, "out_of_range", "The date must be between ${today.minusDays(MAX_DAYS_BACK)} and ${today.plusDays(1)}.")
        }
    }

    fun parseValues(raw: Map<String, Double>, fieldPrefix: String = "values"): Map<HabitType, Double> {
        val errors = mutableListOf<FieldError>()
        val values = mutableMapOf<HabitType, Double>()
        raw.forEach { (key, value) ->
            val habit = HabitType.fromApi(key)
            when {
                habit == null -> errors += FieldError("$fieldPrefix.$key", "unknown_habit", "Unknown habit.")
                !value.isFinite() || value < 0 -> errors += FieldError("$fieldPrefix.$key", "invalid_value", "Value must be zero or more.")
                value > HabitRules.rule(habit).maxDailyValue ->
                    errors += FieldError("$fieldPrefix.$key", "too_high", "Value must be at most ${HabitRules.rule(habit).maxDailyValue}.")
                else -> values[habit] = value
            }
        }
        if (errors.isNotEmpty()) throw ValidationException(errors)
        return values
    }
}
