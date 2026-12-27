import admin.AdminCli
import admin.metrics.RequestMetricsPlugin
import database.configureDatabase
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.netty.EngineMain
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import plugins.configureHttp
import plugins.configureHttpClient
import plugins.configureMonitoring
import plugins.configureRateLimiting
import plugins.configureRouting
import plugins.configureSecurity
import plugins.configureSerialization
import plugins.configureSessionRevocation
import plugins.configureStatusPages
import security.JwtService

/** Application entry point: installs all plugins in order */

fun main(args: Array<String>) {
    // "java -jar app.jar admin create <email>": admin accounts, see admin/AdminCli.kt
    if (args.firstOrNull() == "admin") {
        AdminCli.run(args.drop(1))
        return
    }
    EngineMain.main(args)
}

fun Application.module() {
    configureMonitoring()
    // Traffic numbers shown in the admin panel
    install(RequestMetricsPlugin)
    val database = configureDatabase()
    val httpClient = configureHttpClient()
    val revocationStore = configureSessionRevocation()
    val jwtService = JwtService.from(environment.config)

    // Only behind a proxy that rewrites these headers, otherwise a client can fake its IP and skip rate limits
    if (environment.config.property("app.trust-proxy-headers").getString().toBoolean()) {
        install(XForwardedHeaders)
    }

    configureSerialization()
    configureStatusPages()
    configureSecurity(jwtService, revocationStore)
    configureRateLimiting()
    configureHttp()
    configureRouting(database, httpClient, jwtService, revocationStore)
}
