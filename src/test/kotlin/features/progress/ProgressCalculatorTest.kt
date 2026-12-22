package features.progress

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests for streak, growth, wilting and tree stages */

class ProgressCalculatorTest {
    private val today = LocalDate.of(2026, 12, 22)

    // Builds a history from a pattern, oldest first, the last character is today: V validated, x missed, . no record
    private fun history(pattern: String): Map<LocalDate, Boolean> {
        val start = today.minusDays(pattern.length - 1L)
        return pattern.mapIndexedNotNull { index, char ->
            val day = start.plusDays(index.toLong())
            when (char) {
                'V' -> day to true
                'x' -> day to false
                else -> null
            }
        }.toMap()
    }

    @Test
    fun `empty history is a seed`() {
        val progress = ProgressCalculator.compute(emptyMap(), today)
        assertEquals(TreeStage.SEED, progress.stage)
        assertEquals(0, progress.streakDays)
        assertEquals(TreeHealth.HEALTHY, progress.health)
    }

    @Test
    fun `validating today grows the tree at once`() {
        val progress = ProgressCalculator.compute(history("V"), today)
        assertEquals(1, progress.streakDays)
        assertEquals(1, progress.growthDays)
        assertEquals(TreeStage.SPROUT, progress.stage)
        assertTrue(progress.todayValidated)
    }

    @Test
    fun `an open today does not break the streak`() {
        val progress = ProgressCalculator.compute(history("VVVx"), today)
        assertEquals(3, progress.streakDays)
        assertEquals(TreeStage.SAPLING, progress.stage)
        assertFalse(progress.todayValidated)
    }

    @Test
    fun `the first day of the history is never a miss`() {
        val progress = ProgressCalculator.compute(history("xVV"), today)
        assertEquals(0, progress.missedDays)
        assertEquals(2, progress.growthDays)
    }

    @Test
    fun `one missed day wilts the tree but keeps its growth`() {
        val progress = ProgressCalculator.compute(history("VVVVx."), today)
        assertEquals(1, progress.missedDays)
        assertEquals(4, progress.growthDays)
        assertEquals(0, progress.streakDays)
        assertEquals(TreeHealth.WILTED, progress.health)
    }

    @Test
    fun `from the second missed day the tree loses growth`() {
        val progress = ProgressCalculator.compute(history("VVVVVVVxxx."), today)
        // 7 growth days, then -2 on the second and -2 on the third missed day
        assertEquals(3, progress.growthDays)
        assertEquals(3, progress.missedDays)
    }

    @Test
    fun `days without a record count as missed`() {
        val progress = ProgressCalculator.compute(history("VV...V"), today)
        // 2 growth days, lost on the 2nd and 3rd empty day, then 1 for today
        assertEquals(1, progress.streakDays)
        assertEquals(3, progress.missedDays)
        assertEquals(1, progress.growthDays)
        assertEquals(TreeHealth.HEALTHY, progress.health)
    }

    @Test
    fun `best streak is kept after a break`() {
        val progress = ProgressCalculator.compute(history("VVVVVxVV"), today)
        assertEquals(5, progress.bestStreak)
        assertEquals(2, progress.streakDays)
    }

    @Test
    fun `growth never goes below zero`() {
        val progress = ProgressCalculator.compute(history("Vxxxxxxx"), today)
        assertEquals(0, progress.growthDays)
        assertEquals(TreeStage.SEED, progress.stage)
    }

    @Test
    fun `stages follow the growth thresholds`() {
        assertEquals(TreeStage.SEED, TreeStage.forGrowth(0))
        assertEquals(TreeStage.SPROUT, TreeStage.forGrowth(2))
        assertEquals(TreeStage.SAPLING, TreeStage.forGrowth(3))
        assertEquals(TreeStage.YOUNG_TREE, TreeStage.forGrowth(13))
        assertEquals(TreeStage.TREE, TreeStage.forGrowth(14))
        assertEquals(TreeStage.BLOOMING, TreeStage.forGrowth(300))
    }

    @Test
    fun `response gives the days left to the next stage`() {
        val response = ProgressCalculator.compute(history("VVVV"), today).toResponse()
        assertEquals("SAPLING", response.stage)
        assertEquals("YOUNG_TREE", response.nextStage)
        assertEquals(3, response.daysToNextStage)
    }
}
