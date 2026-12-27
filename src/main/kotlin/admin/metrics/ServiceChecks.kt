package admin.metrics

import admin.Sql
import admin.long
import admin.str
import common.AppVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import security.SessionRevocationStore
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Instant

/** State of each service the API depends on, shown on the "Services" page */

@Serializable
data class ServiceStatus(
    val name: String,
    // up, degraded, down, off (not configured on purpose)
    val status: String,
    val latencyMs: Long? = null,
    val message: String? = null,
    val details: List<Detail> = emptyList(),
)

@Serializable
data class Detail(val label: String, val value: String)

class ServiceChecks(
    private val sql: Sql,
    private val revocationStore: SessionRevocationStore,
    private val googleSignInConfigured: Boolean,
    private val googlePlayConfigured: Boolean,
    private val devGrantEnabled: Boolean,
    private val swaggerEnabled: Boolean,
    private val probeUrls: List<String>,
) {
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    suspend fun run(): List<ServiceStatus> = coroutineScope {
        val checks = listOf(
            async { timed("PostgreSQL") { postgres() } },
            async { timed("Redis") { redis() } },
        ) + probeUrls.map { url -> async { timed(url.removePrefix("https://").removePrefix("http://")) { probe(url) } } }
        listOf(api()) + checks.awaitAll() + configuration()
    }

    private fun api() = ServiceStatus(
        name = "API Bloomit",
        status = "up",
        message = "Ce processus répond (le panel tourne dans le même conteneur).",
        details = listOf(
            Detail("Version", AppVersion.current),
            Detail("Démarrée", RequestMetrics.startedAt.toString()),
        ),
    )

    private suspend fun postgres(): ServiceStatus {
        val row = sql.queryOne(
            """
            SELECT current_setting('server_version') AS version,
                pg_database_size(current_database())::bigint AS bytes,
                (SELECT count(*) FROM pg_stat_activity WHERE datname = current_database())::bigint AS connections,
                (SELECT count(*) FROM users)::bigint AS users
            """.trimIndent(),
        ) { r -> listOf(r.str("version").orEmpty(), r.long("bytes").toString(), r.long("connections").toString(), r.long("users").toString()) }
            ?: return ServiceStatus("PostgreSQL", "down", message = "Aucune réponse")
        return ServiceStatus(
            name = "PostgreSQL",
            status = "up",
            details = listOf(
                Detail("Version", row[0]),
                Detail("Taille de la base", humanBytes(row[1].toLong())),
                Detail("Connexions", row[2]),
                Detail("Comptes", row[3]),
            ),
        )
    }

    private suspend fun redis(): ServiceStatus {
        if (!revocationStore.isHealthy()) {
            return ServiceStatus("Redis", "degraded", message = "Injoignable : les sessions révoquées restent valides jusqu'à 15 min")
        }
        val info = revocationStore.serverInfo().orEmpty()
        return ServiceStatus(
            name = "Redis",
            status = "up",
            details = listOfNotNull(
                info["redis_version"]?.let { Detail("Version", it) },
                info["used_memory_human"]?.let { Detail("Mémoire utilisée", it) },
                info["connected_clients"]?.let { Detail("Clients", it) },
                info["uptime_in_seconds"]?.toLongOrNull()?.let { Detail("En ligne depuis", humanDuration(it)) },
            ),
        )
    }

    // Goes out through the internet and back through Caddy: checks DNS, TLS and the reverse proxy
    private suspend fun probe(url: String): ServiceStatus = withContext(Dispatchers.IO) {
        val name = url.removePrefix("https://").removePrefix("http://")
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(5))
            .header("User-Agent", "Bloomit-Admin-Probe")
            .GET()
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.discarding())
        val certificate = response.sslSession().orElse(null)?.peerCertificates?.firstOrNull() as? X509Certificate
        val daysLeft = certificate?.notAfter?.toInstant()?.let { Duration.between(Instant.now(), it).toDays() }
        val status = when {
            response.statusCode() >= 500 -> "down"
            daysLeft != null && daysLeft < 10 -> "degraded"
            else -> "up"
        }
        ServiceStatus(
            name = name,
            status = status,
            message = if (daysLeft != null && daysLeft < 10) "Le certificat TLS expire bientôt" else null,
            details = listOfNotNull(
                Detail("Réponse HTTP", response.statusCode().toString()),
                certificate?.let { Detail("Certificat valable jusqu'au", it.notAfter.toInstant().toString().take(10)) },
                daysLeft?.let { Detail("Jours restants", it.toString()) },
                certificate?.issuerX500Principal?.name?.let { issuer ->
                    Detail("Émetteur", issuer.split(',').firstOrNull { it.trim().startsWith("O=") }?.substringAfter("O=") ?: issuer.take(60))
                },
            ),
        )
    }

    private fun configuration(): List<ServiceStatus> = listOf(
        ServiceStatus(
            name = "Connexion Google",
            status = if (googleSignInConfigured) "up" else "off",
            message = if (googleSignInConfigured) "GOOGLE_WEB_CLIENT_ID configuré" else "GOOGLE_WEB_CLIENT_ID vide : le bouton Google répond 503",
        ),
        ServiceStatus(
            name = "Google Play (achats)",
            status = if (googlePlayConfigured) "up" else "off",
            message = if (googlePlayConfigured) "Compte de service chargé" else "Pas de compte de service : les achats répondent 503 billing_unavailable",
        ),
        ServiceStatus(
            name = "Premium de test (dev-grant)",
            status = if (devGrantEnabled) "degraded" else "up",
            message = if (devGrantEnabled) "ACTIVÉ : n'importe quel compte peut se donner Premium. À couper en production" else "Désactivé",
        ),
        ServiceStatus(
            name = "Swagger UI",
            status = if (swaggerEnabled) "degraded" else "up",
            message = if (swaggerEnabled) "Visible publiquement sur /openapi" else "Désactivé",
        ),
    )

    private suspend fun timed(name: String, block: suspend () -> ServiceStatus): ServiceStatus {
        val start = System.nanoTime()
        return try {
            val result = withTimeoutOrNull(6_000) { block() }
                ?: return ServiceStatus(name, "down", message = "Pas de réponse en 6 secondes")
            result.copy(latencyMs = (System.nanoTime() - start) / 1_000_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ServiceStatus(name, "down", latencyMs = (System.nanoTime() - start) / 1_000_000, message = e.message?.take(200) ?: e.javaClass.simpleName)
        }
    }

    companion object {
        fun humanBytes(bytes: Long): String {
            if (bytes < 1_024) return "$bytes o"
            val units = listOf("Kio", "Mio", "Gio", "Tio")
            var value = bytes / 1_024.0
            var unit = 0
            while (value >= 1_024 && unit < units.lastIndex) {
                value /= 1_024
                unit++
            }
            return "%.1f %s".format(value, units[unit])
        }

        fun humanDuration(seconds: Long): String {
            val days = seconds / 86_400
            val hours = (seconds % 86_400) / 3_600
            val minutes = (seconds % 3_600) / 60
            return when {
                days > 0 -> "$days j $hours h"
                hours > 0 -> "$hours h $minutes min"
                else -> "$minutes min"
            }
        }
    }
}
