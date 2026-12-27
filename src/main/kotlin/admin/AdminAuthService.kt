package admin

import org.slf4j.LoggerFactory
import security.PasswordHasher
import security.TokenHasher
import java.time.Clock
import java.time.OffsetDateTime

/**
 * Admin sign in: password (Argon2id) and TOTP code, both always required.
 * Sessions are random 256 bit tokens, only their SHA-256 hash is stored. They end after
 * an idle time (30 min by default) and at the latest after a maximum lifetime (8 h).
 */

data class AdminSession(
    val adminId: Long,
    val email: String,
    val csrfToken: String,
    val tokenHash: String,
    val expiresAt: OffsetDateTime,
    val idleExpiresAt: OffsetDateTime,
)

data class NewAdminSession(val token: String, val session: AdminSession)

class AdminLoginException : Exception("Invalid credentials")

class AdminAuthService(
    private val repository: AdminRepository,
    private val passwordHasher: PasswordHasher,
    private val tokenHasher: TokenHasher,
    private val secretBox: SecretBox,
    private val config: AdminConfig,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // Checked when the email is unknown, so the answer takes the same time as for a real account
    @Volatile private var dummyHash: String? = null

    /** Throws AdminLoginException for every kind of failure, without saying which part was wrong */
    suspend fun login(email: String, password: String, code: String, ip: String, userAgent: String): NewAdminSession {
        val admin = repository.findByEmail(email)
        if (admin == null) {
            passwordHasher.verify(password, dummy())
            repository.audit(null, email.take(120), "login_failed", null, "unknown account", ip)
            throw AdminLoginException()
        }

        val now = now()
        val locked = admin.lockedUntil?.isAfter(now) == true
        val passwordOk = passwordHasher.verify(password, admin.passwordHash)
        val step = if (passwordOk && !locked && !admin.disabled) {
            val secret = try {
                secretBox.decrypt(admin.totpSecret)
            } catch (e: Exception) {
                log.error("TOTP secret of admin ${admin.id} can't be decrypted: check ADMIN_SECRET_KEY")
                null
            }
            secret?.let { Totp.verify(it, code, clock.instant().epochSecond, admin.totpLastStep) }
        } else {
            null
        }

        if (step == null || !repository.useTotpStep(admin.id, step)) {
            repository.registerFailure(admin.id, MAX_ATTEMPTS, LOCK_MINUTES)
            val reason = when {
                admin.disabled -> "disabled account"
                locked -> "locked account"
                !passwordOk -> "wrong password"
                else -> "wrong or reused code"
            }
            repository.audit(admin.id, admin.email, "login_failed", null, reason, ip)
            throw AdminLoginException()
        }

        repository.loginSucceeded(admin.id)
        val token = tokenHasher.generate()
        val csrf = tokenHasher.generate()
        val expiresAt = now.plus(config.sessionMax)
        val tokenHash = tokenHasher.hash(token)
        repository.createSession(tokenHash, admin.id, csrf, ip, userAgent, expiresAt)
        repository.audit(admin.id, admin.email, "login", null, null, ip)
        return NewAdminSession(
            token = token,
            session = AdminSession(admin.id, admin.email, csrf, tokenHash, expiresAt, idleEnd(now, expiresAt)),
        )
    }

    /** The session behind a cookie, or null when it is unknown, expired, idle for too long or its account is disabled */
    suspend fun authenticate(rawToken: String?): AdminSession? {
        if (rawToken.isNullOrBlank() || rawToken.length > 100) return null
        val tokenHash = tokenHasher.hash(rawToken)
        val record = repository.findSession(tokenHash) ?: return null
        val now = now()
        val idleLimit = record.lastSeenAt.plus(config.sessionIdle)
        if (record.disabled || record.expiresAt.isBefore(now) || idleLimit.isBefore(now)) {
            repository.deleteSession(tokenHash)
            return null
        }
        // One write per minute at most
        if (record.lastSeenAt.isBefore(now.minusSeconds(60))) repository.touchSession(tokenHash)
        return AdminSession(record.adminId, record.email, record.csrfToken, tokenHash, record.expiresAt, idleEnd(now, record.expiresAt))
    }

    /** A fresh TOTP code, asked again before an action that can't be undone (account deletion) */
    suspend fun confirmWithCode(session: AdminSession, code: String): Boolean {
        val admin = repository.findByEmail(session.email) ?: return false
        if (admin.disabled) return false
        val secret = runCatching { secretBox.decrypt(admin.totpSecret) }.getOrNull() ?: return false
        val step = Totp.verify(secret, code, clock.instant().epochSecond, admin.totpLastStep) ?: return false
        return repository.useTotpStep(admin.id, step)
    }

    suspend fun logout(session: AdminSession, ip: String) {
        repository.deleteSession(session.tokenHash)
        repository.audit(session.adminId, session.email, "logout", null, null, ip)
    }

    private fun idleEnd(now: OffsetDateTime, expiresAt: OffsetDateTime): OffsetDateTime =
        minOf(now.plus(config.sessionIdle), expiresAt)

    private suspend fun dummy(): String = dummyHash ?: passwordHasher.hash(tokenHasher.generate()).also { dummyHash = it }

    private fun now(): OffsetDateTime = OffsetDateTime.now(clock)

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val LOCK_MINUTES = 15
    }
}
