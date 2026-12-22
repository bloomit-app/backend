package features.habits

import common.ConflictException
import common.NotFoundException
import common.PremiumRequiredException
import common.ValidationException
import database.tables.HabitType
import features.subscription.SubscriptionService

/** Reads and changes the habits of a user */

class HabitService(
    private val repository: HabitRepository,
    private val subscriptionService: SubscriptionService,
) {
    suspend fun settings(userId: Long): List<HabitSetting> = HabitRules.resolve(repository.findAll(userId))

    suspend fun visible(userId: Long, premium: Boolean): List<HabitSetting> = HabitRules.visible(settings(userId), premium)

    suspend fun list(userId: Long): List<HabitResponse> = settings(userId).map { it.toResponse() }

    suspend fun update(userId: Long, rawHabit: String, request: UpdateHabitRequest): HabitResponse {
        val habit = HabitType.fromApi(rawHabit)
            ?: throw NotFoundException("habit_not_found", "Unknown habit. Use one of: ${HabitType.entries.joinToString(", ") { it.name }}.")
        if (request.goal != null && !HabitRules.isGoalValid(habit, request.goal)) {
            val rule = HabitRules.rule(habit)
            throw ValidationException("goal", "out_of_range", "Goal must be between ${rule.minGoal} and ${rule.maxGoal}.")
        }

        val premium = subscriptionService.isPremium(userId)
        if (request.active == true && habit.premium && !premium) throw PremiumRequiredException("This habit needs Bloomit Premium.")

        val all = settings(userId)
        val current = all.first { it.habit == habit }
        val changed = current.copy(active = request.active ?: current.active, goal = request.goal ?: current.goal)

        val stillVisible = HabitRules.visible(all.map { if (it.habit == habit) changed else it }, premium)
        if (stillVisible.isEmpty()) throw ConflictException("last_active_habit", "Keep at least one active habit.")

        repository.save(userId, changed)
        return changed.toResponse()
    }
}
