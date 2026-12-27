package admin.metrics

import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.plugins.callid.callId
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.util.AttributeKey
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Traffic of the public API over the last hour, kept in memory (one bucket per minute).
 * Nothing personal is stored: paths are reduced to their shape (/api/v1/me/days/{date}).
 */

@Serializable
data class MinuteTraffic(val minute: Long, val requests: Long, val clientErrors: Long, val serverErrors: Long, val avgMs: Double)

@Serializable
data class RouteTraffic(val route: String, val requests: Long, val serverErrors: Long, val avgMs: Double)

@Serializable
data class RecentError(val at: String, val method: String, val route: String, val status: Int, val requestId: String?)

@Serializable
data class TrafficSnapshot(
    val startedAt: String,
    val totalRequests: Long,
    val totalServerErrors: Long,
    val lastHourRequests: Long,
    val lastHourClientErrors: Long,
    val lastHourServerErrors: Long,
    val lastHourUnauthorized: Long,
    val lastHourRateLimited: Long,
    val p50Ms: Double?,
    val p95Ms: Double?,
    val maxMs: Double,
    val minutes: List<MinuteTraffic>,
    val topRoutes: List<RouteTraffic>,
    val recentErrors: List<RecentError>,
)

object RequestMetrics {
    private const val MINUTES = 60
    private const val MAX_ROUTES_PER_MINUTE = 200
    private const val MAX_RECENT_ERRORS = 30

    // Upper bounds of the latency histogram, in milliseconds
    private val BOUNDS_MS = longArrayOf(5, 10, 25, 50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000, Long.MAX_VALUE)

    private class RouteStat {
        val requests = AtomicLong()
        val serverErrors = AtomicLong()
        val totalMicros = AtomicLong()
    }

    private class Bucket(val minute: Long) {
        val requests = AtomicLong()
        val clientErrors = AtomicLong()
        val serverErrors = AtomicLong()
        val unauthorized = AtomicLong()
        val rateLimited = AtomicLong()
        val totalMicros = AtomicLong()
        val maxMicros = AtomicLong()
        val histogram = AtomicLongArray(BOUNDS_MS.size)
        val routes = ConcurrentHashMap<String, RouteStat>()
    }

    private val buckets = arrayOfNulls<Bucket>(MINUTES)
    private val totalRequests = AtomicLong()
    private val totalServerErrors = AtomicLong()
    private val recentErrors = ConcurrentLinkedDeque<RecentError>()
    val startedAt: Instant = Instant.now()

    fun record(method: String, path: String, status: Int, micros: Long, requestId: String?) {
        val minute = System.currentTimeMillis() / 60_000
        val bucket = bucketFor(minute)
        val route = normalize(path)
        bucket.requests.incrementAndGet()
        bucket.totalMicros.addAndGet(micros)
        bucket.maxMicros.accumulateAndGet(micros) { a, b -> maxOf(a, b) }
        val ms = micros / 1_000
        bucket.histogram.incrementAndGet(BOUNDS_MS.indexOfFirst { ms <= it })
        when {
            status >= 500 -> bucket.serverErrors.incrementAndGet()
            status >= 400 -> bucket.clientErrors.incrementAndGet()
        }
        if (status == 401) bucket.unauthorized.incrementAndGet()
        if (status == 429) bucket.rateLimited.incrementAndGet()

        val stat = bucket.routes[route]
            ?: if (bucket.routes.size < MAX_ROUTES_PER_MINUTE) bucket.routes.computeIfAbsent(route) { RouteStat() }
            else bucket.routes.computeIfAbsent("(autres)") { RouteStat() }
        stat.requests.incrementAndGet()
        stat.totalMicros.addAndGet(micros)
        if (status >= 500) stat.serverErrors.incrementAndGet()

        totalRequests.incrementAndGet()
        if (status >= 500) {
            totalServerErrors.incrementAndGet()
            recentErrors.addFirst(RecentError(Instant.now().toString(), method, route, status, requestId))
            while (recentErrors.size > MAX_RECENT_ERRORS) recentErrors.pollLast()
        }
    }

    fun snapshot(): TrafficSnapshot {
        val nowMinute = System.currentTimeMillis() / 60_000
        val live = (0 until MINUTES).mapNotNull { offset ->
            val minute = nowMinute - (MINUTES - 1 - offset)
            buckets[(minute % MINUTES).toInt()]?.takeIf { it.minute == minute }
        }
        val minutes = (0 until MINUTES).map { offset ->
            val minute = nowMinute - (MINUTES - 1 - offset)
            val bucket = live.firstOrNull { it.minute == minute }
            if (bucket == null) {
                MinuteTraffic(minute * 60, 0, 0, 0, 0.0)
            } else {
                val requests = bucket.requests.get()
                MinuteTraffic(
                    minute = minute * 60,
                    requests = requests,
                    clientErrors = bucket.clientErrors.get(),
                    serverErrors = bucket.serverErrors.get(),
                    avgMs = if (requests == 0L) 0.0 else bucket.totalMicros.get() / 1_000.0 / requests,
                )
            }
        }

        val histogram = LongArray(BOUNDS_MS.size)
        live.forEach { bucket -> for (i in histogram.indices) histogram[i] += bucket.histogram.get(i) }

        val routes = HashMap<String, LongArray>()
        live.forEach { bucket ->
            bucket.routes.forEach { (route, stat) ->
                val sums = routes.getOrPut(route) { LongArray(3) }
                sums[0] += stat.requests.get()
                sums[1] += stat.serverErrors.get()
                sums[2] += stat.totalMicros.get()
            }
        }
        val topRoutes = routes.entries.sortedByDescending { it.value[0] }.take(12).map { (route, sums) ->
            RouteTraffic(route, sums[0], sums[1], if (sums[0] == 0L) 0.0 else sums[2] / 1_000.0 / sums[0])
        }

        return TrafficSnapshot(
            startedAt = startedAt.toString(),
            totalRequests = totalRequests.get(),
            totalServerErrors = totalServerErrors.get(),
            lastHourRequests = live.sumOf { it.requests.get() },
            lastHourClientErrors = live.sumOf { it.clientErrors.get() },
            lastHourServerErrors = live.sumOf { it.serverErrors.get() },
            lastHourUnauthorized = live.sumOf { it.unauthorized.get() },
            lastHourRateLimited = live.sumOf { it.rateLimited.get() },
            p50Ms = percentile(histogram, 0.50),
            p95Ms = percentile(histogram, 0.95),
            maxMs = (live.maxOfOrNull { it.maxMicros.get() } ?: 0L) / 1_000.0,
            minutes = minutes,
            topRoutes = topRoutes,
            recentErrors = recentErrors.toList(),
        )
    }

    // Upper bound of the histogram bin that holds the percentile, a safe estimate
    private fun percentile(histogram: LongArray, fraction: Double): Double? {
        val total = histogram.sum()
        if (total == 0L) return null
        val target = (total * fraction).toLong().coerceAtLeast(1)
        var seen = 0L
        for (i in histogram.indices) {
            seen += histogram[i]
            if (seen >= target) return if (BOUNDS_MS[i] == Long.MAX_VALUE) 10_000.0 else BOUNDS_MS[i].toDouble()
        }
        return null
    }

    private fun bucketFor(minute: Long): Bucket {
        val index = (minute % MINUTES).toInt()
        val current = buckets[index]
        if (current != null && current.minute == minute) return current
        synchronized(buckets) {
            val again = buckets[index]
            if (again != null && again.minute == minute) return again
            return Bucket(minute).also { buckets[index] = it }
        }
    }

    // /api/v1/me/days/2026-05-01 -> /api/v1/me/days/{date}, /api/v1/users/42 -> /api/v1/users/{id}
    internal fun normalize(path: String): String {
        if (!path.startsWith("/api")) return if (path in setOf("/", "/health", "/ready")) path else "(hors API)"
        return path.split('/').joinToString("/") { part ->
            when {
                part.isEmpty() -> part
                part.all { it.isDigit() } -> "{id}"
                DATE.matches(part) -> "{date}"
                part.length > 24 -> "{token}"
                part in KNOWN_HABITS -> "{habit}"
                else -> part.take(40)
            }
        }
    }

    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val KNOWN_HABITS = setOf("steps", "water", "nutrition", "sleep", "fasting", "breathing", "STEPS", "WATER", "NUTRITION", "SLEEP", "FASTING", "BREATHING")
}

private val StartKey = AttributeKey<Long>("bloomit-request-start")

/** Installed on the public API: measures every call for the admin panel */
val RequestMetricsPlugin = createApplicationPlugin("RequestMetrics") {
    onCall { call -> call.attributes.put(StartKey, System.nanoTime()) }
    on(ResponseSent) { call ->
        val start = call.attributes.getOrNull(StartKey) ?: return@on
        RequestMetrics.record(
            method = call.request.httpMethod.value,
            path = call.request.path(),
            status = call.response.status()?.value ?: 0,
            micros = (System.nanoTime() - start) / 1_000,
            requestId = call.callId,
        )
    }
}
