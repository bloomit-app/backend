package features.habits

import database.tables.HabitSettings
import database.tables.HabitType
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update

/** Database access for habit settings */

class HabitRepository(private val database: R2dbcDatabase) {
    suspend fun findAll(userId: Long): Map<HabitType, HabitSetting> = suspendTransaction(database) {
        HabitSettings.selectAll()
            .where { HabitSettings.userId eq userId }
            .map { HabitSetting(it[HabitSettings.habit], it[HabitSettings.active], it[HabitSettings.goal]) }
            .toList()
            .associateBy { it.habit }
    }

    suspend fun save(userId: Long, setting: HabitSetting) = suspendTransaction(database) {
        val updated = HabitSettings.update({ (HabitSettings.userId eq userId) and (HabitSettings.habit eq setting.habit) }) {
            it[HabitSettings.active] = setting.active
            it[HabitSettings.goal] = setting.goal
        }
        if (updated == 0) {
            HabitSettings.insert {
                it[HabitSettings.userId] = userId
                it[HabitSettings.habit] = setting.habit
                it[HabitSettings.active] = setting.active
                it[HabitSettings.goal] = setting.goal
            }
        }
    }
}
