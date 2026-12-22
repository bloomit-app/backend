package features.auth.token

import features.auth.TokenResponse
import security.JwtService

/** Issues access and refresh tokens for every login method and for refresh */

class TokenIssuer(
    private val refreshTokenService: RefreshTokenService,
    private val jwtService: JwtService,
) {
    suspend fun open(userId: Long, deviceName: String?): TokenResponse =
        tokens(refreshTokenService.create(userId, deviceName))

    suspend fun refresh(rawRefreshToken: String): TokenResponse =
        tokens(refreshTokenService.rotate(rawRefreshToken))

    private fun tokens(issued: IssuedRefreshToken) = TokenResponse(
        accessToken = jwtService.generateAccessToken(issued.userId, issued.sessionId),
        refreshToken = issued.rawToken,
        expiresIn = jwtService.accessTokenLifetime.seconds,
    )
}
