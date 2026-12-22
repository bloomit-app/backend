package plugins

import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.request.path
import org.slf4j.event.Level
import java.util.UUID

/** Request id and call logging */

fun Application.configureMonitoring() {
    install(CallId) {
        retrieveFromHeader(HttpHeaders.XRequestId)
        generate { UUID.randomUUID().toString() }
        // A client value is kept only if it looks like a normal id, to keep logs clean
        verify { it.length in 8..64 && it.all { char -> char.isLetterOrDigit() || char == '-' } }
        replyToHeader(HttpHeaders.XRequestId)
    }

    install(CallLogging) {
        callIdMdc("call-id")
        level = Level.INFO
        filter { it.request.path().startsWith("/api") }
    }
}
