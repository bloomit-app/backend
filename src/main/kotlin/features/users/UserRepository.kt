package features.users

import database.tables.AuthProviders
import database.tables.ProviderType
import database.tables.TreeDecor
import database.tables.TreeSpecies
import database.tables.Users
import kotlinx.coroutines.flow.singleOrNull
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Database access for users and linked login providers */

class UserRepository(private val database: R2dbcDatabase) {
    suspend fun existsByEmail(email: String): Boolean = suspendTransaction(database) {
        Users.selectAll().where { Users.email.lowerCase() eq email.lowercase() }.count() > 0
    }

    suspend fun findCredentialsByEmail(email: String): UserCredentials? = suspendTransaction(database) {
        Users.selectAll()
            .where { Users.email.lowerCase() eq email.lowercase() }
            .singleOrNull()
            ?.let { UserCredentials(it[Users.id].value, it[Users.passwordHash]) }
    }

    suspend fun createWithPassword(email: String, passwordHash: String, displayName: String, timezone: String): Long =
        suspendTransaction(database) {
            val userId = insertUser(email, passwordHash, displayName, timezone)
            AuthProviders.insert {
                it[AuthProviders.userId] = userId
                it[AuthProviders.provider] = ProviderType.EMAIL
                it[AuthProviders.providerUid] = userId.toString()
            }
            userId
        }

    suspend fun createFromProvider(
        provider: ProviderType,
        providerUid: String,
        email: String?,
        displayName: String,
        timezone: String,
    ): Long = suspendTransaction(database) {
        val userId = insertUser(email, null, displayName, timezone)
        AuthProviders.insert {
            it[AuthProviders.userId] = userId
            it[AuthProviders.provider] = provider
            it[AuthProviders.providerUid] = providerUid
        }
        userId
    }

    suspend fun findIdByProvider(provider: ProviderType, providerUid: String): Long? = suspendTransaction(database) {
        AuthProviders.selectAll()
            .where { (AuthProviders.provider eq provider) and (AuthProviders.providerUid eq providerUid) }
            .singleOrNull()
            ?.get(AuthProviders.userId)
            ?.value
    }

    suspend fun findById(id: Long): UserRecord? = suspendTransaction(database) {
        Users.selectAll().where { Users.id eq id }.singleOrNull()?.toRecord()
    }

    suspend fun update(id: Long, change: ProfileUpdate): Boolean = suspendTransaction(database) {
        Users.update({ Users.id eq id }) { row ->
            change.displayName?.let { row[Users.displayName] = it }
            change.timezone?.let { row[Users.timezone] = it }
            change.onboardingDone?.let { row[Users.onboardingDone] = it }
            change.answers?.let { answers ->
                answers.walkerType?.let { row[Users.walkerType] = it }
                answers.walkFrequency?.let { row[Users.walkFrequency] = it }
                answers.mainGoal?.let { row[Users.mainGoal] = it }
                answers.fitnessLevel?.let { row[Users.fitnessLevel] = it }
            }
            change.species?.let { row[Users.treeSpecies] = it }
            change.decor?.let { row[Users.treeDecor] = it }
        } > 0
    }

    suspend fun delete(id: Long): Boolean = suspendTransaction(database) {
        Users.deleteWhere { Users.id eq id } > 0
    }

    private suspend fun insertUser(email: String?, passwordHash: String?, displayName: String, timezone: String): Long {
        val inserted = Users.insert {
            it[Users.email] = email
            it[Users.passwordHash] = passwordHash
            it[Users.displayName] = displayName
            it[Users.timezone] = timezone
            it[Users.onboardingDone] = false
            it[Users.treeSpecies] = TreeSpecies.DEFAULT
            it[Users.treeDecor] = TreeDecor.DEFAULT
            it[Users.termsAcceptedAt] = OffsetDateTime.now(ZoneOffset.UTC)
        }
        return inserted[Users.id].value
    }

    private fun ResultRow.toRecord() = UserRecord(
        id = this[Users.id].value,
        email = this[Users.email],
        displayName = this[Users.displayName],
        timezone = runCatching { ZoneId.of(this[Users.timezone]) }.getOrDefault(ZoneOffset.UTC),
        onboardingDone = this[Users.onboardingDone],
        answers = ProfileAnswers(
            walkerType = this[Users.walkerType],
            walkFrequency = this[Users.walkFrequency],
            mainGoal = this[Users.mainGoal],
            fitnessLevel = this[Users.fitnessLevel],
        ),
        species = this[Users.treeSpecies],
        decor = this[Users.treeDecor],
        createdAt = this[Users.createdAt],
    )
}
