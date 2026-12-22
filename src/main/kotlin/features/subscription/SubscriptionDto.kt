package features.subscription

import database.tables.SubscriptionState
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

/** Request and response models for the Premium subscription */

@Serializable
data class GooglePlayPurchaseRequest(
    val productId: String,
    val purchaseToken: String,
) {
    override fun toString() = "GooglePlayPurchaseRequest(productId=$productId, purchaseToken=<redacted>)"
}

@Serializable
data class SubscriptionResponse(
    val active: Boolean,
    val plan: String? = null,
    val state: String? = null,
    val expiresAt: String? = null,
    val autoRenewing: Boolean = false,
) {
    companion object {
        val NONE = SubscriptionResponse(active = false)
    }
}

data class SubscriptionRecord(
    val userId: Long,
    val platform: String,
    val productId: String,
    val basePlanId: String?,
    val purchaseToken: String?,
    val state: SubscriptionState,
    val expiresAt: OffsetDateTime,
    val autoRenewing: Boolean,
    val checkedAt: OffsetDateTime,
)

/** Subscription as described by the Google Play Developer API */
data class PlaySubscription(
    val state: SubscriptionState,
    val productId: String,
    val basePlanId: String?,
    val expiresAt: OffsetDateTime,
    val autoRenewing: Boolean,
    val acknowledged: Boolean,
    val obfuscatedAccountId: String?,
)
