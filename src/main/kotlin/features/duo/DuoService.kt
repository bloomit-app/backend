package features.duo

import common.ConflictException
import common.NotFoundException
import common.PremiumRequiredException
import common.ValidationException
import database.isUniqueViolation
import features.days.DayService
import features.progress.ProgressCalculator
import features.progress.ProgressService
import features.progress.toResponse
import features.subscription.SubscriptionService
import features.users.UserRepository
import security.TokenHasher
import java.time.Clock
import java.time.Duration
import java.time.OffsetDateTime

/** Shared tree between two users: invite codes, join, leave and partner progress */

class DuoService(
    private val repository: DuoRepository,
    private val subscriptionService: SubscriptionService,
    private val userRepository: UserRepository,
    private val progressService: ProgressService,
    private val dayService: DayService,
    private val tokenHasher: TokenHasher,
    private val codeGenerator: InviteCodeGenerator = InviteCodeGenerator(),
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun createInvite(userId: Long): InviteResponse {
        if (!subscriptionService.isPremium(userId)) throw PremiumRequiredException("Starting a shared tree needs Bloomit Premium.")
        if (repository.findDuoIdOf(userId) != null) throw ConflictException("already_in_duo", "You already share a tree.")

        val code = codeGenerator.generate()
        val expiresAt = now().plus(INVITE_LIFETIME)
        repository.saveInvite(userId, tokenHasher.hash(code), expiresAt)
        return InviteResponse(code, expiresAt.toString())
    }

    suspend fun join(userId: Long, request: JoinDuoRequest): DuoResponse {
        val code = InviteCodeGenerator.normalize(request.code)
        if (!InviteCodeGenerator.isWellFormed(code)) {
            throw ValidationException("code", "invalid_code", "The code has ${InviteCodeGenerator.LENGTH} letters or digits.")
        }
        val invite = repository.findInvite(tokenHasher.hash(code))
        if (invite == null || invite.expiresAt.isBefore(now())) {
            throw NotFoundException("invite_not_found", "This code is unknown or expired.")
        }
        if (invite.inviterId == userId) throw ConflictException("own_invite", "You cannot use your own code.")
        if (repository.findDuoIdOf(userId) != null) throw ConflictException("already_in_duo", "You already share a tree.")
        if (repository.findDuoIdOf(invite.inviterId) != null || !subscriptionService.isPremium(invite.inviterId)) {
            throw ConflictException("invite_not_usable", "This code can no longer be used.")
        }

        try {
            repository.create(invite.inviterId, userId)
        } catch (e: Exception) {
            if (e.isUniqueViolation()) throw ConflictException("already_in_duo", "One of you already shares a tree.")
            throw e
        }
        return get(userId)
    }

    suspend fun get(userId: Long): DuoResponse {
        val membership = repository.membership(userId)
            ?: return DuoResponse(inviteExpiresAt = repository.findInviteExpiryOf(userId)?.takeIf { it.isAfter(now()) }?.toString())
        val partnerId = membership.partnerId ?: return DuoResponse(since = membership.since.toString())
        val partner = userRepository.findById(partnerId) ?: return DuoResponse(since = membership.since.toString())
        val user = userRepository.findById(userId) ?: throw NotFoundException("user_not_found", "This account does not exist.")

        val partnerProgress = progressService.compute(partnerId)
        val today = dayService.today(userId)
        val start = membership.since.atZoneSameInstant(user.timezone).toLocalDate()
        val validated = repository.validatedDays(listOf(userId, partnerId), start)
        val both = (validated[userId] ?: emptySet()) intersect (validated[partnerId] ?: emptySet())
        // Every day since the duo started is listed, so days with no record count as missed
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.associateWith { it in both }

        return DuoResponse(
            partner = PartnerResponse(
                displayName = partner.displayName,
                streakDays = partnerProgress.streakDays,
                stage = partnerProgress.stage.name,
                health = partnerProgress.health.name,
                todayValidated = partnerProgress.todayValidated,
            ),
            since = membership.since.toString(),
            shared = ProgressCalculator.compute(days, today).toResponse(),
        )
    }

    suspend fun leave(userId: Long) {
        val duoId = repository.findDuoIdOf(userId) ?: throw NotFoundException("not_in_duo", "You do not share a tree.")
        repository.delete(duoId)
    }

    suspend fun cancelInvite(userId: Long) {
        repository.deleteInviteOf(userId)
    }

    private fun now(): OffsetDateTime = OffsetDateTime.now(clock)

    private companion object {
        val INVITE_LIFETIME: Duration = Duration.ofHours(48)
    }
}
