package database.tables

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/** Premium subscription of a user, checked with Google Play */

object Subscriptions : Table("subscription") {
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE)
    val platform = text("platform")
    val productId = text("product_id")
    val basePlanId = text("base_plan_id").nullable()
    val purchaseToken = text("purchase_token").nullable().uniqueIndex()
    val state = pgEnumeration(
        name = "state",
        sqlTypeName = "subscription_state",
        fromDb = { SubscriptionState.fromDb(it as String) },
        toDb = { it.db },
    )
    val expiresAt = timestampWithTimeZone("expires_at")
    val autoRenewing = bool("auto_renewing")
    val checkedAt = timestampWithTimeZone("checked_at")

    override val primaryKey = PrimaryKey(userId)
}
