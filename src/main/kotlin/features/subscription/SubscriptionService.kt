package features.subscription

import common.ApiException
import common.ConflictException
import common.ForbiddenException
import common.NotFoundException
import common.ValidationException
import database.tables.SubscriptionState
import io.ktor.http.HttpStatusCode
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.OffsetDateTime

/** Premium status: Google Play purchase checks, renewals and the optional test grant */

class SubscriptionService(
    private val repository: SubscriptionRepository,
    private val verifier: PlayStoreVerifier,
    private val config: GooglePlayConfig,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    suspend fun status(userId: Long): SubscriptionResponse {
        val record = repository.find(userId) ?: return SubscriptionResponse.NONE
        return toResponse(refreshIfStale(record))
    }

    suspend fun isPremium(userId: Long): Boolean = status(userId).active

    /** Value the app must send as obfuscatedAccountId, so a purchase cannot be moved to another account */
    fun billingAccountId(userId: Long): String = "bloomit-$userId"

    suspend fun verifyGooglePlay(userId: Long, request: GooglePlayPurchaseRequest): SubscriptionResponse {
        if (!verifier.enabled) {
            throw ApiException(HttpStatusCode.ServiceUnavailable, "billing_unavailable", "Purchase checks are not configured on this server.")
        }
        if (request.productId != config.productId) {
            throw ValidationException("productId", "unknown_product", "Unknown product.")
        }
        val owner = repository.findUserIdByToken(request.purchaseToken)
        if (owner != null && owner != userId) {
            throw ConflictException("purchase_already_linked", "This purchase is already linked to another account.")
        }

        val purchase = fetch(request.purchaseToken)
            ?: throw ValidationException("purchaseToken", "invalid_purchase", "Google Play does not know this purchase.")
        if (purchase.obfuscatedAccountId != null && purchase.obfuscatedAccountId != billingAccountId(userId)) {
            throw ForbiddenException("purchase_account_mismatch", "This purchase was made for another account.")
        }
        if (!purchase.acknowledged && purchase.state.givesAccess) {
            // Google refunds subscriptions that stay unacknowledged for 3 days
            runCatching { verifier.acknowledge(purchase.productId, request.purchaseToken) }
                .onFailure { log.warn("Acknowledge failed for user $userId", it) }
        }

        val record = SubscriptionRecord(
            userId = userId,
            platform = PLATFORM_GOOGLE_PLAY,
            productId = purchase.productId,
            basePlanId = purchase.basePlanId,
            purchaseToken = request.purchaseToken,
            state = purchase.state,
            expiresAt = purchase.expiresAt,
            autoRenewing = purchase.autoRenewing,
            checkedAt = now(),
        )
        repository.save(record)
        return toResponse(record)
    }

    /** Gives 30 days of Premium without payment, only when GOOGLE_PLAY_DEV_GRANT is true (tests) */
    suspend fun devGrant(userId: Long): SubscriptionResponse {
        if (!config.devGrantEnabled) throw NotFoundException("not_found", "This route does not exist.")
        val record = SubscriptionRecord(
            userId = userId,
            platform = PLATFORM_DEV,
            productId = config.productId,
            basePlanId = "monthly",
            purchaseToken = null,
            state = SubscriptionState.ACTIVE,
            expiresAt = now().plusDays(30),
            autoRenewing = false,
            checkedAt = now(),
        )
        repository.save(record)
        return toResponse(record)
    }

    private suspend fun refreshIfStale(record: SubscriptionRecord): SubscriptionRecord {
        val token = record.purchaseToken ?: return record
        val stale = record.expiresAt.isBefore(now()) || Duration.between(record.checkedAt, now()) > RECHECK_INTERVAL
        if (!stale || !verifier.enabled) return record

        return try {
            val purchase = verifier.fetch(token)
            val refreshed = if (purchase == null) {
                record.copy(state = SubscriptionState.EXPIRED, autoRenewing = false, checkedAt = now())
            } else {
                record.copy(
                    state = purchase.state,
                    basePlanId = purchase.basePlanId,
                    expiresAt = purchase.expiresAt,
                    autoRenewing = purchase.autoRenewing,
                    checkedAt = now(),
                )
            }
            repository.save(refreshed)
            refreshed
        } catch (e: PlayStoreUnavailableException) {
            log.warn("Google Play unavailable, keeping the stored subscription of user ${record.userId}: ${e.message}")
            record
        }
    }

    private suspend fun fetch(token: String): PlaySubscription? = try {
        verifier.fetch(token)
    } catch (e: PlayStoreUnavailableException) {
        throw ApiException(HttpStatusCode.ServiceUnavailable, "billing_unavailable", "Google Play is unavailable. Please try again later.")
    }

    private fun toResponse(record: SubscriptionRecord) = SubscriptionResponse(
        active = record.state.givesAccess && record.expiresAt.isAfter(now()),
        plan = PlayParsing.planOf(record.basePlanId),
        state = record.state.db,
        expiresAt = record.expiresAt.toString(),
        autoRenewing = record.autoRenewing,
    )

    private fun now(): OffsetDateTime = OffsetDateTime.now(clock)

    private companion object {
        const val PLATFORM_GOOGLE_PLAY = "google_play"
        const val PLATFORM_DEV = "dev"
        val RECHECK_INTERVAL: Duration = Duration.ofHours(12)
    }
}
