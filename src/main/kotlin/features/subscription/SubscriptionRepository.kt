package features.subscription

import database.tables.Subscriptions
import kotlinx.coroutines.flow.singleOrNull
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update

/** Database access for subscriptions */

class SubscriptionRepository(private val database: R2dbcDatabase) {
    suspend fun find(userId: Long): SubscriptionRecord? = suspendTransaction(database) {
        Subscriptions.selectAll().where { Subscriptions.userId eq userId }.singleOrNull()?.toRecord()
    }

    suspend fun findUserIdByToken(purchaseToken: String): Long? = suspendTransaction(database) {
        Subscriptions.selectAll()
            .where { Subscriptions.purchaseToken eq purchaseToken }
            .singleOrNull()
            ?.get(Subscriptions.userId)
            ?.value
    }

    suspend fun save(record: SubscriptionRecord) = suspendTransaction(database) {
        val updated = Subscriptions.update({ Subscriptions.userId eq record.userId }) {
            it[Subscriptions.platform] = record.platform
            it[Subscriptions.productId] = record.productId
            it[Subscriptions.basePlanId] = record.basePlanId
            it[Subscriptions.purchaseToken] = record.purchaseToken
            it[Subscriptions.state] = record.state
            it[Subscriptions.expiresAt] = record.expiresAt
            it[Subscriptions.autoRenewing] = record.autoRenewing
            it[Subscriptions.checkedAt] = record.checkedAt
        }
        if (updated == 0) {
            Subscriptions.insert {
                it[Subscriptions.userId] = record.userId
                it[Subscriptions.platform] = record.platform
                it[Subscriptions.productId] = record.productId
                it[Subscriptions.basePlanId] = record.basePlanId
                it[Subscriptions.purchaseToken] = record.purchaseToken
                it[Subscriptions.state] = record.state
                it[Subscriptions.expiresAt] = record.expiresAt
                it[Subscriptions.autoRenewing] = record.autoRenewing
                it[Subscriptions.checkedAt] = record.checkedAt
            }
        }
    }

    private fun ResultRow.toRecord() = SubscriptionRecord(
        userId = this[Subscriptions.userId].value,
        platform = this[Subscriptions.platform],
        productId = this[Subscriptions.productId],
        basePlanId = this[Subscriptions.basePlanId],
        purchaseToken = this[Subscriptions.purchaseToken],
        state = this[Subscriptions.state],
        expiresAt = this[Subscriptions.expiresAt],
        autoRenewing = this[Subscriptions.autoRenewing],
        checkedAt = this[Subscriptions.checkedAt],
    )
}
