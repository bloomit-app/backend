package features.stats

import database.tables.HabitType
import features.days.DayRow
import features.habits.HabitSetting
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** Tests for averages, reached goals and the wellness score */

class StatsCalculatorTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val steps = HabitSetting(HabitType.STEPS, active = true, goal = 10_000.0)
    private val water = HabitSetting(HabitType.WATER, active = true, goal = 2.0)

    private fun row(daysAgo: Long, steps: Double?, water: Double?) = DayRow(
        day = today.minusDays(daysAgo),
        values = listOfNotNull(steps?.let { HabitType.STEPS to it }, water?.let { HabitType.WATER to it }).toMap(),
        validated = false,
    )

    @Test
    fun `averages and best day use only the days with data`() {
        val rows = listOf(row(0, 10_000.0, 1.0), row(1, 6_000.0, null), row(2, null, 2.0))
        val result = StatsCalculator.compute(rows, listOf(steps, water), today, windowDays = 7)

        val stepStats = result.habits.first { it.habit == HabitType.STEPS }
        assertEquals(8_000.0, stepStats.average)
        assertEquals(10_000.0, stepStats.best)
        assertEquals(1, stepStats.daysReached)
        assertEquals(2, stepStats.daysWithData)
        assertEquals(today.minusDays(6), result.from)
    }

    @Test
    fun `score caps each habit at its goal`() {
        // Steps 200 percent counts as 100, water 50 percent: (100 + 50) / 2
        val rows = listOf(row(0, 20_000.0, 1.0))
        assertEquals(75, StatsCalculator.score(rows, listOf(steps, water)))
    }

    @Test
    fun `previous window is used for the trend`() {
        val rows = listOf(row(0, 10_000.0, 2.0), row(8, 5_000.0, 1.0))
        val result = StatsCalculator.compute(rows, listOf(steps, water), today, windowDays = 7)
        assertEquals(100, result.wellnessScore)
        assertEquals(50, result.previousWellnessScore)
    }

    @Test
    fun `rows outside both windows are ignored`() {
        val rows = listOf(row(30, 10_000.0, 2.0))
        val result = StatsCalculator.compute(rows, listOf(steps, water), today, windowDays = 7)
        assertEquals(0, result.wellnessScore)
        assertEquals(0, result.previousWellnessScore)
    }

    @Test
    fun `no habit or no data gives a zero score`() {
        assertEquals(0, StatsCalculator.score(emptyList(), listOf(steps)))
        assertEquals(0, StatsCalculator.score(listOf(row(0, 1.0, 1.0)), emptyList()))
    }
}
