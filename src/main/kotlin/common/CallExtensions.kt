package common

import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import security.currentUser

/** Shortcuts used by the routes */

fun ApplicationCall.userId(): Long = currentUser().userId

fun ApplicationCall.noStore() {
    response.header(HttpHeaders.CacheControl, "no-store")
}
