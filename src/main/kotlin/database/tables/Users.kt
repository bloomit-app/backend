package database.tables

import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/** Accounts, profile answers and tree appearance */

object Users : LongIdTable("users") {
    val email = text("email").nullable()
    val passwordHash = text("password_hash").nullable()
    val displayName = text("display_name")
    val timezone = text("timezone")
    val onboardingDone = bool("onboarding_done")
    val walkerType = text("walker_type").nullable()
    val walkFrequency = text("walk_frequency").nullable()
    val mainGoal = text("main_goal").nullable()
    val fitnessLevel = text("fitness_level").nullable()
    val treeSpecies = pgEnumeration(
        name = "tree_species",
        sqlTypeName = "tree_species",
        fromDb = { TreeSpecies.fromDb(it as String) },
        toDb = { it.db },
    )
    val treeDecor = pgEnumeration(
        name = "tree_decor",
        sqlTypeName = "tree_decor",
        fromDb = { TreeDecor.fromDb(it as String) },
        toDb = { it.db },
    )
    val termsAcceptedAt = timestampWithTimeZone("terms_accepted_at")
    val createdAt = timestampWithTimeZone("created_at").databaseGenerated()
}
