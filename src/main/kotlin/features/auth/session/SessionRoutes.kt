package features.auth.session

import common.noStore
import features.auth.LoginRequest
import features.auth.RefreshRequest
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.receive
import io.ktor.server.response.*
import io.ktor.server.routing.*
import plugins.AUTH_JWT
import plugins.RateLimits
import security.currentUser

/** Routes to log in, refresh and log out */

fun Route.sessionRoutes(sessionService: SessionService) {
    route("/sessions") {
        rateLimit(RateLimits.LOGIN) {
            post {
                val response = sessionService.login(call.receive<LoginRequest>())
                call.noStore()
                call.respond(HttpStatusCode.Created, response)
            }
        }

        rateLimit(RateLimits.REFRESH) {
            // Public because the access token is already expired when refresh is called
            post("/refresh") {
                val tokens = sessionService.refresh(call.receive<RefreshRequest>())
                call.noStore()
                call.respond(HttpStatusCode.OK, tokens)
            }

            post("/logout") {
                sessionService.logoutWithRefreshToken(call.receive<RefreshRequest>())
                call.respond(HttpStatusCode.NoContent)
            }
        }

        authenticate(AUTH_JWT) {
            delete("/current") {
                sessionService.logout(call.currentUser().sessionId)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
