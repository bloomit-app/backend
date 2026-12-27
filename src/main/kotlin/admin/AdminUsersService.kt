package admin

import common.ConflictException
import common.NotFoundException
import common.ValidationException
import features.auth.token.RefreshTokenService
import features.users.UserService
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** User management and usage numbers for the admin panel */

@Serializable
data class AdminUserRow(
    val id: Long,
    val email: String?,
    val displayName: String,
    val providers: List<String>,
    val createdAt: String?,
    val premium: Boolean,
    val premiumSource: String?,
    val premiumState: String?,
    val premiumUntil: String?,
    val inDuo: Boolean,
    val lastActiveAt: String?,
)

@Serializable
data class AdminUserPage(val users: List<AdminUserRow>, val total: Long, val page: Int, val pageSize: Int)

@Serializable
data class AdminSubscription(
    val platform: String,
    val productId: String,
    val basePlanId: String?,
    val state: String,
    val expiresAt: String?,
    val autoRenewing: Boolean,
    val checkedAt: String?,
    val active: Boolean,
    val hasPurchaseToken: Boolean,
)

@Serializable
data class AdminHabit(val habit: String, val active: Boolean, val goal: Double)

@Serializable
data class AdminSessionRow(val id: Long, val device: String?, val createdAt: String?, val expiresAt: String?, val revokedAt: String?)

@Serializable
data class AdminPartner(val id: Long, val displayName: String, val email: String?)

@Serializable
data class AdminDayStats(val days: Long, val validated: Long, val firstDay: String?, val lastDay: String?, val lastUpdate: String?)

@Serializable
data class AdminAuditRow(
    val id: Long,
    val adminEmail: String?,
    val action: String,
    val targetUserId: Long?,
    val details: String?,
    val ip: String?,
    val createdAt: String?,
)

@Serializable
data class AdminUserDetail(
    val user: AdminUserRow,
    val timezone: String,
    val onboardingDone: Boolean,
    val profile: Map<String, String?>,
    val species: String,
    val decor: String,
    val subscription: AdminSubscription?,
    val partner: AdminPartner?,
    val habits: List<AdminHabit>,
    val dayStats: AdminDayStats,
    val openSessions: Long,
    val sessions: List<AdminSessionRow>,
    val audit: List<AdminAuditRow>,
)

@Serializable
data class BusinessOverview(
    val usersTotal: Long,
    val usersToday: Long,
    val users7d: Long,
    val users30d: Long,
    val googleAccounts: Long,
    val premiumActive: Long,
    val premiumPaid: Long,
    val premiumOffered: Long,
    val active24h: Long,
    val active7d: Long,
    val active30d: Long,
    val openSessions: Long,
    val duos: Long,
    val daysToday: Long,
    val validatedDays7d: Long,
    val syncedDays7d: Long,
    val premiumHabits: Map<String, Long>,
    val databaseBytes: Long,
)

@Serializable
data class DailyCount(val day: String, val signups: Long, val active: Long)

enum class PremiumDuration(val api: String, val label: String) {
    ONE_MONTH("1m", "1 mois"),
    THREE_MONTHS("3m", "3 mois"),
    SIX_MONTHS("6m", "6 mois"),
    ONE_YEAR("1y", "1 an"),
    FOREVER("forever", "illimité");

    fun endFrom(now: OffsetDateTime): OffsetDateTime = when (this) {
        ONE_MONTH -> now.plusMonths(1)
        THREE_MONTHS -> now.plusMonths(3)
        SIX_MONTHS -> now.plusMonths(6)
        ONE_YEAR -> now.plusYears(1)
        FOREVER -> now.plusYears(100)
    }

    companion object {
        fun fromApi(value: String?): PremiumDuration =
            entries.firstOrNull { it.api == value }
                ?: throw ValidationException("duration", "invalid_duration", "Use 1m, 3m, 6m, 1y or forever.")
    }
}

class AdminUsersService(
    private val sql: Sql,
    private val userService: UserService,
    private val refreshTokenService: RefreshTokenService,
    private val premiumProductId: String,
) {

    suspend fun list(search: String, filter: String, page: Int, pageSize: Int = PAGE_SIZE): AdminUserPage {
        val params = mutableListOf<Any>()
        val conditions = mutableListOf<String>()
        val term = search.trim().take(100)
        if (term.isNotEmpty()) {
            params += "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            val like = "$" + params.size
            val idMatch = term.toLongOrNull()?.let { id ->
                params += id
                " OR u.id = $" + params.size
            }.orEmpty()
            conditions += "(u.email ILIKE $like OR u.display_name ILIKE $like$idMatch)"
        }
        when (filter) {
            "premium" -> conditions += "COALESCE($PREMIUM_SQL, false)"
            "free" -> conditions += "NOT COALESCE($PREMIUM_SQL, false)"
            "offered" -> conditions += "(s.platform = 'admin' AND COALESCE($PREMIUM_SQL, false))"
            "google" -> conditions += "EXISTS (SELECT 1 FROM auth_provider g WHERE g.user_id = u.id AND g.provider = 'google')"
        }
        val safePage = page.coerceAtLeast(1)
        params += pageSize
        val limit = "$" + params.size
        params += (safePage - 1) * pageSize
        val offset = "$" + params.size
        val where = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        var total = 0L
        val rows = sql.query(
            "$SELECT_USER_ROW, count(*) OVER () AS total $FROM_USERS $where ORDER BY u.id DESC LIMIT $limit OFFSET $offset",
            *params.toTypedArray(),
        ) { row ->
            total = row.long("total")
            row.toUserRow()
        }
        return AdminUserPage(rows, total, safePage, pageSize)
    }

    suspend fun detail(userId: Long): AdminUserDetail {
        val base = sql.queryOne(
            """
            $SELECT_USER_ROW, u.timezone, u.onboarding_done, u.walker_type, u.walk_frequency, u.main_goal, u.fitness_level,
                u.tree_species::text AS species, u.tree_decor::text AS decor
            $FROM_USERS WHERE u.id = $1
            """.trimIndent(),
            userId,
        ) { row ->
            Triple(
                row.toUserRow(),
                Triple(row.str("timezone") ?: "UTC", row.bool("onboarding_done"), row.str("species") to row.str("decor")),
                mapOf(
                    "walkerType" to row.str("walker_type"),
                    "walkFrequency" to row.str("walk_frequency"),
                    "mainGoal" to row.str("main_goal"),
                    "fitnessLevel" to row.str("fitness_level"),
                ),
            )
        } ?: throw NotFoundException("user_not_found", "This account does not exist.")
        val (user, settings, profile) = base

        val subscription = sql.queryOne(
            """
            SELECT platform, product_id, base_plan_id, state::text AS state, expires_at, auto_renewing, checked_at,
                purchase_token IS NOT NULL AS has_token, $PREMIUM_SQL AS active
            FROM subscription s WHERE s.user_id = $1
            """.trimIndent(),
            userId,
        ) { row ->
            AdminSubscription(
                platform = row.str("platform").orEmpty(),
                productId = row.str("product_id").orEmpty(),
                basePlanId = row.str("base_plan_id"),
                state = row.str("state").orEmpty(),
                expiresAt = row.time("expires_at").iso(),
                autoRenewing = row.bool("auto_renewing"),
                checkedAt = row.time("checked_at").iso(),
                active = row.bool("active"),
                hasPurchaseToken = row.bool("has_token"),
            )
        }

        val partner = sql.queryOne(
            """
            SELECT pu.id, pu.display_name, pu.email
            FROM duo_member me
            JOIN duo_member p ON p.duo_id = me.duo_id AND p.user_id <> me.user_id
            JOIN users pu ON pu.id = p.user_id
            WHERE me.user_id = $1
            """.trimIndent(),
            userId,
        ) { row -> AdminPartner(row.long("id"), row.str("display_name").orEmpty(), row.str("email")) }

        val habits = sql.query(
            "SELECT habit::text AS habit, active, goal FROM habit_setting WHERE user_id = $1 ORDER BY habit",
            userId,
        ) { row -> AdminHabit(row.str("habit").orEmpty(), row.bool("active"), row.double("goal")) }

        val dayStats = sql.queryOne(
            """
            SELECT count(*)::bigint AS days, (count(*) FILTER (WHERE validated))::bigint AS validated,
                min(day) AS first_day, max(day) AS last_day, max(updated_at) AS last_update
            FROM daily_record WHERE user_id = $1
            """.trimIndent(),
            userId,
        ) { row ->
            AdminDayStats(
                days = row.long("days"),
                validated = row.long("validated"),
                firstDay = row.date("first_day")?.toString(),
                lastDay = row.date("last_day")?.toString(),
                lastUpdate = row.time("last_update").iso(),
            )
        } ?: AdminDayStats(0, 0, null, null, null)

        val openSessions = sql.queryOne(
            "SELECT count(*)::bigint AS n FROM refresh_token WHERE user_id = $1 AND revoked_at IS NULL AND expires_at > now()",
            userId,
        ) { it.long("n") } ?: 0L

        val sessions = sql.query(
            "SELECT id, device_name, created_at, expires_at, revoked_at FROM refresh_token WHERE user_id = $1 ORDER BY created_at DESC LIMIT 10",
            userId,
        ) { row ->
            AdminSessionRow(row.long("id"), row.str("device_name"), row.time("created_at").iso(), row.time("expires_at").iso(), row.time("revoked_at").iso())
        }

        return AdminUserDetail(
            user = user,
            timezone = settings.first,
            onboardingDone = settings.second,
            profile = profile,
            species = settings.third.first.orEmpty(),
            decor = settings.third.second.orEmpty(),
            subscription = subscription,
            partner = partner,
            habits = habits,
            dayStats = dayStats,
            openSessions = openSessions,
            sessions = sessions,
            audit = emptyList(),
        )
    }

    /** Premium given by an admin, without payment. Refused when the user already pays through Google Play */
    suspend fun grantPremium(userId: Long, duration: PremiumDuration): OffsetDateTime {
        val current = currentSubscription(userId)
        if (current != null && current.platform == "google_play" && current.active) {
            throw ConflictException("already_paying", "This user already has an active Google Play subscription.")
        }
        val until = duration.endFrom(OffsetDateTime.now(ZoneOffset.UTC))
        sql.execute(
            """
            INSERT INTO subscription (user_id, platform, product_id, base_plan_id, purchase_token, state, expires_at, auto_renewing, checked_at)
            VALUES ($1, 'admin', $2, NULL, NULL, 'active', $3, false, now())
            ON CONFLICT (user_id) DO UPDATE SET
                platform = 'admin',
                product_id = EXCLUDED.product_id,
                base_plan_id = NULL,
                purchase_token = NULL,
                state = 'active',
                expires_at = EXCLUDED.expires_at,
                auto_renewing = false,
                checked_at = now()
            """.trimIndent(),
            userId, premiumProductId, until,
        )
        return until
    }

    /** Ends an offered Premium now. A Google Play subscription is ended from the Play Console (refund or cancel) */
    suspend fun removePremium(userId: Long) {
        val current = currentSubscription(userId) ?: throw ConflictException("not_premium", "This user has no subscription.")
        if (current.platform == "google_play" && current.active) {
            throw ConflictException("google_play_subscription", "Cancel or refund this subscription in the Google Play Console.")
        }
        sql.execute(
            "UPDATE subscription SET state = 'expired', expires_at = now(), auto_renewing = false, checked_at = now() WHERE user_id = $1",
            userId,
        )
    }

    /** Closes every session of the user: refresh tokens revoked, access tokens refused at once through Redis */
    suspend fun revokeSessions(userId: Long) {
        requireUser(userId)
        refreshTokenService.revokeAllSessions(userId)
    }

    suspend fun delete(userId: Long) {
        requireUser(userId)
        userService.deleteMe(userId)
    }

    suspend fun emailOf(userId: Long): String? =
        sql.queryOne("SELECT COALESCE(email, '') AS email FROM users WHERE id = $1", userId) { it.str("email").orEmpty() }

    suspend fun overview(): BusinessOverview {
        val base = sql.queryOne(
            """
            SELECT
                (SELECT count(*) FROM users)::bigint AS users_total,
                (SELECT count(*) FROM users WHERE created_at >= date_trunc('day', now()))::bigint AS users_today,
                (SELECT count(*) FROM users WHERE created_at > now() - interval '7 days')::bigint AS users_7d,
                (SELECT count(*) FROM users WHERE created_at > now() - interval '30 days')::bigint AS users_30d,
                (SELECT count(*) FROM auth_provider WHERE provider = 'google')::bigint AS google_accounts,
                (SELECT count(*) FROM subscription s WHERE $PREMIUM_SQL)::bigint AS premium_active,
                (SELECT count(*) FROM subscription s WHERE s.platform = 'google_play' AND $PREMIUM_SQL)::bigint AS premium_paid,
                (SELECT count(*) FROM subscription s WHERE s.platform <> 'google_play' AND $PREMIUM_SQL)::bigint AS premium_offered,
                (SELECT count(DISTINCT user_id) FROM refresh_token WHERE created_at > now() - interval '1 day')::bigint AS active_24h,
                (SELECT count(DISTINCT user_id) FROM refresh_token WHERE created_at > now() - interval '7 days')::bigint AS active_7d,
                (SELECT count(DISTINCT user_id) FROM refresh_token WHERE created_at > now() - interval '30 days')::bigint AS active_30d,
                (SELECT count(*) FROM refresh_token WHERE revoked_at IS NULL AND expires_at > now())::bigint AS open_sessions,
                (SELECT count(*) FROM duo)::bigint AS duos,
                (SELECT count(*) FROM daily_record WHERE day = current_date)::bigint AS days_today,
                (SELECT count(*) FROM daily_record WHERE validated AND day > current_date - 7)::bigint AS validated_7d,
                (SELECT count(*) FROM daily_record WHERE day > current_date - 7)::bigint AS synced_7d,
                pg_database_size(current_database())::bigint AS db_bytes
            """.trimIndent(),
        ) { row ->
            BusinessOverview(
                usersTotal = row.long("users_total"),
                usersToday = row.long("users_today"),
                users7d = row.long("users_7d"),
                users30d = row.long("users_30d"),
                googleAccounts = row.long("google_accounts"),
                premiumActive = row.long("premium_active"),
                premiumPaid = row.long("premium_paid"),
                premiumOffered = row.long("premium_offered"),
                active24h = row.long("active_24h"),
                active7d = row.long("active_7d"),
                active30d = row.long("active_30d"),
                openSessions = row.long("open_sessions"),
                duos = row.long("duos"),
                daysToday = row.long("days_today"),
                validatedDays7d = row.long("validated_7d"),
                syncedDays7d = row.long("synced_7d"),
                premiumHabits = emptyMap(),
                databaseBytes = row.long("db_bytes"),
            )
        } ?: error("Overview query returned nothing")

        val habits = sql.query(
            "SELECT habit::text AS habit, (count(*) FILTER (WHERE active))::bigint AS n FROM habit_setting GROUP BY habit ORDER BY habit",
        ) { row -> (row.str("habit").orEmpty()) to row.long("n") }.toMap()
        return base.copy(premiumHabits = habits)
    }

    suspend fun daily(days: Int = 30): List<DailyCount> = sql.query(
        """
        SELECT g.day::date AS day,
            (SELECT count(*) FROM users u WHERE u.created_at >= g.day AND u.created_at < g.day + interval '1 day')::bigint AS signups,
            (SELECT count(DISTINCT r.user_id) FROM refresh_token r WHERE r.created_at >= g.day AND r.created_at < g.day + interval '1 day')::bigint AS active
        FROM generate_series(date_trunc('day', now()) - make_interval(days => $1), date_trunc('day', now()), interval '1 day') AS g(day)
        ORDER BY g.day
        """.trimIndent(),
        (days - 1).coerceIn(0, 365),
    ) { row -> DailyCount(row.date("day")?.toString().orEmpty(), row.long("signups"), row.long("active")) }

    private data class CurrentSubscription(val platform: String, val active: Boolean)

    private suspend fun currentSubscription(userId: Long): CurrentSubscription? {
        requireUser(userId)
        return sql.queryOne(
            "SELECT s.platform, $PREMIUM_SQL AS active FROM subscription s WHERE s.user_id = $1",
            userId,
        ) { row -> CurrentSubscription(row.str("platform").orEmpty(), row.bool("active")) }
    }

    private suspend fun requireUser(userId: Long) {
        sql.queryOne("SELECT id FROM users WHERE id = $1", userId) { it.long("id") }
            ?: throw NotFoundException("user_not_found", "This account does not exist.")
    }

    private fun io.r2dbc.spi.Row.toUserRow() = AdminUserRow(
        id = long("id"),
        email = str("email"),
        displayName = str("display_name").orEmpty(),
        providers = str("providers").orEmpty().split(',').filter { it.isNotBlank() },
        createdAt = time("created_at").iso(),
        premium = bool("premium"),
        premiumSource = str("platform"),
        premiumState = str("sub_state"),
        premiumUntil = time("sub_expires").iso(),
        inDuo = bool("in_duo"),
        lastActiveAt = time("last_active").iso(),
    )

    private companion object {
        const val PAGE_SIZE = 25

        // Same rule as SubscriptionState.givesAccess, with the end date
        const val PREMIUM_SQL = "(s.state IN ('active', 'grace_period', 'canceled') AND s.expires_at > now())"

        const val SELECT_USER_ROW = """
            SELECT u.id, u.email, u.display_name, u.created_at,
                COALESCE((SELECT string_agg(ap.provider::text, ',' ORDER BY ap.provider::text) FROM auth_provider ap WHERE ap.user_id = u.id), '') AS providers,
                s.platform, s.state::text AS sub_state, s.expires_at AS sub_expires,
                COALESCE($PREMIUM_SQL, false) AS premium,
                EXISTS (SELECT 1 FROM duo_member d WHERE d.user_id = u.id) AS in_duo,
                GREATEST(
                    (SELECT max(r.created_at) FROM refresh_token r WHERE r.user_id = u.id),
                    (SELECT max(dr.updated_at) FROM daily_record dr WHERE dr.user_id = u.id)
                ) AS last_active"""

        const val FROM_USERS = "FROM users u LEFT JOIN subscription s ON s.user_id = u.id"
    }
}

fun OffsetDateTime?.iso(): String? = this?.withOffsetSameInstant(ZoneOffset.UTC)?.toString()
