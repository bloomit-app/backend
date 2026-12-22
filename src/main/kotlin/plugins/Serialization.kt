package plugins

import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import kotlinx.serialization.json.Json

/** JSON serialization setup */

fun Application.configureSerialization() {
    install(ContentNegotiation) {
        json(Json {
            // Newer app versions may send fields this server does not know yet
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        })
    }
}
