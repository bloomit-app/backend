package features.progress

import common.noStore
import common.userId
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import plugins.AUTH_JWT
import plugins.RateLimits

/** Route to read the tree progress */

fun Route.progressRoutes(progressService: ProgressService) {
    authenticate(AUTH_JWT) {
        rateLimit(RateLimits.ME_READ) {
            get("/me/progress") {
                call.noStore()
                call.respond(progressService.mine(call.userId()))
            }
        }
    }
}
