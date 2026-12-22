package features.stats

import common.noStore
import common.userId
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import plugins.AUTH_JWT
import plugins.RateLimits

/** Route to read statistics over the last days */

fun Route.statsRoutes(statsService: StatsService) {
    authenticate(AUTH_JWT) {
        rateLimit(RateLimits.ME_READ) {
            get("/me/stats") {
                call.noStore()
                call.respond(statsService.stats(call.userId(), call.request.queryParameters["days"]))
            }
        }
    }
}
