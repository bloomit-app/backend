plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(ktorLibs.plugins.ktor)
    alias(libs.plugins.kotlin.serialization)
}

group = "com.bloomit"
version = "1.0.0-SNAPSHOT"

application {
    // main() in Application.kt: starts the server (EngineMain), or runs "admin ..." commands
    mainClass = "ApplicationKt"
}

kotlin {
    jvmToolchain(21)
}

// Version shown on the root route, read at runtime
tasks.processResources {
    val appVersion = project.version.toString()
    inputs.property("appVersion", appVersion)
    filesMatching("version.properties") {
        expand("version" to appVersion)
    }
}

dependencies {
    implementation(ktorLibs.client.core)
    implementation(ktorLibs.client.cio)
    implementation(ktorLibs.client.contentNegotiation)
    implementation(ktorLibs.serialization.kotlinx.json)
    implementation(ktorLibs.server.auth)
    implementation(ktorLibs.server.auth.jwt)
    implementation(ktorLibs.server.callLogging)
    implementation(ktorLibs.server.config.yaml)
    implementation(ktorLibs.server.contentNegotiation)
    implementation(ktorLibs.server.core)
    implementation(ktorLibs.server.netty)
    implementation(ktorLibs.server.statusPages)
    implementation(ktorLibs.server.swagger)
    implementation(ktorLibs.server.rateLimit)
    implementation(ktorLibs.server.forwardedHeader)
    implementation(libs.ktor.server.call.id)
    implementation(libs.exposed.core)
    implementation(libs.exposed.r2dbc)
    implementation(libs.exposed.java.time)
    implementation(libs.r2dbc.postgresql)
    implementation(libs.r2dbc.spi)
    implementation(libs.logback.classic)
    implementation(libs.argon2)
    implementation(libs.lettuce)
    implementation(libs.kotlinx.coroutines)

    testImplementation(kotlin("test"))
    testImplementation(ktorLibs.server.testHost)
}
