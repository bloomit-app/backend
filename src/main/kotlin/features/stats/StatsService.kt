package features.stats

import common.ValidationException
import features.days.DayRepository
import features.days.DayService
import features.habits.HabitService
import features.subscription.SubscriptionService
import features.subscription.SyncAccess

/** Statistics over the synced days */

class StatsService(
    private val dayRepository: DayRepository,
    private val dayService: DayService,
    private val habitService: HabitService,
    private val subscriptionService: SubscriptionService,
    private val syncAccess: SyncAccess,
) {
    suspend fun stats(userId: Long, rawDays: String?): StatsResponse {
        syncAccess.require(userId)
        val windowDays = rawDays?.toIntOrNull() ?: DEFAULT_DAYS
        if (windowDays !in 1..MAX_DAYS) {
            throw ValidationException("days", "out_of_range", "days must be between 1 and $MAX_DAYS.")
        }
        val today = dayService.today(userId)
        val rows = dayRepository.range(userId, today.minusDays(windowDays * 2L - 1), today)
        val visible = habitService.visible(userId, subscriptionService.isPremium(userId))
        return StatsCalculator.compute(rows, visible, today, windowDays).toResponse()
    }

    private companion object {
        const val DEFAULT_DAYS = 7
        const val MAX_DAYS = 365
    }
}
