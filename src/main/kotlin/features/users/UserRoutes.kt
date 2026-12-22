package features.users

import common.noStore
import common.userId
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import plugins.AUTH_JWT
import plugins.RateLimits

/** Routes to create an account and to read, change or delete the current account */

fun Route.userRoutes(userService: UserService) {
    rateLimit(RateLimits.REGISTER) {
        post("/users") {
            val response = userService.register(call.receive<RegisterRequest>())
            call.noStore()
            call.response.header(HttpHeaders.Location, "/api/v1/me")
            call.respond(HttpStatusCode.Created, response)
        }
    }

    authenticate(AUTH_JWT) {
        route("/me") {
            rateLimit(RateLimits.ME_READ) {
                get {
                    call.noStore()
                    call.respond(userService.getMe(call.userId()))
                }
            }

            rateLimit(RateLimits.ME_WRITE) {
                patch {
                    val response = userService.updateMe(call.userId(), call.receive<UpdateMeRequest>())
                    call.noStore()
                    call.respond(response)
                }

                delete {
                    userService.deleteMe(call.userId())
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}
