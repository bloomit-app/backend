package features.progress

import java.time.LocalDate

/** Tree rules: streak, growth and wilting computed from the validated days (same rules as the app) */

enum class TreeStage(val minGrowthDays: Int) {
    SEED(0),
    SPROUT(1),
    SAPLING(3),
    YOUNG_TREE(7),
    TREE(14),
    BLOOMING(30);

    val next: TreeStage? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun forGrowth(days: Int): TreeStage = entries.last { days >= it.minGrowthDays }
    }
}

enum class TreeHealth { HEALTHY, WILTED }

data class Progress(
    val streakDays: Int,
    val bestStreak: Int,
    val growthDays: Int,
    val missedDays: Int,
    val todayValidated: Boolean,
) {
    val stage: TreeStage get() = TreeStage.forGrowth(growthDays)
    val health: TreeHealth get() = if (missedDays > 0 && !todayValidated) TreeHealth.WILTED else TreeHealth.HEALTHY
}

object ProgressCalculator {
    const val GROWTH_PENALTY = 2
    const val MAX_DAYS = 1_000L

    // Days without a record count as missed, except the first one; today counts once validated
    fun compute(validatedByDay: Map<LocalDate, Boolean>, today: LocalDate): Progress {
        val first = validatedByDay.keys.filter { !it.isAfter(today) }.minOrNull()
            ?: return Progress(0, 0, 0, 0, todayValidated = false)
        val start = maxOf(first, today.minusDays(MAX_DAYS))

        var streak = 0
        var best = 0
        var growth = 0
        var missed = 0
        var day = start
        while (day.isBefore(today)) {
            val validated = validatedByDay[day] == true
            when {
                validated -> {
                    streak++
                    growth++
                    missed = 0
                }
                day == start -> Unit
                else -> {
                    streak = 0
                    missed++
                    if (missed >= 2) growth = (growth - GROWTH_PENALTY).coerceAtLeast(0)
                }
            }
            best = maxOf(best, streak)
            day = day.plusDays(1)
        }

        val todayValidated = validatedByDay[today] == true
        val bonus = if (todayValidated) 1 else 0
        return Progress(
            streakDays = streak + bonus,
            bestStreak = maxOf(best, streak + bonus),
            growthDays = growth + bonus,
            missedDays = missed,
            todayValidated = todayValidated,
        )
    }
}
