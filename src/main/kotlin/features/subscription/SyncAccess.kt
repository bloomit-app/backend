package features.subscription

import common.PremiumRequiredException
import features.duo.DuoRepository

/** Cloud sync is open to Premium users, and to members of a duo while the partner is Premium */

class SyncAccess(
    private val subscriptionService: SubscriptionService,
    private val duoRepository: DuoRepository,
) {
    suspend fun isEnabled(userId: Long): Boolean {
        if (subscriptionService.isPremium(userId)) return true
        val partnerId = duoRepository.membership(userId)?.partnerId ?: return false
        return subscriptionService.isPremium(partnerId)
    }

    suspend fun require(userId: Long) {
        if (!isEnabled(userId)) throw PremiumRequiredException("Cloud sync needs Bloomit Premium.")
    }
}
