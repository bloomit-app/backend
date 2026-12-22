package features.stats

import database.tables.HabitType
import features.days.DayRow
import features.habits.HabitSetting
import java.time.LocalDate
import kotlin.math.roundToInt

/** Averages, best day, reached goals and wellness score over a window of days */

data class HabitStats(
    val habit: HabitType,
    val average: Double,
    val best: Double,
    val daysReached: Int,
    val daysWithData: Int,
)

data class StatsResult(
    val from: LocalDate,
    val to: LocalDate,
    val habits: List<HabitStats>,
    val wellnessScore: Int,
    val previousWellnessScore: Int,
)

object StatsCalculator {
    private const val EPSILON = 0.001

    /** [rows] must cover the window and the window before it, for the trend */
    fun compute(rows: List<DayRow>, visible: List<HabitSetting>, today: LocalDate, windowDays: Int): StatsResult {
        val from = today.minusDays(windowDays - 1L)
        val current = rows.filter { !it.day.isBefore(from) && !it.day.isAfter(today) }
        val previous = rows.filter { it.day.isBefore(from) && !it.day.isBefore(from.minusDays(windowDays.toLong())) }

        val habits = visible.map { setting ->
            val values = current.mapNotNull { it.values[setting.habit] }
            HabitStats(
                habit = setting.habit,
                average = if (values.isEmpty()) 0.0 else values.average(),
                best = values.maxOrNull() ?: 0.0,
                daysReached = values.count { it >= setting.goal - EPSILON },
                daysWithData = values.size,
            )
        }
        return StatsResult(from, today, habits, score(current, visible), score(previous, visible))
    }

    /** Mean of the completion of each visible habit, capped at 100 percent per habit */
    fun score(rows: List<DayRow>, visible: List<HabitSetting>): Int {
        if (rows.isEmpty() || visible.isEmpty()) return 0
        val average = rows.map { row ->
            visible.map { ((row.values[it.habit] ?: 0.0) / it.goal).coerceIn(0.0, 1.0) }.average()
        }.average()
        return (average * 100).roundToInt()
    }
}
