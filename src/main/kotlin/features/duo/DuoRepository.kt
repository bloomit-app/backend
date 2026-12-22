package features.duo

import database.tables.DailyRecords
import database.tables.DuoInvites
import database.tables.DuoMembers
import database.tables.Duos
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.singleOrNull
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.select
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Database access for duos and invite codes */

data class DuoMembership(val duoId: Long, val partnerId: Long?, val since: OffsetDateTime)

data class InviteRecord(val inviterId: Long, val expiresAt: OffsetDateTime)

class DuoRepository(private val database: R2dbcDatabase) {
    suspend fun findDuoIdOf(userId: Long): Long? = suspendTransaction(database) {
        DuoMembers.selectAll().where { DuoMembers.userId eq userId }.singleOrNull()?.get(DuoMembers.duoId)?.value
    }

    suspend fun membership(userId: Long): DuoMembership? = suspendTransaction(database) {
        val own = DuoMembers.selectAll().where { DuoMembers.userId eq userId }.singleOrNull() ?: return@suspendTransaction null
        val duoId = own[DuoMembers.duoId].value
        val partnerId = DuoMembers.selectAll()
            .where { (DuoMembers.duoId eq duoId) and (DuoMembers.userId neq userId) }
            .singleOrNull()
            ?.get(DuoMembers.userId)
            ?.value
        DuoMembership(duoId, partnerId, own[DuoMembers.joinedAt])
    }

    suspend fun saveInvite(inviterId: Long, codeHash: String, expiresAt: OffsetDateTime) = suspendTransaction(database) {
        DuoInvites.deleteWhere { DuoInvites.inviterId eq inviterId }
        DuoInvites.insert {
            it[DuoInvites.codeHash] = codeHash
            it[DuoInvites.inviterId] = inviterId
            it[DuoInvites.expiresAt] = expiresAt
        }
    }

    suspend fun findInvite(codeHash: String): InviteRecord? = suspendTransaction(database) {
        DuoInvites.selectAll()
            .where { DuoInvites.codeHash eq codeHash }
            .singleOrNull()
            ?.let { InviteRecord(it[DuoInvites.inviterId].value, it[DuoInvites.expiresAt]) }
    }

    suspend fun findInviteExpiryOf(inviterId: Long): OffsetDateTime? = suspendTransaction(database) {
        DuoInvites.selectAll().where { DuoInvites.inviterId eq inviterId }.singleOrNull()?.get(DuoInvites.expiresAt)
    }

    suspend fun deleteInviteOf(inviterId: Long) = suspendTransaction(database) {
        DuoInvites.deleteWhere { DuoInvites.inviterId eq inviterId }
    }

    /** Creates the duo and removes the invite in one transaction; the primary key on user_id stops double joins */
    suspend fun create(inviterId: Long, joinerId: Long): Long = suspendTransaction(database) {
        val duoId = Duos.insert { it[Duos.createdAt] = OffsetDateTime.now(ZoneOffset.UTC) }[Duos.id].value
        listOf(inviterId, joinerId).forEach { member ->
            DuoMembers.insert {
                it[DuoMembers.userId] = member
                it[DuoMembers.duoId] = duoId
            }
        }
        DuoInvites.deleteWhere { DuoInvites.inviterId inList listOf(inviterId, joinerId) }
        duoId
    }

    suspend fun delete(duoId: Long) = suspendTransaction(database) {
        Duos.deleteWhere { Duos.id eq duoId }
    }

    /** Days validated by every listed user since [from] */
    suspend fun validatedDays(userIds: List<Long>, from: LocalDate): Map<Long, Set<LocalDate>> = suspendTransaction(database) {
        DailyRecords.select(DailyRecords.userId, DailyRecords.day)
            .where { (DailyRecords.userId inList userIds) and (DailyRecords.day greaterEq from) and (DailyRecords.validated eq true) }
            .map { it[DailyRecords.userId].value to it[DailyRecords.day] }
            .toList()
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }

    suspend fun deleteExpiredInvites(now: OffsetDateTime): Int = suspendTransaction(database) {
        DuoInvites.deleteWhere { DuoInvites.expiresAt less now }
    }

    /** Duos left with one member after an account was deleted */
    suspend fun deleteLonelyDuos(): Int = suspendTransaction(database) {
        val members = DuoMembers.selectAll().map { it[DuoMembers.duoId].value }.toList().groupingBy { it }.eachCount()
        val lonely = Duos.selectAll().map { it[Duos.id].value }.toList().filter { (members[it] ?: 0) < 2 }
        if (lonely.isEmpty()) 0 else Duos.deleteWhere { Duos.id inList lonely }
    }
}
