package features.duo

import common.noStore
import common.userId
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import plugins.AUTH_JWT
import plugins.RateLimits

/** Routes for the shared tree (Arbre Duo) */

fun Route.duoRoutes(duoService: DuoService) {
    authenticate(AUTH_JWT) {
        route("/me/duo") {
            rateLimit(RateLimits.ME_READ) {
                get {
                    call.noStore()
                    call.respond(duoService.get(call.userId()))
                }
            }

            rateLimit(RateLimits.DUO_INVITE) {
                post("/invites") {
                    call.noStore()
                    call.respond(HttpStatusCode.Created, duoService.createInvite(call.userId()))
                }

                delete("/invites") {
                    duoService.cancelInvite(call.userId())
                    call.respond(HttpStatusCode.NoContent)
                }
            }

            rateLimit(RateLimits.DUO_JOIN) {
                post("/join") {
                    call.respond(duoService.join(call.userId(), call.receive<JoinDuoRequest>()))
                }
            }

            rateLimit(RateLimits.ME_WRITE) {
                delete {
                    duoService.leave(call.userId())
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}
