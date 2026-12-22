package features.users

import database.tables.TreeDecor
import database.tables.TreeSpecies
import java.time.OffsetDateTime
import java.time.ZoneId

/** Account row as read from the database */

data class UserRecord(
    val id: Long,
    val email: String?,
    val displayName: String,
    val timezone: ZoneId,
    val onboardingDone: Boolean,
    val answers: ProfileAnswers,
    val species: TreeSpecies,
    val decor: TreeDecor,
    val createdAt: OffsetDateTime,
)

/** Fields to change on PATCH /me, null means unchanged */
data class ProfileUpdate(
    val displayName: String? = null,
    val timezone: String? = null,
    val onboardingDone: Boolean? = null,
    val answers: ProfileAnswers? = null,
    val species: TreeSpecies? = null,
    val decor: TreeDecor? = null,
)
