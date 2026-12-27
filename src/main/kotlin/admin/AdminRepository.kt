package admin

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.OffsetDateTime

/** Admin accounts, admin sessions and the audit log (tables admin_user, admin_session, admin_audit) */

data class AdminRecord(
    val id: Long,
    val email: String,
    val passwordHash: String,
    val totpSecret: String,
    val totpLastStep: Long,
    val failedAttempts: Int,
    val lockedUntil: OffsetDateTime?,
    val disabled: Boolean,
    val lastLoginAt: OffsetDateTime?,
)

data class AdminSessionRecord(
    val tokenHash: String,
    val adminId: Long,
    val email: String,
    val disabled: Boolean,
    val csrfToken: String,
    val createdAt: OffsetDateTime,
    val lastSeenAt: OffsetDateTime,
    val expiresAt: OffsetDateTime,
)

data class AuditRecord(
    val id: Long,
    val adminEmail: String?,
    val action: String,
    val targetUserId: Long?,
    val details: String?,
    val ip: String?,
    val createdAt: OffsetDateTime?,
)

class AdminRepository(private val sql: Sql) {

    private val schemaLock = Mutex()
    @Volatile private var schemaReady = false

    /** Creates the admin tables on the first use, so an existing database needs no manual migration */
    private suspend fun db(): Sql {
        if (!schemaReady) schemaLock.withLock {
            if (!schemaReady) {
                SCHEMA.forEach { sql.execute(it) }
                schemaReady = true
            }
        }
        return sql
    }

    // --- Accounts ---

    suspend fun count(): Long = db().queryOne("SELECT count(*)::bigint AS n FROM admin_user") { it.long("n") } ?: 0L

    suspend fun findByEmail(email: String): AdminRecord? =
        db().queryOne("$SELECT_ADMIN WHERE lower(email) = lower($1)", email.trim()) { it.toAdmin() }

    suspend fun list(): List<AdminRecord> = db().query("$SELECT_ADMIN ORDER BY id") { it.toAdmin() }

    /** Creates the account, or gives it a new password and a new second factor. Its sessions are closed */
    suspend fun createOrReset(email: String, passwordHash: String, encryptedTotpSecret: String): Long {
        val id = db().queryOne(
            """
            INSERT INTO admin_user (email, password_hash, totp_secret)
            VALUES ($1, $2, $3)
            ON CONFLICT ((lower(email))) DO UPDATE SET
                password_hash = EXCLUDED.password_hash,
                totp_secret = EXCLUDED.totp_secret,
                totp_last_step = 0,
                failed_attempts = 0,
                locked_until = NULL,
                disabled = false
            RETURNING id
            """.trimIndent(),
            email.trim(), passwordHash, encryptedTotpSecret,
        ) { it.long("id") } ?: error("Admin account not saved")
        db().execute("DELETE FROM admin_session WHERE admin_id = $1", id)
        return id
    }

    suspend fun setDisabled(email: String, disabled: Boolean): Boolean {
        val changed = db().execute("UPDATE admin_user SET disabled = $2 WHERE lower(email) = lower($1)", email.trim(), disabled)
        if (disabled) db().execute(
            "DELETE FROM admin_session WHERE admin_id IN (SELECT id FROM admin_user WHERE lower(email) = lower($1))",
            email.trim(),
        )
        return changed > 0
    }

    /** One more failed login; the account locks for lockMinutes once maxAttempts is reached */
    suspend fun registerFailure(id: Long, maxAttempts: Int, lockMinutes: Int) {
        db().execute(
            """
            UPDATE admin_user SET
                failed_attempts = failed_attempts + 1,
                locked_until = CASE WHEN failed_attempts + 1 >= $2 THEN now() + make_interval(mins => $3) ELSE locked_until END
            WHERE id = $1
            """.trimIndent(),
            id, maxAttempts, lockMinutes,
        )
    }

    /**
     * Marks a TOTP time step as used. Atomic: false when this step (or a later one) was already used,
     * so the same code can never open two sessions
     */
    suspend fun useTotpStep(id: Long, step: Long): Boolean =
        db().execute("UPDATE admin_user SET totp_last_step = $2 WHERE id = $1 AND totp_last_step < $2", id, step) > 0

    suspend fun loginSucceeded(id: Long) {
        db().execute("UPDATE admin_user SET failed_attempts = 0, locked_until = NULL, last_login_at = now() WHERE id = $1", id)
    }

    // --- Sessions ---

    suspend fun createSession(tokenHash: String, adminId: Long, csrfToken: String, ip: String, userAgent: String, expiresAt: OffsetDateTime) {
        db().execute(
            "INSERT INTO admin_session (token_hash, admin_id, csrf_token, ip, user_agent, expires_at) VALUES ($1, $2, $3, $4, $5, $6)",
            tokenHash, adminId, csrfToken, ip, userAgent.take(300), expiresAt,
        )
        // At most 5 open sessions per admin, the oldest go first
        db().execute(
            """
            DELETE FROM admin_session WHERE admin_id = $1 AND token_hash NOT IN (
                SELECT token_hash FROM admin_session WHERE admin_id = $1 ORDER BY created_at DESC LIMIT 5
            )
            """.trimIndent(),
            adminId,
        )
    }

    suspend fun findSession(tokenHash: String): AdminSessionRecord? = db().queryOne(
        """
        SELECT s.token_hash, s.admin_id, a.email, a.disabled, s.csrf_token, s.created_at, s.last_seen_at, s.expires_at
        FROM admin_session s JOIN admin_user a ON a.id = s.admin_id
        WHERE s.token_hash = $1
        """.trimIndent(),
        tokenHash,
    ) { row ->
        AdminSessionRecord(
            tokenHash = row.str("token_hash")!!,
            adminId = row.long("admin_id"),
            email = row.str("email")!!,
            disabled = row.bool("disabled"),
            csrfToken = row.str("csrf_token")!!,
            createdAt = row.time("created_at")!!,
            lastSeenAt = row.time("last_seen_at")!!,
            expiresAt = row.time("expires_at")!!,
        )
    }

    suspend fun touchSession(tokenHash: String) {
        db().execute("UPDATE admin_session SET last_seen_at = now() WHERE token_hash = $1", tokenHash)
    }

    suspend fun deleteSession(tokenHash: String) {
        db().execute("DELETE FROM admin_session WHERE token_hash = $1", tokenHash)
    }

    suspend fun deleteDeadSessions(idleMinutes: Long): Long = db().execute(
        "DELETE FROM admin_session WHERE expires_at < now() OR last_seen_at < now() - make_interval(mins => $1)",
        idleMinutes.toInt(),
    )

    // --- Audit log ---

    suspend fun audit(adminId: Long?, email: String?, action: String, targetUserId: Long?, details: String?, ip: String?) {
        // Values are never null in the bind list: missing ones become empty text, turned back into NULL by NULLIF
        db().execute(
            """
            INSERT INTO admin_audit (admin_id, admin_email, action, target_user_id, details, ip)
            VALUES (NULLIF($1, 0), NULLIF($2, ''), $3, NULLIF($4, 0), NULLIF($5, ''), NULLIF($6, ''))
            """.trimIndent(),
            adminId ?: 0L, email.orEmpty(), action, targetUserId ?: 0L, details.orEmpty().take(1000), ip.orEmpty(),
        )
    }

    suspend fun listAudit(limit: Int, targetUserId: Long? = null): List<AuditRecord> {
        val where = if (targetUserId != null) "WHERE target_user_id = $2" else ""
        val params: Array<Any> = if (targetUserId != null) arrayOf(limit, targetUserId) else arrayOf(limit)
        return db().query(
            "SELECT id, admin_email, action, target_user_id, details, ip, created_at FROM admin_audit $where ORDER BY id DESC LIMIT $1",
            *params,
        ) { row ->
            AuditRecord(
                id = row.long("id"),
                adminEmail = row.str("admin_email"),
                action = row.str("action")!!,
                targetUserId = row.longOrNull("target_user_id"),
                details = row.str("details"),
                ip = row.str("ip"),
                createdAt = row.time("created_at"),
            )
        }
    }

    private fun io.r2dbc.spi.Row.toAdmin() = AdminRecord(
        id = long("id"),
        email = str("email")!!,
        passwordHash = str("password_hash")!!,
        totpSecret = str("totp_secret")!!,
        totpLastStep = long("totp_last_step"),
        failedAttempts = int("failed_attempts"),
        lockedUntil = time("locked_until"),
        disabled = bool("disabled"),
        lastLoginAt = time("last_login_at"),
    )

    private companion object {
        const val SELECT_ADMIN =
            "SELECT id, email, password_hash, totp_secret, totp_last_step, failed_attempts, locked_until, disabled, last_login_at FROM admin_user"

        // Same tables as database/init.sql, safe to run again
        val SCHEMA = listOf(
            """
            CREATE TABLE IF NOT EXISTS admin_user (
                id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                email text NOT NULL,
                password_hash text NOT NULL,
                totp_secret text NOT NULL,
                totp_last_step bigint NOT NULL DEFAULT 0,
                failed_attempts integer NOT NULL DEFAULT 0,
                locked_until timestamptz,
                disabled boolean NOT NULL DEFAULT false,
                last_login_at timestamptz,
                created_at timestamptz NOT NULL DEFAULT now()
            )
            """.trimIndent(),
            "CREATE UNIQUE INDEX IF NOT EXISTS admin_user_email_lower_key ON admin_user (lower(email))",
            """
            CREATE TABLE IF NOT EXISTS admin_session (
                token_hash text PRIMARY KEY,
                admin_id BIGINT NOT NULL REFERENCES admin_user(id) ON DELETE CASCADE,
                csrf_token text NOT NULL,
                ip text,
                user_agent text,
                created_at timestamptz NOT NULL DEFAULT now(),
                last_seen_at timestamptz NOT NULL DEFAULT now(),
                expires_at timestamptz NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS admin_session_admin_id_idx ON admin_session (admin_id)",
            """
            CREATE TABLE IF NOT EXISTS admin_audit (
                id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                admin_id BIGINT REFERENCES admin_user(id) ON DELETE SET NULL,
                admin_email text,
                action text NOT NULL,
                target_user_id BIGINT,
                details text,
                ip text,
                created_at timestamptz NOT NULL DEFAULT now()
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS admin_audit_target_idx ON admin_audit (target_user_id)",
        )
    }
}
