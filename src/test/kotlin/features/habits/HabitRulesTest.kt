package features.habits

import database.tables.HabitType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests for habit defaults, goal ranges and day validation */

class HabitRulesTest {
    private val steps = HabitSetting(HabitType.STEPS, active = true, goal = 8_000.0)
    private val water = HabitSetting(HabitType.WATER, active = true, goal = 1.5)
    private val sleep = HabitSetting(HabitType.SLEEP, active = true, goal = 8.0)

    @Test
    fun `every habit has a rule and free habits are active by default`() {
        val defaults = HabitRules.resolve(emptyMap())
        assertEquals(HabitType.entries.toList(), defaults.map { it.habit })
        assertEquals(setOf(HabitType.STEPS, HabitType.WATER), defaults.filter { it.active }.map { it.habit }.toSet())
    }

    @Test
    fun `stored settings replace the defaults`() {
        val resolved = HabitRules.resolve(mapOf(HabitType.STEPS to steps))
        assertEquals(8_000.0, resolved.first { it.habit == HabitType.STEPS }.goal)
    }

    @Test
    fun `goal must stay in the range of the habit`() {
        assertTrue(HabitRules.isGoalValid(HabitType.STEPS, 2_000.0))
        assertTrue(HabitRules.isGoalValid(HabitType.STEPS, 30_000.0))
        assertFalse(HabitRules.isGoalValid(HabitType.STEPS, 1_999.0))
        assertFalse(HabitRules.isGoalValid(HabitType.WATER, 4.5))
        assertFalse(HabitRules.isGoalValid(HabitType.WATER, Double.NaN))
    }

    @Test
    fun `premium habits are hidden for free users`() {
        val all = listOf(steps, water, sleep)
        assertEquals(listOf(steps, water), HabitRules.visible(all, premium = false))
        assertEquals(all, HabitRules.visible(all, premium = true))
    }

    @Test
    fun `a day is validated when every visible goal is reached`() {
        val visible = listOf(steps, water)
        assertTrue(HabitRules.isValidated(mapOf(HabitType.STEPS to 8_000.0, HabitType.WATER to 1.5), visible))
        assertFalse(HabitRules.isValidated(mapOf(HabitType.STEPS to 9_000.0), visible))
        assertFalse(HabitRules.isValidated(mapOf(HabitType.STEPS to 7_999.0, HabitType.WATER to 2.0), visible))
    }

    @Test
    fun `no visible habit never validates a day`() {
        assertFalse(HabitRules.isValidated(mapOf(HabitType.STEPS to 50_000.0), emptyList()))
    }
}
