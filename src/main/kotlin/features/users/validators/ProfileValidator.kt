package features.users.validators

import common.FieldError
import common.ValidationException
import common.toZoneIdOrNull
import database.tables.TreeDecor
import database.tables.TreeSpecies
import features.users.ProfileAnswers
import features.users.ProfileUpdate
import features.users.UpdateMeRequest

/** Validates profile changes and display names */

object ProfileValidator {
    const val DISPLAY_NAME_MAX_LENGTH = 40

    val WALKER_TYPES = setOf("occasional", "regular", "hiker", "sporty")
    val WALK_FREQUENCIES = setOf("daily", "three_to_five", "one_to_two", "rarely")
    val MAIN_GOALS = setOf("lose_weight", "stay_active", "endurance", "less_stress")
    val FITNESS_LEVELS = setOf("beginner", "intermediate", "advanced")

    private val CONTROL_CHARS = Regex("\\p{Cc}")

    fun validate(request: UpdateMeRequest): ProfileUpdate {
        val errors = mutableListOf<FieldError>()

        val displayName = request.displayName?.let { cleanDisplayName(it, errors) }

        val timezone = request.timezone?.let { raw ->
            raw.toZoneIdOrNull()?.id ?: run {
                errors += FieldError("timezone", "invalid_timezone", "Use a time zone name like Europe/Brussels.")
                null
            }
        }

        request.profile?.let { checkAnswers(it, errors) }

        val species = request.species?.let { raw ->
            TreeSpecies.fromApi(raw) ?: run {
                errors += FieldError("species", "invalid_value", "Unknown tree species.")
                null
            }
        }
        val decor = request.decor?.let { raw ->
            TreeDecor.fromApi(raw) ?: run {
                errors += FieldError("decor", "invalid_value", "Unknown decor.")
                null
            }
        }

        if (errors.isNotEmpty()) throw ValidationException(errors)
        return ProfileUpdate(
            displayName = displayName,
            timezone = timezone,
            onboardingDone = request.onboardingDone,
            answers = request.profile,
            species = species,
            decor = decor,
        )
    }

    fun cleanDisplayName(value: String, errors: MutableList<FieldError>): String? {
        val cleaned = value.trim()
        if (cleaned.isEmpty() || cleaned.length > DISPLAY_NAME_MAX_LENGTH || CONTROL_CHARS.containsMatchIn(cleaned)) {
            errors += FieldError(
                "displayName",
                "invalid_format",
                "Display name must be 1 to $DISPLAY_NAME_MAX_LENGTH characters, without control characters.",
            )
            return null
        }
        return cleaned
    }

    private fun checkAnswers(answers: ProfileAnswers, errors: MutableList<FieldError>) {
        fun check(field: String, value: String?, allowed: Set<String>) {
            if (value != null && value !in allowed) {
                errors += FieldError("profile.$field", "invalid_value", "Allowed values: ${allowed.joinToString(", ")}.")
            }
        }
        check("walkerType", answers.walkerType, WALKER_TYPES)
        check("walkFrequency", answers.walkFrequency, WALK_FREQUENCIES)
        check("mainGoal", answers.mainGoal, MAIN_GOALS)
        check("fitnessLevel", answers.fitnessLevel, FITNESS_LEVELS)
    }
}
