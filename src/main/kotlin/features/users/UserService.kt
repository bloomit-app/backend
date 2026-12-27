package features.users

import common.ConflictException
import common.NotFoundException
import common.PremiumRequiredException
import database.isUniqueViolation
import database.tables.TreeDecor
import database.tables.TreeSpecies
import features.auth.AuthResponse
import features.auth.token.RefreshTokenService
import features.auth.token.TokenIssuer
import features.duo.DuoRepository
import features.subscription.SubscriptionService
import features.subscription.SyncAccess
import features.users.validators.ProfileValidator
import features.users.validators.RegisterValidator
import security.CommonPasswordChecker
import security.PasswordHasher

/** Account creation, profile reading and changes, and account deletion */

class UserService(
    private val userRepository: UserRepository,
    private val passwordHasher: PasswordHasher,
    private val commonPasswordChecker: CommonPasswordChecker,
    private val subscriptionService: SubscriptionService,
    private val syncAccess: SyncAccess,
    private val duoRepository: DuoRepository,
    private val tokenIssuer: TokenIssuer,
    private val refreshTokenService: RefreshTokenService,
) {
    suspend fun register(request: RegisterRequest): AuthResponse {
        val newUser = RegisterValidator.validate(request)

        if (userRepository.existsByEmail(newUser.email)) {
            throw ConflictException("email_taken", "An account with this email already exists.")
        }
        // Same error code as before, the app already knows it
        if (commonPasswordChecker.isTooCommon(newUser.password)) {
            throw ConflictException("compromised_password", "This password is too common. Please choose another one.")
        }

        val passwordHash = passwordHasher.hash(newUser.password)
        val userId = try {
            userRepository.createWithPassword(newUser.email, passwordHash, newUser.displayName, newUser.timezone)
        } catch (e: Exception) {
            if (e.isUniqueViolation()) throw ConflictException("email_taken", "An account with this email already exists.")
            throw e
        }

        val tokens = tokenIssuer.open(userId, request.deviceName)
        return AuthResponse(tokens, getMe(userId), created = true)
    }

    suspend fun getMe(userId: Long): MeResponse {
        val user = userRepository.findById(userId) ?: throw NotFoundException("user_not_found", "This account does not exist.")
        return MeResponse(
            id = user.id,
            email = user.email,
            displayName = user.displayName,
            timezone = user.timezone.id,
            onboardingDone = user.onboardingDone,
            profile = user.answers,
            species = user.species.name,
            decor = user.decor.name,
            premium = subscriptionService.status(userId),
            inDuo = duoRepository.findDuoIdOf(userId) != null,
            syncEnabled = syncAccess.isEnabled(userId),
            billingAccountId = subscriptionService.billingAccountId(userId),
            createdAt = user.createdAt.toString(),
        )
    }

    suspend fun updateMe(userId: Long, request: UpdateMeRequest): MeResponse {
        val change = ProfileValidator.validate(request)
        val wantsPremiumLook = (change.species != null && change.species != TreeSpecies.DEFAULT) ||
            (change.decor != null && change.decor != TreeDecor.DEFAULT)
        if (wantsPremiumLook && !subscriptionService.isPremium(userId)) {
            throw PremiumRequiredException("Other trees and decors need Bloomit Premium.")
        }
        if (!userRepository.update(userId, change)) throw NotFoundException("user_not_found", "This account does not exist.")
        return getMe(userId)
    }

    /** Revokes every session first, so access tokens stop working right away */
    suspend fun deleteMe(userId: Long) {
        refreshTokenService.revokeAllSessions(userId)
        duoRepository.findDuoIdOf(userId)?.let { duoRepository.delete(it) }
        if (!userRepository.delete(userId)) throw NotFoundException("user_not_found", "This account does not exist.")
    }
}
