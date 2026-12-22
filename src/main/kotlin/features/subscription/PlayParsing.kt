package features.subscription

import database.tables.SubscriptionState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** Reads the subscriptionsv2 answer of the Google Play Developer API */

object PlayParsing {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String): PlaySubscription? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null

        // A purchase can have several line items after an upgrade: the one that ends last wins
        val item = root["lineItems"]?.jsonArray
            ?.mapNotNull { it as? JsonObject }
            ?.mapNotNull { line -> line.expiry()?.let { line to it } }
            ?.maxByOrNull { it.second }
            ?: return null

        val (line, expiresAt) = item
        val productId = line.string("productId") ?: return null
        return PlaySubscription(
            state = stateOf(root.string("subscriptionState")),
            productId = productId,
            basePlanId = line["offerDetails"]?.jsonObject?.string("basePlanId"),
            expiresAt = expiresAt,
            autoRenewing = line["autoRenewingPlan"]?.jsonObject?.get("autoRenewEnabled")?.jsonPrimitive?.booleanOrNull ?: false,
            acknowledged = root.string("acknowledgementState") == "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
            obfuscatedAccountId = root["externalAccountIdentifiers"]?.jsonObject?.string("obfuscatedExternalAccountId"),
        )
    }

    fun stateOf(value: String?): SubscriptionState = when (value) {
        "SUBSCRIPTION_STATE_PENDING" -> SubscriptionState.PENDING
        "SUBSCRIPTION_STATE_ACTIVE" -> SubscriptionState.ACTIVE
        "SUBSCRIPTION_STATE_IN_GRACE_PERIOD" -> SubscriptionState.GRACE_PERIOD
        "SUBSCRIPTION_STATE_ON_HOLD" -> SubscriptionState.ON_HOLD
        "SUBSCRIPTION_STATE_PAUSED" -> SubscriptionState.PAUSED
        "SUBSCRIPTION_STATE_CANCELED" -> SubscriptionState.CANCELED
        else -> SubscriptionState.EXPIRED
    }

    fun planOf(basePlanId: String?): String? = when {
        basePlanId == null -> null
        basePlanId.contains("year", ignoreCase = true) || basePlanId.contains("annual", ignoreCase = true) -> "YEARLY"
        basePlanId.contains("month", ignoreCase = true) -> "MONTHLY"
        else -> null
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.expiry(): OffsetDateTime? {
        val raw = string("expiryTime") ?: return null
        return try {
            OffsetDateTime.parse(raw)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
