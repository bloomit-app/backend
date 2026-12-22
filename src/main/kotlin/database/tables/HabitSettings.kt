package database.tables

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

/** Active state and daily goal of each habit, only rows that differ from the defaults are stored */

object HabitSettings : Table("habit_setting") {
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE)
    val habit = pgEnumeration(
        name = "habit",
        sqlTypeName = "habit_type",
        fromDb = { HabitType.fromDb(it as String) },
        toDb = { it.db },
    )
    val active = bool("active")
    val goal = double("goal")

    override val primaryKey = PrimaryKey(userId, habit)
}
