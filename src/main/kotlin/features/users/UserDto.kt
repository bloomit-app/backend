package features.users

import features.subscription.SubscriptionResponse
import kotlinx.serialization.Serializable

/** Request and response models for accounts and profiles (toString hides secrets) */

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    val displayName: String,
    val termsAccepted: Boolean,
    val timezone: String? = null,
    val deviceName: String? = null,
) {
    override fun toString() = "RegisterRequest(displayName=$displayName, timezone=$timezone, email=<redacted>, password=<redacted>)"
}

@Serializable
data class ProfileAnswers(
    val walkerType: String? = null,
    val walkFrequency: String? = null,
    val mainGoal: String? = null,
    val fitnessLevel: String? = null,
)

@Serializable
data class UpdateMeRequest(
    val displayName: String? = null,
    val timezone: String? = null,
    val onboardingDone: Boolean? = null,
    val profile: ProfileAnswers? = null,
    val species: String? = null,
    val decor: String? = null,
)

@Serializable
data class MeResponse(
    val id: Long,
    val email: String? = null,
    val displayName: String,
    val timezone: String,
    val onboardingDone: Boolean,
    val profile: ProfileAnswers,
    val species: String,
    val decor: String,
    val premium: SubscriptionResponse,
    val inDuo: Boolean,
    val syncEnabled: Boolean,
    val billingAccountId: String,
    val createdAt: String,
)

data class NewUser(
    val email: String,
    val password: String,
    val displayName: String,
    val timezone: String,
) {
    override fun toString() = "NewUser(displayName=$displayName, email=<redacted>, password=<redacted>)"
}

data class UserCredentials(val id: Long, val passwordHash: String?)
