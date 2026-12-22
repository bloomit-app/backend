package features.stats

import kotlinx.serialization.Serializable

/** Response models for statistics */

@Serializable
data class HabitStatsResponse(
    val habit: String,
    val average: Double,
    val best: Double,
    val daysReached: Int,
    val daysWithData: Int,
)

@Serializable
data class StatsResponse(
    val from: String,
    val to: String,
    val habits: List<HabitStatsResponse>,
    val wellnessScore: Int,
    val previousWellnessScore: Int,
)

fun StatsResult.toResponse() = StatsResponse(
    from = from.toString(),
    to = to.toString(),
    habits = habits.map { HabitStatsResponse(it.habit.name, it.average, it.best, it.daysReached, it.daysWithData) },
    wellnessScore = wellnessScore,
    previousWellnessScore = previousWellnessScore,
)
