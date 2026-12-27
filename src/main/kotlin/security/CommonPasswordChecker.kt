package security

import org.slf4j.LoggerFactory

/** Refuses very common or trivial passwords, from the local list common-passwords.txt (no network call) */

class CommonPasswordChecker(
    private val blocklist: Set<String> = loadBlocklist(),
) {
    fun isTooCommon(password: String): Boolean {
        val lower = password.lowercase()
        if (lower in blocklist) return true
        // "aaaaaaaa", "abababab" and similar
        return lower.toSet().size <= 3
    }

    companion object {
        private val log = LoggerFactory.getLogger(CommonPasswordChecker::class.java)

        private fun loadBlocklist(): Set<String> {
            val stream = CommonPasswordChecker::class.java.getResourceAsStream("/common-passwords.txt")
            if (stream == null) {
                log.warn("common-passwords.txt not found: local blocklist is empty")
                return emptySet()
            }
            return stream.bufferedReader().useLines { lines ->
                lines.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toHashSet()
            }
        }
    }
}
