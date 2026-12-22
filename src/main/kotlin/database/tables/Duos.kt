package database.tables

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.javatime.CurrentTimestampWithTimeZone
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/** Shared trees: a duo has two members, a user belongs to one duo at most */

object Duos : LongIdTable("duo") {
    val createdAt = timestampWithTimeZone("created_at").defaultExpression(CurrentTimestampWithTimeZone)
}

object DuoMembers : Table("duo_member") {
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE)
    val duoId = reference("duo_id", Duos, onDelete = ReferenceOption.CASCADE)
    val joinedAt = timestampWithTimeZone("joined_at").defaultExpression(CurrentTimestampWithTimeZone)

    override val primaryKey = PrimaryKey(userId)
}

object DuoInvites : Table("duo_invite") {
    val codeHash = text("code_hash")
    val inviterId = reference("inviter_id", Users, onDelete = ReferenceOption.CASCADE).uniqueIndex()
    val expiresAt = timestampWithTimeZone("expires_at")

    override val primaryKey = PrimaryKey(codeHash)
}
