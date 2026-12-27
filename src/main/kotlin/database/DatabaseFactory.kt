package database

import io.ktor.server.application.*
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Connects to PostgreSQL with R2DBC */

fun Application.configureDatabase(): R2dbcDatabase {
    val config = environment.config
    val url = config.property("database.url").getString()
    val user = config.property("database.user").getString()
    val password = config.property("database.password").getString()

    val database = R2dbcDatabase.connect(url = r2dbcUrlWithCredentials(url, user, password))
    log.info("Database configured: $url")
    return database
}

/** r2dbc:postgresql://host:5432/bloomit becomes r2dbc:postgresql://user:password@host:5432/bloomit */
fun r2dbcUrlWithCredentials(url: String, user: String, password: String): String {
    fun enc(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8)
    return url.replaceFirst("://", "://${enc(user)}:${enc(password)}@")
}
