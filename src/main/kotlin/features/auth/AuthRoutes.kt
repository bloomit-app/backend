package features.auth

import features.auth.google.GoogleService
import features.auth.google.googleRoutes
import features.auth.session.SessionService
import features.auth.session.sessionRoutes
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.routing.*
import plugins.RateLimits

/** Groups all authentication routes */

fun Route.authRoutes(
    googleService: GoogleService,
    sessionService: SessionService,
) {
    sessionRoutes(sessionService)

    route("/auth") {
        rateLimit(RateLimits.OAUTH) {
            googleRoutes(googleService)
        }
    }
}
