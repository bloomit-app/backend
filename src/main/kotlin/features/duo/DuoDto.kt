package features.duo

import features.progress.ProgressResponse
import kotlinx.serialization.Serializable

/** Request and response models for the shared tree */

@Serializable
data class InviteResponse(
    val code: String,
    val expiresAt: String,
)

@Serializable
data class JoinDuoRequest(
    val code: String,
)

@Serializable
data class PartnerResponse(
    val displayName: String,
    val streakDays: Int,
    val stage: String,
    val health: String,
    val todayValidated: Boolean,
)

@Serializable
data class DuoResponse(
    val partner: PartnerResponse? = null,
    val since: String? = null,
    // Tree that only grows on days validated by both members
    val shared: ProgressResponse? = null,
    // Only the expiry is known: the code itself is stored hashed
    val inviteExpiresAt: String? = null,
)
