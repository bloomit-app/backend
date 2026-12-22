package features.auth.token

/** Refresh token just created, with the raw value that is sent once to the client */

data class IssuedRefreshToken(val sessionId: Long, val rawToken: String, val userId: Long)
