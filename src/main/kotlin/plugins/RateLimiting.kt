package plugins

import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.request.header
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Rate limits for the global API and for each sensitive route */

object RateLimits {
    val REGISTER = RateLimitName("register")
    val LOGIN = RateLimitName("login")
    val OAUTH = RateLimitName("oauth")
    val REFRESH = RateLimitName("refresh")
    val ME_READ = RateLimitName("me-read")
    val ME_WRITE = RateLimitName("me-write")
    val SYNC = RateLimitName("sync")
    val SUBSCRIPTION = RateLimitName("subscription")
    val DUO_INVITE = RateLimitName("duo-invite")
    val DUO_JOIN = RateLimitName("duo-join")
}

// Without a key, Ktor puts every client in the same bucket
private fun ipKey(call: ApplicationCall): Any = "ip:${call.request.origin.remoteHost}"

// The principal is not ready when the key is computed, so the token itself is the key
private fun tokenKey(call: ApplicationCall): Any {
    val header = call.request.header(HttpHeaders.Authorization) ?: return ipKey(call)
    val digest = MessageDigest.getInstance("SHA-256").digest(header.toByteArray())
    return "token:" + digest.joinToString("") { "%02x".format(it) }
}

fun Application.configureRateLimiting() {
    install(RateLimit) {
        global {
            rateLimiter(limit = 300, refillPeriod = 1.minutes)
            requestKey { ipKey(it) }
        }

        fun byIp(name: RateLimitName, limit: Int, period: Duration = 1.minutes) = register(name) {
            rateLimiter(limit = limit, refillPeriod = period)
            requestKey { ipKey(it) }
        }

        fun byToken(name: RateLimitName, limit: Int, period: Duration = 1.minutes) = register(name) {
            rateLimiter(limit = limit, refillPeriod = period)
            requestKey { tokenKey(it) }
        }

        byIp(RateLimits.REGISTER, 5)
        byIp(RateLimits.LOGIN, 5)
        byIp(RateLimits.OAUTH, 20)
        byIp(RateLimits.REFRESH, 20)
        byToken(RateLimits.ME_READ, 60)
        byToken(RateLimits.ME_WRITE, 30)
        // The app uploads one day per change, plus one batch after a long offline time
        byToken(RateLimits.SYNC, 60)
        byToken(RateLimits.SUBSCRIPTION, 10)
        byToken(RateLimits.DUO_INVITE, 10, 10.minutes)
        byToken(RateLimits.DUO_JOIN, 10, 10.minutes)
    }
}
