package features.auth.google

import common.ApiException
import common.ConflictException
import common.toZoneIdOrNull
import database.isUniqueViolation
import database.tables.ProviderType
import features.auth.AuthResponse
import features.auth.GoogleAuthRequest
import features.auth.token.TokenIssuer
import features.users.UserRepository
import features.users.UserService
import io.ktor.http.*

/** Google sign in: opens a session, and creates the account on the first sign in */

class GoogleService(
    private val userRepository: UserRepository,
    private val userService: UserService,
    private val tokenVerifier: GoogleTokenVerifier,
    private val tokenIssuer: TokenIssuer,
) {
    suspend fun login(request: GoogleAuthRequest): AuthResponse {
        val identity = verify(request.idToken)

        userRepository.findIdByProvider(ProviderType.GOOGLE, identity.subject)?.let { userId ->
            return authResponse(userId, request.deviceName, created = false)
        }

        // No automatic link: the email of a password account is never verified
        if (identity.email != null && userRepository.existsByEmail(identity.email)) {
            throw ConflictException("email_taken", "An account with this email already exists. Log in with your password.")
        }
        if (request.termsAccepted != true) {
            throw ApiException(
                HttpStatusCode.NotFound,
                "registration_required",
                "No account is linked to this Google identity. Send termsAccepted = true to create one.",
            )
        }

        val userId = try {
            userRepository.createFromProvider(
                provider = ProviderType.GOOGLE,
                providerUid = identity.subject,
                email = identity.email,
                displayName = displayNameOf(identity),
                timezone = request.timezone.toZoneIdOrNull()?.id ?: DEFAULT_TIMEZONE,
            )
        } catch (e: Exception) {
            if (!e.isUniqueViolation()) throw e
            // Two requests at once: use the account created by the other one
            userRepository.findIdByProvider(ProviderType.GOOGLE, identity.subject)
                ?: throw ConflictException("email_taken", "An account with this email already exists.")
        }
        return authResponse(userId, request.deviceName, created = true)
    }

    private suspend fun verify(idToken: String): GoogleIdentity {
        val identity = try {
            tokenVerifier.verify(idToken)
        } catch (_: GoogleUnavailableException) {
            throw ApiException(HttpStatusCode.ServiceUnavailable, "google_unavailable", "Google is unavailable.")
        }

        return identity ?: throw ApiException(
            HttpStatusCode.Unauthorized,
            "invalid_google_token",
            "The Google ID token is invalid or expired.",
        )
    }

    private suspend fun authResponse(userId: Long, deviceName: String?, created: Boolean): AuthResponse {
        val tokens = tokenIssuer.open(userId, deviceName)
        return AuthResponse(tokens, userService.getMe(userId), created)
    }

    private fun displayNameOf(identity: GoogleIdentity): String =
        identity.name?.filterNot(Char::isISOControl)?.trim()?.take(NAME_MAX_LENGTH)?.ifEmpty { null } ?: DEFAULT_NAME

    private companion object {
        const val NAME_MAX_LENGTH = 40
        const val DEFAULT_NAME = "Bloomer"
        const val DEFAULT_TIMEZONE = "UTC"
    }
}
