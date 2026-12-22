package features.days

import database.tables.DailyRecords
import database.tables.HabitType
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.singleOrNull
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Database access for daily records */

class DayRepository(private val database: R2dbcDatabase) {
    suspend fun find(userId: Long, day: LocalDate): DayRow? = suspendTransaction(database) {
        DailyRecords.selectAll()
            .where { (DailyRecords.userId eq userId) and (DailyRecords.day eq day) }
            .singleOrNull()
            ?.toRow()
    }

    suspend fun range(userId: Long, from: LocalDate, to: LocalDate): List<DayRow> = suspendTransaction(database) {
        DailyRecords.selectAll()
            .where { (DailyRecords.userId eq userId) and (DailyRecords.day greaterEq from) and (DailyRecords.day lessEq to) }
            .orderBy(DailyRecords.day to SortOrder.ASC)
            .map { it.toRow() }
            .toList()
    }

    /** Validated flag of every stored day, oldest first */
    suspend fun statuses(userId: Long, from: LocalDate): List<Pair<LocalDate, Boolean>> = suspendTransaction(database) {
        DailyRecords.selectAll()
            .where { (DailyRecords.userId eq userId) and (DailyRecords.day greaterEq from) }
            .orderBy(DailyRecords.day to SortOrder.ASC)
            .map { it[DailyRecords.day] to it[DailyRecords.validated] }
            .toList()
    }

    suspend fun save(userId: Long, row: DayRow) = suspendTransaction(database) {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val updated = DailyRecords.update({ (DailyRecords.userId eq userId) and (DailyRecords.day eq row.day) }) { statement ->
            HabitType.entries.forEach { habit -> statement[DailyRecords.columnOf(habit)] = row.values[habit] }
            statement[DailyRecords.validated] = row.validated
            statement[DailyRecords.updatedAt] = now
        }
        if (updated == 0) {
            DailyRecords.insert { statement ->
                statement[DailyRecords.userId] = userId
                statement[DailyRecords.day] = row.day
                HabitType.entries.forEach { habit -> statement[DailyRecords.columnOf(habit)] = row.values[habit] }
                statement[DailyRecords.validated] = row.validated
                statement[DailyRecords.updatedAt] = now
            }
        }
    }

    private fun ResultRow.toRow(): DayRow {
        val values = HabitType.entries.mapNotNull { habit -> this[DailyRecords.columnOf(habit)]?.let { habit to it } }.toMap()
        return DayRow(this[DailyRecords.day], values, this[DailyRecords.validated])
    }
}
