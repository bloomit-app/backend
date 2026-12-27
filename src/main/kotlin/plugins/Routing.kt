package plugins

import admin.AdminAuthService
import admin.AdminConfig
import admin.AdminDependencies
import admin.AdminRepository
import admin.AdminUsersService
import admin.SecretBox
import admin.Sql
import admin.metrics.HostMetrics
import admin.metrics.ServiceChecks
import admin.startAdminServer
import common.ApiException
import database.r2dbcUrlWithCredentials
import common.AppVersion
import database.tables.Users
import features.auth.authRoutes
import features.auth.google.GoogleIdentity
import features.auth.google.GoogleService
import features.auth.google.GoogleTokenVerifier
import features.auth.google.JwksGoogleTokenVerifier
import features.auth.session.SessionService
import features.auth.token.RefreshTokenRepository
import features.auth.token.RefreshTokenService
import features.auth.token.TokenIssuer
import features.days.DayRepository
import features.days.DayService
import features.days.dayRoutes
import features.duo.DuoRepository
import features.duo.DuoService
import features.duo.duoRoutes
import features.habits.HabitRepository
import features.habits.HabitService
import features.habits.habitRoutes
import features.progress.ProgressService
import features.progress.progressRoutes
import features.stats.StatsService
import features.stats.statsRoutes
import features.subscription.GooglePlayClient
import features.subscription.GooglePlayConfig
import features.subscription.SubscriptionRepository
import features.subscription.SubscriptionService
import features.subscription.SyncAccess
import features.subscription.subscriptionRoutes
import features.users.UserRepository
import features.users.UserService
import features.users.userRoutes
import io.ktor.client.HttpClient
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.log
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import jobs.startCleanupJobs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import security.CommonPasswordChecker
import security.JwtService
import security.PasswordHasher
import security.SessionRevocationStore
import security.TokenHasher

/** Builds all services and declares the routes */

fun Application.configureRouting(
    database: R2dbcDatabase,
    httpClient: HttpClient,
    jwtService: JwtService,
    revocationStore: SessionRevocationStore,
) {
    val config = environment.config
    val tokenHasher = TokenHasher()
    val passwordHasher = PasswordHasher()

    val userRepository = UserRepository(database)
    val refreshTokenRepository = RefreshTokenRepository(database)
    val habitRepository = HabitRepository(database)
    val dayRepository = DayRepository(database)
    val duoRepository = DuoRepository(database)

    val refreshTokenService = RefreshTokenService(
        tokenHasher = tokenHasher,
        repository = refreshTokenRepository,
        revocationStore = revocationStore,
        accessTokenLifetime = jwtService.accessTokenLifetime,
    )
    val tokenIssuer = TokenIssuer(refreshTokenService, jwtService)

    val playConfig = GooglePlayConfig.from(config)
    val playClient = GooglePlayClient(httpClient, playConfig)
    val subscriptionService = SubscriptionService(
        repository = SubscriptionRepository(database),
        verifier = playClient,
        config = playConfig,
    )
    val syncAccess = SyncAccess(subscriptionService, duoRepository)

    val userService = UserService(
        userRepository = userRepository,
        passwordHasher = passwordHasher,
        commonPasswordChecker = CommonPasswordChecker(),
        subscriptionService = subscriptionService,
        syncAccess = syncAccess,
        duoRepository = duoRepository,
        tokenIssuer = tokenIssuer,
        refreshTokenService = refreshTokenService,
    )
    val sessionService = SessionService(
        userRepository = userRepository,
        userService = userService,
        passwordHasher = passwordHasher,
        tokenIssuer = tokenIssuer,
        refreshTokenService = refreshTokenService,
    )

    val googleClientId = config.property("oauth2.google.web-client-id").getString()
    val googleVerifier = if (googleClientId.isBlank()) {
        log.warn("GOOGLE_WEB_CLIENT_ID is empty: Google sign in is turned off")
        object : GoogleTokenVerifier {
            override suspend fun verify(idToken: String): GoogleIdentity? =
                throw ApiException(HttpStatusCode.ServiceUnavailable, "google_sign_in_unavailable", "Google sign in is not configured on this server.")
        }
    } else {
        JwksGoogleTokenVerifier(googleClientId)
    }
    val googleService = GoogleService(
        userRepository = userRepository,
        userService = userService,
        tokenVerifier = googleVerifier,
        tokenIssuer = tokenIssuer,
    )

    val habitService = HabitService(habitRepository, subscriptionService)
    val dayService = DayService(
        repository = dayRepository,
        habitService = habitService,
        subscriptionService = subscriptionService,
        userRepository = userRepository,
        syncAccess = syncAccess,
    )
    val progressService = ProgressService(dayRepository, dayService, syncAccess)
    val statsService = StatsService(dayRepository, dayService, habitService, subscriptionService, syncAccess)
    val duoService = DuoService(
        repository = duoRepository,
        subscriptionService = subscriptionService,
        userRepository = userRepository,
        progressService = progressService,
        dayService = dayService,
        tokenHasher = tokenHasher,
    )

    startCleanupJobs(refreshTokenRepository, duoRepository)

    // Admin panel, on its own port (see admin/AdminServer.kt)
    val adminConfig = AdminConfig.from(config)
    when {
        !adminConfig.enabled -> log.info("Admin panel off (ADMIN_ENABLED is not true)")
        adminConfig.secretKey.isBlank() -> log.error("ADMIN_ENABLED is true but ADMIN_SECRET_KEY is empty: admin panel not started")
        else -> {
            val adminSql = Sql.connect(
                r2dbcUrlWithCredentials(
                    config.property("database.url").getString(),
                    config.property("database.user").getString(),
                    config.property("database.password").getString(),
                )
            )
            val adminRepository = AdminRepository(adminSql)
            val hostMetrics = HostMetrics().also { it.start(this) }
            startAdminServer(
                AdminDependencies(
                    config = adminConfig,
                    auth = AdminAuthService(adminRepository, passwordHasher, tokenHasher, SecretBox(adminConfig.secretKey), adminConfig),
                    repository = adminRepository,
                    users = AdminUsersService(adminSql, userService, refreshTokenService, playConfig.productId),
                    host = hostMetrics,
                    services = ServiceChecks(
                        sql = adminSql,
                        revocationStore = revocationStore,
                        googleSignInConfigured = googleClientId.isNotBlank(),
                        googlePlayConfigured = playClient.enabled,
                        devGrantEnabled = playConfig.devGrantEnabled,
                        swaggerEnabled = config.property("app.swagger-enabled").getString().toBoolean(),
                        probeUrls = adminConfig.probeUrls,
                    ),
                )
            )
        }
    }

    routing {
        get("/") { call.respondText("Bloomit API ${AppVersion.current}") }
        get("/health") { call.respondText("OK") }
        get("/ready") {
            val dbOk = try {
                suspendTransaction(database) { Users.selectAll().limit(1).toList() }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                log.warn("Database unavailable, readiness check failed")
                false
            }
            val redisOk = revocationStore.isHealthy()
            call.respond(if (dbOk && redisOk) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable)
        }

        route("/api/v1") {
            authRoutes(googleService, sessionService)
            userRoutes(userService)
            habitRoutes(habitService)
            dayRoutes(dayService)
            progressRoutes(progressService)
            statsRoutes(statsService)
            subscriptionRoutes(subscriptionService)
            duoRoutes(duoService)
        }
    }
}
