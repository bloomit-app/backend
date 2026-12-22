package features.auth.token

import common.UnauthorizedException
import org.slf4j.LoggerFactory
import security.SessionRevocationStore
import security.TokenHasher
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Creates, rotates and revokes refresh tokens */

class RefreshTokenService(
    private val tokenHasher: TokenHasher,
    private val repository: RefreshTokenRepository,
    private val revocationStore: SessionRevocationStore,
    private val accessTokenLifetime: Duration,
    private val tokenLifetime: Duration = Duration.ofDays(30),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    suspend fun create(userId: Long, deviceName: String?): IssuedRefreshToken {
        val rawToken = tokenHasher.generate()
        val expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plus(tokenLifetime)
        val sessionId = repository.insert(userId, tokenHasher.hash(rawToken), deviceName?.take(DEVICE_NAME_MAX_LENGTH), expiresAt)
        return IssuedRefreshToken(sessionId, rawToken, userId)
    }

    suspend fun rotate(rawToken: String): IssuedRefreshToken {
        val record = repository.findByHash(tokenHasher.hash(rawToken)) ?: throw invalidToken()

        // A revoked token used again was probably stolen: every session of the account is closed
        if (record.revokedAt != null) {
            log.warn("Reuse of a revoked refresh token, closing all sessions of user ${record.userId}")
            revokeAllSessions(record.userId)
            throw invalidToken()
        }
        if (record.expiresAt.isBefore(OffsetDateTime.now(ZoneOffset.UTC))) throw invalidToken()

        // False when another refresh won the race with the same token
        if (!repository.revoke(record.id)) throw invalidToken()
        revocationStore.revoke(record.id, accessTokenLifetime)

        return create(record.userId, record.deviceName)
    }

    suspend fun revoke(rawToken: String) {
        val record = repository.findByHash(tokenHasher.hash(rawToken)) ?: return
        repository.revoke(record.id)
        revocationStore.revoke(record.id, accessTokenLifetime)
    }

    suspend fun revokeSession(sessionId: Long) {
        repository.revoke(sessionId)
        revocationStore.revoke(sessionId, accessTokenLifetime)
    }

    suspend fun revokeAllSessions(userId: Long) {
        repository.revokeAllForUser(userId).forEach { revocationStore.revoke(it, accessTokenLifetime) }
    }

    private fun invalidToken() = UnauthorizedException("invalid_refresh_token", "The session is invalid or expired. Please log in again.")

    private companion object {
        const val DEVICE_NAME_MAX_LENGTH = 80
    }
}
