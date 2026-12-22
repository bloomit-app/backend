package features.days

import common.noStore
import common.requireLocalDate
import common.userId
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import plugins.AUTH_JWT
import plugins.RateLimits

/** Routes to upload and read daily records (cloud sync) */

fun Route.dayRoutes(dayService: DayService) {
    authenticate(AUTH_JWT) {
        route("/me/days") {
            rateLimit(RateLimits.SYNC) {
                get {
                    val from = call.request.queryParameters["from"].requireLocalDate("from")
                    val to = call.request.queryParameters["to"].requireLocalDate("to")
                    call.noStore()
                    call.respond(dayService.list(call.userId(), from, to))
                }

                put {
                    call.respond(dayService.saveBatch(call.userId(), call.receive<DaysBatchRequest>()))
                }

                put("/{date}") {
                    val day = call.parameters["date"].requireLocalDate("date")
                    call.respond(dayService.save(call.userId(), day, call.receive<DayValuesRequest>()))
                }
            }
        }
    }
}
