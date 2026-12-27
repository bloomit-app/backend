package admin

import admin.metrics.HostMetrics
import admin.metrics.RequestMetrics
import admin.metrics.ServiceChecks
import admin.metrics.TrafficSnapshot
import common.ApiException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import kotlin.time.Duration.Companion.minutes

/**
 * Admin panel: a second HTTP server inside the API process, on its own port (8081 by default).
 * The port is never published on the host: only Caddy reaches it, for admin.bloomit.escapin.dev.
 * The public API (port 8080) has no admin route at all.
 */

class AdminDependencies(
    val config: AdminConfig,
    val auth: AdminAuthService,
    val repository: AdminRepository,
    val users: AdminUsersService,
    val host: HostMetrics,
    val services: ServiceChecks,
)

@Serializable
data class AdminError(val code: String, val message: String)

class AdminHttpException(val status: HttpStatusCode, val code: String, override val message: String) : RuntimeException(message)

@Serializable
private data class LoginRequest(val email: String, val password: String, val code: String) {
    override fun toString() = "LoginRequest(email=<redacted>, password=<redacted>, code=<redacted>)"
}

@Serializable
private data class SessionResponse(val email: String, val csrfToken: String, val expiresAt: String, val idleExpiresAt: String, val idleMinutes: Long)

@Serializable
private data class GrantRequest(val duration: String)

@Serializable
private data class GrantResponse(val premiumUntil: String)

@Serializable
private data class DeleteRequest(val code: String, val confirm: String) {
    override fun toString() = "DeleteRequest(code=<redacted>, confirm=$confirm)"
}

@Serializable
private data class OverviewResponse(
    val business: BusinessOverview,
    val daily: List<DailyCount>,
    val traffic: TrafficSnapshot,
)

private val AdminJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

private val LOGIN_LIMIT = RateLimitName("admin-login")
private val API_LIMIT = RateLimitName("admin-api")

fun Application.startAdminServer(deps: AdminDependencies) {
    val config = deps.config
    val server = embeddedServer(Netty, port = config.port, host = "0.0.0.0") { adminModule(deps) }
    server.start(wait = false)
    log.info("Admin panel listening on port ${config.port}, public origin ${config.publicOrigin}")
    monitor.subscribe(ApplicationStopping) { server.stop(1_000, 3_000) }

    // Removes expired and idle admin sessions every hour
    launch {
        while (isActive) {
            delay(60.minutes)
            try {
                deps.repository.deleteDeadSessions(config.sessionIdle.toMinutes())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Admin session cleanup failed: ${e.message}")
            }
        }
    }
}

private fun Application.adminModule(deps: AdminDependencies) {
    val config = deps.config
    // Caddy is the only client of this port and sets X-Forwarded-For itself
    if (config.trustProxyHeaders) install(XForwardedHeaders)

    install(ContentNegotiation) { json(AdminJson) }

    install(StatusPages) {
        exception<AdminHttpException> { call, e -> call.respond(e.status, AdminError(e.code, e.message)) }
        exception<AdminLoginException> { call, _ ->
            call.respond(HttpStatusCode.Unauthorized, AdminError("invalid_credentials", "Identifiants ou code incorrects. Après 5 échecs, le compte est bloqué 15 minutes."))
        }
        exception<ApiException> { call, e -> call.respond(e.status, AdminError(e.code, e.message)) }
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest, AdminError("malformed_request", "Requête invalide.")) }
        exception<ContentTransformationException> { call, _ ->
            call.respond(HttpStatusCode.UnsupportedMediaType, AdminError("unsupported_media_type", "Corps JSON attendu."))
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Admin panel error on ${call.request.path()}", cause)
            call.respond(HttpStatusCode.InternalServerError, AdminError("internal_error", "Erreur interne, voir les logs du serveur."))
        }
        status(HttpStatusCode.TooManyRequests) { call, status ->
            call.respond(status, AdminError("rate_limited", "Trop de tentatives. Réessaie dans quelques minutes."))
        }
    }

    install(adminGuard(config))

    install(RateLimit) {
        // 10 sign in attempts per 15 minutes and per address, on top of the lock of the account
        register(LOGIN_LIMIT) {
            rateLimiter(limit = 10, refillPeriod = 15.minutes)
            requestKey { call -> "ip:" + call.request.origin.remoteHost }
        }
        register(API_LIMIT) {
            rateLimiter(limit = 300, refillPeriod = 1.minutes)
            requestKey { call -> "ip:" + call.request.origin.remoteHost }
        }
    }

    routing {
        get("/healthz") { call.respondText("OK") }
        // index.html, admin.css and admin.js (src/main/resources/admin)
        staticResources("/", "admin")
        route("/api") { adminApi(deps) }
    }
}

/**
 * On every request: security headers, optional IP allow list, and for every change
 * an Origin header that must be the panel itself (no request from another site)
 */
private fun adminGuard(config: AdminConfig) = createApplicationPlugin("AdminGuard") {
    onCall { call ->
        val headers = call.response.headers
        headers.append(
            "Content-Security-Policy",
            "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; " +
                "font-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'",
        )
        headers.append("X-Frame-Options", "DENY")
        headers.append("X-Content-Type-Options", "nosniff")
        headers.append("Referrer-Policy", "no-referrer")
        headers.append("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=(), usb=(), interest-cohort=()")
        headers.append("Cross-Origin-Opener-Policy", "same-origin")
        headers.append("Cross-Origin-Resource-Policy", "same-origin")
        headers.append("X-Robots-Tag", "noindex, nofollow")
        headers.append(HttpHeaders.CacheControl, "no-store")

        val path = call.request.path()
        if (path != "/healthz" && !config.isAllowed(call.request.origin.remoteHost)) {
            // Same answer as an unknown page: nothing tells that a panel lives here
            throw AdminHttpException(HttpStatusCode.NotFound, "not_found", "Page introuvable.")
        }

        val method = call.request.httpMethod
        if (method != HttpMethod.Get && method != HttpMethod.Head) {
            val origin = call.request.header(HttpHeaders.Origin)
            val fetchSite = call.request.header("Sec-Fetch-Site")
            if (origin != config.publicOrigin || (fetchSite != null && fetchSite != "same-origin")) {
                throw AdminHttpException(HttpStatusCode.Forbidden, "bad_origin", "Requête refusée : origine inattendue.")
            }
        }
    }
}

private fun Route.adminApi(deps: AdminDependencies) {
    val config = deps.config

    rateLimit(LOGIN_LIMIT) {
        post("/login") {
            val body = call.receive<LoginRequest>()
            if (body.email.length > 200 || body.password.length > 200 || body.code.length > 12) {
                throw AdminHttpException(HttpStatusCode.BadRequest, "malformed_request", "Requête invalide.")
            }
            val created = deps.auth.login(
                email = body.email,
                password = body.password,
                code = body.code,
                ip = call.clientIp(),
                userAgent = call.request.header(HttpHeaders.UserAgent).orEmpty(),
            )
            call.setSessionCookie(config, created.token, config.sessionMax.seconds)
            call.respond(created.session.toResponse(config))
        }
    }

    rateLimit(API_LIMIT) {
        get("/session") {
            call.respond(call.requireAdmin(deps).toResponse(config))
        }

        post("/logout") {
            val session = call.requireAdmin(deps)
            deps.auth.logout(session, call.clientIp())
            call.setSessionCookie(config, "", 0)
            call.respond(HttpStatusCode.NoContent)
        }

        get("/overview") {
            call.requireAdmin(deps)
            call.respond(OverviewResponse(deps.users.overview(), deps.users.daily(30), RequestMetrics.snapshot()))
        }

        get("/server") {
            call.requireAdmin(deps)
            call.respond(deps.host.snapshot())
        }

        get("/services") {
            call.requireAdmin(deps)
            call.respond(deps.services.run())
        }

        get("/users") {
            call.requireAdmin(deps)
            val params = call.request.queryParameters
            val filter = params["filter"].takeIf { it in setOf("all", "premium", "free", "offered", "google") } ?: "all"
            val page = params["page"]?.toIntOrNull()?.coerceIn(1, 100_000) ?: 1
            call.respond(deps.users.list(params["q"].orEmpty(), filter, page))
        }

        get("/users/{id}") {
            call.requireAdmin(deps)
            val id = call.userIdParam()
            val audit = deps.repository.listAudit(30, id).map { it.toRow() }
            call.respond(deps.users.detail(id).copy(audit = audit))
        }

        post("/users/{id}/premium") {
            val session = call.requireAdmin(deps)
            val id = call.userIdParam()
            val duration = PremiumDuration.fromApi(call.receive<GrantRequest>().duration)
            val until = deps.users.grantPremium(id, duration)
            deps.repository.audit(session.adminId, session.email, "premium_granted", id, "${duration.label} (jusqu'au ${until.toLocalDate()})", call.clientIp())
            call.respond(GrantResponse(until.iso().orEmpty()))
        }

        post("/users/{id}/premium/remove") {
            val session = call.requireAdmin(deps)
            val id = call.userIdParam()
            deps.users.removePremium(id)
            deps.repository.audit(session.adminId, session.email, "premium_removed", id, null, call.clientIp())
            call.respond(HttpStatusCode.NoContent)
        }

        post("/users/{id}/sessions/revoke") {
            val session = call.requireAdmin(deps)
            val id = call.userIdParam()
            deps.users.revokeSessions(id)
            deps.repository.audit(session.adminId, session.email, "sessions_revoked", id, null, call.clientIp())
            call.respond(HttpStatusCode.NoContent)
        }

        // Can't be undone: a fresh TOTP code and the account number typed again are required
        post("/users/{id}/delete") {
            val session = call.requireAdmin(deps)
            val id = call.userIdParam()
            val body = call.receive<DeleteRequest>()
            if (body.confirm.trim() != id.toString()) {
                throw AdminHttpException(HttpStatusCode.UnprocessableEntity, "confirm_mismatch", "Le numéro de compte saisi ne correspond pas.")
            }
            if (!deps.auth.confirmWithCode(session, body.code)) {
                deps.repository.audit(session.adminId, session.email, "delete_refused", id, "wrong code", call.clientIp())
                throw AdminHttpException(HttpStatusCode.Forbidden, "invalid_code", "Code à 6 chiffres incorrect ou déjà utilisé.")
            }
            val email = deps.users.emailOf(id)
            deps.users.delete(id)
            deps.repository.audit(session.adminId, session.email, "user_deleted", id, email, call.clientIp())
            call.respond(HttpStatusCode.NoContent)
        }

        get("/audit") {
            call.requireAdmin(deps)
            call.respond(deps.repository.listAudit(200).map { it.toRow() })
        }
    }
}

/** The admin behind the session cookie. Every change must also send the CSRF token of the session */
private suspend fun ApplicationCall.requireAdmin(deps: AdminDependencies): AdminSession {
    val session = deps.auth.authenticate(request.cookies[deps.config.cookieName])
        ?: throw AdminHttpException(HttpStatusCode.Unauthorized, "not_signed_in", "Session terminée, reconnecte-toi.")
    val method = request.httpMethod
    if (method != HttpMethod.Get && method != HttpMethod.Head) {
        val sent = request.header("X-CSRF-Token").orEmpty().toByteArray()
        if (!MessageDigest.isEqual(sent, session.csrfToken.toByteArray())) {
            throw AdminHttpException(HttpStatusCode.Forbidden, "bad_csrf_token", "Jeton de sécurité invalide, recharge la page.")
        }
    }
    return session
}

// Written by hand: the __Host- prefix needs Secure, Path=/ and no Domain, and Max-Age=0 to sign out
private fun ApplicationCall.setSessionCookie(config: AdminConfig, token: String, maxAgeSeconds: Long) {
    val secure = if (config.secureCookie) "; Secure" else ""
    response.headers.append(
        HttpHeaders.SetCookie,
        "${config.cookieName}=$token; Path=/; Max-Age=$maxAgeSeconds; HttpOnly; SameSite=Strict$secure",
    )
}

private fun ApplicationCall.clientIp(): String = request.origin.remoteHost.take(64)

private fun ApplicationCall.userIdParam(): Long =
    parameters["id"]?.toLongOrNull()?.takeIf { it > 0 }
        ?: throw AdminHttpException(HttpStatusCode.BadRequest, "invalid_id", "Numéro de compte invalide.")

private fun AdminSession.toResponse(config: AdminConfig) = SessionResponse(
    email = email,
    csrfToken = csrfToken,
    expiresAt = expiresAt.iso().orEmpty(),
    idleExpiresAt = idleExpiresAt.iso().orEmpty(),
    idleMinutes = config.sessionIdle.toMinutes(),
)

private fun AuditRecord.toRow() = AdminAuditRow(id, adminEmail, action, targetUserId, details, ip, createdAt.iso())
