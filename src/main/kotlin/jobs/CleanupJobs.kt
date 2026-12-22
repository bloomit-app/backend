package jobs

import features.auth.token.RefreshTokenRepository
import features.duo.DuoRepository
import io.ktor.server.application.Application
import io.ktor.server.application.log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/** Background jobs that remove dead refresh tokens, expired invites and broken duos */

fun Application.startCleanupJobs(
    refreshTokenRepository: RefreshTokenRepository,
    duoRepository: DuoRepository,
    interval: Duration = 6.hours,
    tokenRetention: Duration = 7.days,
) {
    val logger = log
    launch {
        while (isActive) {
            try {
                val now = OffsetDateTime.now(ZoneOffset.UTC)
                val tokens = refreshTokenRepository.deleteDeadBefore(now.minusSeconds(tokenRetention.inWholeSeconds))
                val invites = duoRepository.deleteExpiredInvites(now)
                val duos = duoRepository.deleteLonelyDuos()
                if (tokens + invites + duos > 0) {
                    logger.info("Cleanup: removed $tokens refresh tokens, $invites invites, $duos duos")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Cleanup job failed", e)
            }
            delay(interval)
        }
    }
}
