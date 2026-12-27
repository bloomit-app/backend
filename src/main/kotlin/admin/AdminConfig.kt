package admin

import io.ktor.server.config.ApplicationConfig
import java.net.InetAddress
import java.time.Duration

/** Settings of the admin panel (section "admin" of application.yaml, ADMIN_* variables) */

data class AdminConfig(
    val enabled: Boolean,
    val port: Int,
    val secretKey: String,
    // Public address of the panel, every change must come with this Origin header
    val publicOrigin: String,
    // false only for local tests over plain http
    val secureCookie: Boolean,
    val trustProxyHeaders: Boolean,
    // Empty means every address can open the login page
    val allowedIps: List<IpRange>,
    val sessionIdle: Duration,
    val sessionMax: Duration,
    // Public URLs checked on the "Services" page (Caddy, TLS certificates, other APIs of the server)
    val probeUrls: List<String>,
) {
    // The __Host- prefix makes the browser refuse the cookie unless it is Secure, on "/" and without Domain
    val cookieName: String get() = if (secureCookie) "__Host-bloomit_admin" else "bloomit_admin"

    fun isAllowed(ip: String): Boolean = allowedIps.isEmpty() || allowedIps.any { it.contains(ip) }

    companion object {
        fun from(config: ApplicationConfig): AdminConfig {
            fun value(name: String) = config.propertyOrNull("admin.$name")?.getString().orEmpty()
            return build(::value)
        }

        /** Same settings from the environment, for the command line tool */
        fun fromEnv(): AdminConfig = build { name ->
            System.getenv("ADMIN_" + name.uppercase().replace('-', '_')).orEmpty()
        }

        private fun build(value: (String) -> String) = AdminConfig(
            enabled = value("enabled").toBoolean(),
            port = value("port").toIntOrNull() ?: 8081,
            secretKey = value("secret-key"),
            publicOrigin = value("public-origin").ifBlank { "http://localhost:8081" }.trimEnd('/'),
            secureCookie = value("secure-cookie").ifBlank { "true" }.toBoolean(),
            trustProxyHeaders = value("trust-proxy-headers").toBoolean(),
            allowedIps = value("allowed-ips").split(',').map { it.trim() }.filter { it.isNotEmpty() }.map(IpRange::parse),
            sessionIdle = Duration.ofMinutes(value("session-idle-minutes").toLongOrNull() ?: 30),
            sessionMax = Duration.ofHours(value("session-max-hours").toLongOrNull() ?: 8),
            probeUrls = value("probe-urls").split(',').map { it.trim() }.filter { it.startsWith("https://") || it.startsWith("http://") },
        )
    }
}

/** One IP address or a CIDR range such as 203.0.113.0/24 or 2001:db8::/32 */
class IpRange(private val network: ByteArray, private val prefix: Int) {

    fun contains(ip: String): Boolean {
        val address = parseLiteral(ip) ?: return false
        if (address.size != network.size) return false
        var bits = prefix
        for (i in address.indices) {
            if (bits <= 0) return true
            val mask = if (bits >= 8) 0xff else (0xff shl (8 - bits)) and 0xff
            if ((address[i].toInt() and mask) != (network[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }

    companion object {
        fun parse(text: String): IpRange {
            val parts = text.split('/')
            val address = parseLiteral(parts[0]) ?: throw IllegalArgumentException("ADMIN_ALLOWED_IPS: invalid address $text")
            val prefix = parts.getOrNull(1)?.toIntOrNull() ?: (address.size * 8)
            require(prefix in 0..(address.size * 8)) { "ADMIN_ALLOWED_IPS: invalid prefix in $text" }
            return IpRange(address, prefix)
        }

        // Only literal addresses: InetAddress would otherwise do a DNS lookup on names
        private fun parseLiteral(ip: String): ByteArray? {
            val clean = ip.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
            val looksLikeIp = clean.isNotEmpty() && clean.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' }
            if (!looksLikeIp) return null
            return try {
                val bytes = InetAddress.getByName(clean).address
                // IPv4 written as ::ffff:1.2.3.4
                if (bytes.size == 16 && bytes.sliceArray(0 until 10).all { it == 0.toByte() } &&
                    bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
                ) bytes.sliceArray(12 until 16) else bytes
            } catch (_: Exception) {
                null
            }
        }
    }
}
