package database.tables

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

/** Login methods linked to an account (email or Google) */

object AuthProviders : Table("auth_provider") {
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE)

    val provider = pgEnumeration(
        name = "provider",
        sqlTypeName = "provider_type",
        fromDb = { ProviderType.fromDb(it as String) },
        toDb = { it.db },
    )
    val providerUid = text("provider_uid")

    override val primaryKey = PrimaryKey(provider, providerUid)
}
