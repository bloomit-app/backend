package admin

import database.r2dbcUrlWithCredentials
import kotlinx.coroutines.runBlocking
import security.PasswordHasher
import java.security.SecureRandom
import kotlin.system.exitProcess

/**
 * Command line tool for admin accounts, run inside the API container:
 *   java -jar app.jar admin create <email>    creates the account, or gives it a new password and TOTP secret
 *   java -jar app.jar admin list
 *   java -jar app.jar admin disable <email>   closes its sessions and refuses its sign in
 *   java -jar app.jar admin enable <email>
 *   java -jar app.jar admin count             prints the number of admin accounts
 * Admin accounts are only managed here, never from the web panel.
 */

object AdminCli {
    private val EMAIL = Regex("^[^@\\s]{1,64}@[^@\\s]{1,190}\\.[^@\\s]{2,}$")
    private const val PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"

    fun run(args: List<String>) {
        val code = try {
            runBlocking { execute(args) }
        } catch (e: Exception) {
            System.err.println("Error: ${e.message}")
            1
        }
        exitProcess(code)
    }

    private suspend fun execute(args: List<String>): Int {
        val command = args.firstOrNull()
        val email = args.getOrNull(1)?.trim()
        val repository = AdminRepository(
            Sql.connect(
                r2dbcUrlWithCredentials(
                    env("DB_URL", "r2dbc:postgresql://localhost:5432/bloomit"),
                    env("DB_USER", "postgres"),
                    env("DB_PASSWORD", "postgres"),
                )
            )
        )

        return when (command) {
            "create", "reset" -> {
                if (email == null || !EMAIL.matches(email)) return usage("a valid email is needed")
                val config = AdminConfig.fromEnv()
                if (config.secretKey.isBlank()) return usage("ADMIN_SECRET_KEY is empty (openssl rand -base64 32)")
                val box = SecretBox(config.secretKey)
                val password = newPassword()
                val secret = Totp.newSecret()
                repository.createOrReset(email, PasswordHasher().hash(password), box.encrypt(secret))
                repository.audit(null, email, "admin_account_reset", null, "command line", null)
                // Machine readable lines, read by the setup script
                println("ADMIN_EMAIL=$email")
                println("ADMIN_PASSWORD=$password")
                println("TOTP_SECRET=${Totp.base32(secret)}")
                println("TOTP_URI=${Totp.otpauthUri("Bloomit Admin", email, secret)}")
                0
            }
            "list" -> {
                repository.list().forEach { admin ->
                    val state = when {
                        admin.disabled -> "disabled"
                        admin.lockedUntil != null -> "locked until ${admin.lockedUntil}"
                        else -> "active"
                    }
                    println("${admin.id}\t${admin.email}\t$state\tlast login: ${admin.lastLoginAt ?: "never"}")
                }
                0
            }
            "disable", "enable" -> {
                if (email == null) return usage("an email is needed")
                if (!repository.setDisabled(email, command == "disable")) return usage("no admin account with this email")
                repository.audit(null, email, "admin_account_$command", null, "command line", null)
                println("$email: ${command}d")
                0
            }
            "count" -> {
                println(repository.count())
                0
            }
            else -> usage(null)
        }
    }

    // 4 groups of 5 characters, about 116 bits of entropy, without look-alike characters (0/O, 1/l)
    private fun newPassword(): String {
        val random = SecureRandom()
        return (1..4).joinToString("-") {
            (1..5).map { PASSWORD_ALPHABET[random.nextInt(PASSWORD_ALPHABET.length)] }.joinToString("")
        }
    }

    private fun env(name: String, default: String) = System.getenv(name)?.takeIf { it.isNotBlank() } ?: default

    private fun usage(error: String?): Int {
        if (error != null) System.err.println("Error: $error")
        System.err.println("Usage: admin create|reset|disable|enable <email>, admin list, admin count")
        return 2
    }
}
