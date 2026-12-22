package database.tables

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.date
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/** One row per user and day, with one nullable column per habit */

object DailyRecords : Table("daily_record") {
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE)
    val day = date("day")
    val steps = double("steps").nullable()
    val water = double("water").nullable()
    val nutrition = double("nutrition").nullable()
    val sleep = double("sleep").nullable()
    val fasting = double("fasting").nullable()
    val breathing = double("breathing").nullable()
    val validated = bool("validated")
    val updatedAt = timestampWithTimeZone("updated_at")

    override val primaryKey = PrimaryKey(userId, day)

    fun columnOf(habit: HabitType) = when (habit) {
        HabitType.STEPS -> steps
        HabitType.WATER -> water
        HabitType.NUTRITION -> nutrition
        HabitType.SLEEP -> sleep
        HabitType.FASTING -> fasting
        HabitType.BREATHING -> breathing
    }
}
