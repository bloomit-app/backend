package features.auth.google

import common.noStore
import features.auth.GoogleAuthRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

/** Route for Google sign in */

fun Route.googleRoutes(googleService: GoogleService) {
    post("/google") {
        val response = googleService.login(call.receive<GoogleAuthRequest>())
        call.noStore()
        call.respond(if (response.created) HttpStatusCode.Created else HttpStatusCode.OK, response)
    }
}
