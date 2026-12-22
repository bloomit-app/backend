package features.auth.session

import common.UnauthorizedException
import features.auth.AuthResponse
import features.auth.LoginRequest
import features.auth.RefreshRequest
import features.auth.TokenResponse
import features.auth.token.RefreshTokenService
import features.auth.token.TokenIssuer
import features.users.UserRepository
import features.users.UserService
import security.PasswordHasher

/** Login with email and password, refresh and logout */

class SessionService(
    private val userRepository: UserRepository,
    private val userService: UserService,
    private val passwordHasher: PasswordHasher,
    private val tokenIssuer: TokenIssuer,
    private val refreshTokenService: RefreshTokenService,
) {
    // Hash checked when the email is unknown, so both cases take the same time
    @Volatile
    private var cachedDummyHash: String? = null

    suspend fun login(request: LoginRequest): AuthResponse {
        val credentials = userRepository.findCredentialsByEmail(request.email.trim())
        val hash = credentials?.passwordHash
        val valid = passwordHasher.verify(request.password, hash ?: dummyHash()) && hash != null

        // Same error in every case so the existence of an email is not revealed
        if (!valid || credentials == null) {
            throw UnauthorizedException("invalid_credentials", "Incorrect email or password.")
        }
        val tokens = tokenIssuer.open(credentials.id, request.deviceName)
        return AuthResponse(tokens, userService.getMe(credentials.id), created = false)
    }

    private suspend fun dummyHash(): String =
        cachedDummyHash ?: passwordHasher.hash("bloomit-timing-guard").also { cachedDummyHash = it }

    suspend fun refresh(request: RefreshRequest): TokenResponse = tokenIssuer.refresh(request.refreshToken)

    suspend fun logout(sessionId: Long) = refreshTokenService.revokeSession(sessionId)

    suspend fun logoutWithRefreshToken(request: RefreshRequest) = refreshTokenService.revoke(request.refreshToken)
}
