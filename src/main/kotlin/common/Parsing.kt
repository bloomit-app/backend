package common

import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** Safe parsing of path and query values */

fun String?.toLocalDateOrNull(): LocalDate? {
    if (this == null) return null
    return try {
        LocalDate.parse(this)
    } catch (_: DateTimeParseException) {
        null
    }
}

fun String?.toZoneIdOrNull(): ZoneId? {
    if (this.isNullOrBlank()) return null
    return try {
        ZoneId.of(this)
    } catch (_: DateTimeException) {
        null
    }
}

fun String?.requireLocalDate(field: String): LocalDate =
    toLocalDateOrNull() ?: throw ValidationException(field, "invalid_date", "$field must be a date like 2026-12-24.")
