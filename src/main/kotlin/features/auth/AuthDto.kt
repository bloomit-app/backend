package features.auth

import features.users.MeResponse
import kotlinx.serialization.Serializable

/** Request and response models for sign in (toString hides secrets) */

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
    val deviceName: String? = null,
) {
    override fun toString() = "LoginRequest(deviceName=$deviceName, email=<redacted>, password=<redacted>)"
}

@Serializable
data class GoogleAuthRequest(
    val idToken: String,
    val termsAccepted: Boolean? = null,
    val deviceName: String? = null,
    val timezone: String? = null,
) {
    override fun toString() = "GoogleAuthRequest(termsAccepted=$termsAccepted, deviceName=$deviceName, idToken=<redacted>)"
}

@Serializable
data class RefreshRequest(
    val refreshToken: String,
) {
    override fun toString() = "RefreshRequest(refreshToken=<redacted>)"
}

@Serializable
data class TokenResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
) {
    override fun toString() = "TokenResponse(expiresIn=$expiresIn, accessToken=<redacted>, refreshToken=<redacted>)"
}

@Serializable
data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
    val user: MeResponse,
    val created: Boolean = false,
) {
    constructor(tokens: TokenResponse, user: MeResponse, created: Boolean) :
        this(tokens.accessToken, tokens.refreshToken, tokens.expiresIn, user, created)

    override fun toString() = "AuthResponse(user=$user, created=$created, accessToken=<redacted>, refreshToken=<redacted>)"
}
