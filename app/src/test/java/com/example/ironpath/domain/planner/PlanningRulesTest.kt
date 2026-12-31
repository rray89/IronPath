package com.example.ironpath.domain.planner

import com.example.ironpath.testutil.avoiding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanningRulesTest {
    @Test
    fun `defaults restrict nothing and turn every suggestion on`() {
        val rules = PlanningRules()

        assertFalse(rules.hasLimits)
        assertEquals(AdviceKind.entries.size, rules.enabledAdviceCount)
        assertEquals(
            listOf(6, 120, 25, 1, 10),
            AdviceKind.entries.map { rules.activeLimit(it) },
        )
    }

    @Test
    fun `an area holds one rule and returning to normal leaves no trace`() {
        val light =
            avoiding(ExerciseCautionTag.KNEE).withArea(ExerciseCautionTag.KNEE, AreaRule.GO_LIGHT)

        assertEquals(emptySet<ExerciseCautionTag>(), light.avoidedAreas)
        assertEquals(setOf(ExerciseCautionTag.KNEE), light.lightAreas)
        assertEquals(PlanningRules(), light.withArea(ExerciseCautionTag.KNEE, AreaRule.NORMAL))
    }

    @Test
    fun `go light halves template sets upward and caps downward`() {
        val rules = PlanningRules()

        assertEquals(listOf(1, 1, 2, 2, 3, 3), (1..6).map(rules::lightTemplateSets))
        assertEquals(3, rules.lightSetsPerExercise)
        assertEquals(12, rules.lightWeeklySetsPerArea)
    }

    @Test
    fun `a stronger reduction never reaches zero sets`() {
        val rules =
            PlanningRules()
                .withGoLightReduction(100)
                .withAdvice(AdviceKind.SETS_PER_EXERCISE, AdviceSetting(1))

        assertEquals(90, rules.goLightReductionPercent)
        assertEquals(1, rules.lightSetsPerExercise)
        assertEquals(1, rules.lightTemplateSets(5))
    }

    @Test
    fun `suggestion numbers stay in range and a switched off one has no limit`() {
        val rules =
            PlanningRules()
                .withAdvice(AdviceKind.WEEKLY_SETS, AdviceSetting(limit = 999))
                .withAdvice(AdviceKind.MUSCLE_REST_DAYS, AdviceSetting(limit = 2, enabled = false))

        assertEquals(200, rules.activeLimit(AdviceKind.WEEKLY_SETS))
        assertNull(rules.activeLimit(AdviceKind.MUSCLE_REST_DAYS))
        assertEquals(2, rules.advice(AdviceKind.MUSCLE_REST_DAYS).limit)
        assertEquals(PlanningRules(), rules.withDefaultAdvice())
    }

    @Test
    fun `avoiding one exercise counts as a limit`() {
        val rules = PlanningRules().withAvoidedExercise(ExerciseCatalogIds.BURPEES, avoided = true)

        assertTrue(rules.hasLimits)
        assertFalse(
            rules.withAvoidedExercise(ExerciseCatalogIds.BURPEES, avoided = false).hasLimits
        )
    }
}
