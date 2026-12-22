package features.days

import common.NotFoundException
import common.ValidationException
import common.toLocalDateOrNull
import database.tables.HabitType
import features.habits.HabitRules
import features.habits.HabitSetting
import features.habits.HabitService
import features.subscription.SubscriptionService
import features.subscription.SyncAccess
import features.users.UserRepository
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Saves and reads daily records, and decides if a day is validated */

class DayService(
    private val repository: DayRepository,
    private val habitService: HabitService,
    private val subscriptionService: SubscriptionService,
    private val userRepository: UserRepository,
    private val syncAccess: SyncAccess,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun save(userId: Long, day: LocalDate, request: DayValuesRequest): DayResponse {
        syncAccess.require(userId)
        DayValidator.checkDate(day, today(userId))
        val values = DayValidator.parseValues(request.values)
        return saveOne(userId, day, values, visibleHabits(userId)).toResponse()
    }

    suspend fun saveBatch(userId: Long, request: DaysBatchRequest): List<DayResponse> {
        syncAccess.require(userId)
        if (request.days.size > DayValidator.MAX_BATCH_SIZE) {
            throw ValidationException("days", "too_many", "Send at most ${DayValidator.MAX_BATCH_SIZE} days at once.")
        }
        val today = today(userId)
        val visible = visibleHabits(userId)
        val parsed = request.days.mapIndexed { index, entry ->
            val day = entry.date.toLocalDateOrNull()
                ?: throw ValidationException("days[$index].date", "invalid_date", "Use a date like 2026-12-24.")
            DayValidator.checkDate(day, today, "days[$index].date")
            day to DayValidator.parseValues(entry.values, "days[$index].values")
        }
        return parsed.map { (day, values) -> saveOne(userId, day, values, visible).toResponse() }
    }

    suspend fun list(userId: Long, from: LocalDate, to: LocalDate): List<DayResponse> {
        syncAccess.require(userId)
        if (from.isAfter(to)) throw ValidationException("from", "invalid_range", "from must be before to.")
        if (ChronoUnit.DAYS.between(from, to) > MAX_RANGE_DAYS) {
            throw ValidationException("to", "range_too_long", "Ask for at most $MAX_RANGE_DAYS days at once.")
        }
        return repository.range(userId, from, to).map { it.toResponse() }
    }

    suspend fun today(userId: Long): LocalDate {
        val user = userRepository.findById(userId) ?: throw NotFoundException("user_not_found", "This account does not exist.")
        return LocalDate.now(clock.withZone(user.timezone))
    }

    private suspend fun visibleHabits(userId: Long) =
        habitService.visible(userId, subscriptionService.isPremium(userId))

    // Only the habits sent are replaced, the others keep their stored value
    private suspend fun saveOne(
        userId: Long,
        day: LocalDate,
        values: Map<HabitType, Double>,
        visible: List<HabitSetting>,
    ): DayRow {
        val merged = (repository.find(userId, day)?.values ?: emptyMap()) + values
        val row = DayRow(day, merged, HabitRules.isValidated(merged, visible))
        repository.save(userId, row)
        return row
    }

    private companion object {
        const val MAX_RANGE_DAYS = 400L
    }
}
