package features.progress

import features.days.DayRepository
import features.days.DayService
import features.subscription.SyncAccess

/** Computes the tree progress of a user from the synced days */

class ProgressService(
    private val dayRepository: DayRepository,
    private val dayService: DayService,
    private val syncAccess: SyncAccess,
) {
    suspend fun mine(userId: Long): ProgressResponse {
        syncAccess.require(userId)
        return compute(userId).toResponse()
    }

    suspend fun compute(userId: Long): Progress {
        val today = dayService.today(userId)
        val statuses = dayRepository.statuses(userId, today.minusDays(ProgressCalculator.MAX_DAYS)).toMap()
        return ProgressCalculator.compute(statuses, today)
    }
}
