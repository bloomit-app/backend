package features.habits

import kotlinx.serialization.Serializable

/** Request and response models for habits */

@Serializable
data class HabitResponse(
    val habit: String,
    val active: Boolean,
    val goal: Double,
    val premium: Boolean,
    val minGoal: Double,
    val maxGoal: Double,
    val step: Double,
)

@Serializable
data class UpdateHabitRequest(
    val active: Boolean? = null,
    val goal: Double? = null,
)

fun HabitSetting.toResponse(): HabitResponse {
    val rule = HabitRules.rule(habit)
    return HabitResponse(
        habit = habit.name,
        active = active,
        goal = goal,
        premium = habit.premium,
        minGoal = rule.minGoal,
        maxGoal = rule.maxGoal,
        step = rule.step,
    )
}
