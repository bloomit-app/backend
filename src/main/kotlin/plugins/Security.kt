package plugins

import common.ProblemDetail
import common.respondProblem
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.auth.authentication
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.response.header
import security.JwtService
import security.SessionRevocationStore
import security.UserPrincipal

/** Authentication setup: JWT access tokens checked against revoked sessions */

const val AUTH_JWT = "auth-jwt"

fun Application.configureSecurity(jwtService: JwtService, revocationStore: SessionRevocationStore) {
    val realm = environment.config.property("jwt.realm").getString()

    authentication {
        jwt(AUTH_JWT) {
            verifier(jwtService.verifier)

            validate { credential ->
                val userId = credential.payload.subject?.toLongOrNull() ?: return@validate null
                val sessionId = credential.payload.getClaim(JwtService.SESSION_CLAIM).asLong() ?: return@validate null
                if (revocationStore.isRevoked(sessionId)) return@validate null
                UserPrincipal(userId, sessionId)
            }

            // Same answer for missing, expired or forged tokens: the client tries a refresh
            challenge { _, _ ->
                call.response.header(HttpHeaders.WWWAuthenticate, "Bearer realm=\"$realm\", error=\"invalid_token\"")
                call.respondProblem(
                    ProblemDetail(
                        title = HttpStatusCode.Unauthorized.description,
                        status = HttpStatusCode.Unauthorized.value,
                        detail = "The access token is missing, invalid or expired.",
                        code = "invalid_access_token",
                    )
                )
            }
        }
    }
}
