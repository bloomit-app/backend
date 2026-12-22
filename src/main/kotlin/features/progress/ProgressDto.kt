package features.progress

import kotlinx.serialization.Serializable

/** Response model for the tree progress */

@Serializable
data class ProgressResponse(
    val streakDays: Int,
    val bestStreak: Int,
    val growthDays: Int,
    val missedDays: Int,
    val todayValidated: Boolean,
    val stage: String,
    val health: String,
    val nextStage: String? = null,
    val daysToNextStage: Int? = null,
)

fun Progress.toResponse(): ProgressResponse {
    val next = stage.next
    return ProgressResponse(
        streakDays = streakDays,
        bestStreak = bestStreak,
        growthDays = growthDays,
        missedDays = missedDays,
        todayValidated = todayValidated,
        stage = stage.name,
        health = health.name,
        nextStage = next?.name,
        daysToNextStage = next?.let { it.minGrowthDays - growthDays },
    )
}
