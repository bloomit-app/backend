package features.subscription

import common.noStore
import common.userId
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import plugins.AUTH_JWT
import plugins.RateLimits

/** Routes to read the Premium status and register a Google Play purchase */

fun Route.subscriptionRoutes(subscriptionService: SubscriptionService) {
    authenticate(AUTH_JWT) {
        route("/me/subscription") {
            rateLimit(RateLimits.ME_READ) {
                get {
                    call.noStore()
                    call.respond(subscriptionService.status(call.userId()))
                }
            }

            rateLimit(RateLimits.SUBSCRIPTION) {
                post("/google-play") {
                    val response = subscriptionService.verifyGooglePlay(call.userId(), call.receive<GooglePlayPurchaseRequest>())
                    call.noStore()
                    call.respond(response)
                }

                post("/dev-grant") {
                    call.noStore()
                    call.respond(subscriptionService.devGrant(call.userId()))
                }
            }
        }
    }
}
