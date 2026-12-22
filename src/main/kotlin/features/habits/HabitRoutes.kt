package features.habits

import common.noStore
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

/** Routes to list habits and change one of them */

fun Route.habitRoutes(habitService: HabitService) {
    authenticate(AUTH_JWT) {
        route("/me/habits") {
            rateLimit(RateLimits.ME_READ) {
                get {
                    call.noStore()
                    call.respond(habitService.list(call.userId()))
                }
            }

            rateLimit(RateLimits.ME_WRITE) {
                put("/{habit}") {
                    val habit = call.parameters["habit"].orEmpty()
                    val response = habitService.update(call.userId(), habit, call.receive<UpdateHabitRequest>())
                    call.respond(response)
                }
            }
        }
    }
}
