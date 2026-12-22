package features.auth.token

import java.time.OffsetDateTime

/** Refresh token row as read from the database */

data class RefreshTokenRecord(
    val id: Long,
    val userId: Long,
    val deviceName: String?,
    val expiresAt: OffsetDateTime,
    val revokedAt: OffsetDateTime?,
)
