package features.days

import database.tables.HabitType
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Request and response models for daily records */

@Serializable
data class DayValuesRequest(
    val values: Map<String, Double>,
)

@Serializable
data class DayEntryRequest(
    val date: String,
    val values: Map<String, Double>,
)

@Serializable
data class DaysBatchRequest(
    val days: List<DayEntryRequest>,
)

@Serializable
data class DayResponse(
    val date: String,
    val values: Map<String, Double>,
    val validated: Boolean,
)

data class DayRow(
    val day: LocalDate,
    val values: Map<HabitType, Double>,
    val validated: Boolean,
) {
    fun toResponse() = DayResponse(day.toString(), values.mapKeys { it.key.name }, validated)
}
