package features.habits

import database.tables.HabitType

/** Default goals, allowed ranges and the rule that validates a day */

data class HabitRule(
    val habit: HabitType,
    val defaultGoal: Double,
    val minGoal: Double,
    val maxGoal: Double,
    val step: Double,
    val defaultActive: Boolean,
    // Highest value accepted for one day, to refuse obvious mistakes
    val maxDailyValue: Double,
)

data class HabitSetting(val habit: HabitType, val active: Boolean, val goal: Double)

object HabitRules {
    private const val EPSILON = 0.001

    val all: Map<HabitType, HabitRule> = listOf(
        HabitRule(HabitType.STEPS, 10_000.0, 2_000.0, 30_000.0, 500.0, defaultActive = true, maxDailyValue = 200_000.0),
        HabitRule(HabitType.WATER, 1.5, 0.5, 4.0, 0.25, defaultActive = true, maxDailyValue = 20.0),
        HabitRule(HabitType.NUTRITION, 5.0, 1.0, 10.0, 1.0, defaultActive = false, maxDailyValue = 50.0),
        HabitRule(HabitType.SLEEP, 8.0, 5.0, 10.0, 0.5, defaultActive = false, maxDailyValue = 24.0),
        HabitRule(HabitType.FASTING, 16.0, 12.0, 20.0, 1.0, defaultActive = false, maxDailyValue = 72.0),
        HabitRule(HabitType.BREATHING, 10.0, 5.0, 30.0, 5.0, defaultActive = false, maxDailyValue = 1_440.0),
    ).associateBy { it.habit }

    fun rule(habit: HabitType): HabitRule = all.getValue(habit)

    fun isGoalValid(habit: HabitType, goal: Double): Boolean {
        val rule = rule(habit)
        return goal.isFinite() && goal >= rule.minGoal - EPSILON && goal <= rule.maxGoal + EPSILON
    }

    /** Stored settings completed with the defaults, in a stable order */
    fun resolve(stored: Map<HabitType, HabitSetting>): List<HabitSetting> = HabitType.entries.map { habit ->
        stored[habit] ?: rule(habit).let { HabitSetting(habit, it.defaultActive, it.defaultGoal) }
    }

    /** Habits that count for the day: active, and available with the current offer */
    fun visible(settings: List<HabitSetting>, premium: Boolean): List<HabitSetting> =
        settings.filter { it.active && (premium || !it.habit.premium) }

    fun isValidated(values: Map<HabitType, Double>, visible: List<HabitSetting>): Boolean =
        visible.isNotEmpty() && visible.all { setting -> (values[setting.habit] ?: 0.0) >= setting.goal - EPSILON }
}
