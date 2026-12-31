package com.example.ironpath.domain.planner

import com.example.ironpath.testutil.FakeIdProvider
import com.example.ironpath.testutil.FakeTimeProvider
import com.example.ironpath.testutil.avoiding
import com.example.ironpath.testutil.goingLightOn
import com.example.ironpath.testutil.rulePlanGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RulePlanCheckerTest {
    private val checker = RulePlanChecker(DefaultExerciseCatalog())
    private val editor = RulePlanReviewEditor(FakeIdProvider())

    @Test
    fun `typing an avoided exercise blocks the plan until it is removed`() {
        val plan = plan(avoiding(ExerciseCautionTag.KNEE))
        val edited =
            editor.addExercise(
                plan,
                plan.workouts.single().id,
                RuleExerciseForm(" barbell  squats ", "3", "5", "20"),
            )

        assertTrue(checker.check(plan).blockers.isEmpty())
        assertEquals(
            listOf("You chose to avoid Barbell Squats. Remove it, or change Your Rules in setup."),
            checker.check(edited).blockers,
        )
        val removed = editor.removeExercise(edited, edited.exercises.last().id)!!.after
        assertTrue(checker.check(removed).blockers.isEmpty())
    }

    @Test
    fun `an unknown name is reported as unchecked only when there is something to check`() {
        fun notices(rules: PlanningRules): List<PlanNoticeCode> {
            val plan = plan(rules)
            val edited =
                editor.addExercise(
                    plan,
                    plan.workouts.single().id,
                    RuleExerciseForm("Zercher Squat", "3", "5", "20"),
                )
            return checker.check(edited).notices.map(PlanNotice::code)
        }

        assertEquals(emptyList<PlanNoticeCode>(), notices(PlanningRules()))
        assertEquals(
            listOf(PlanNoticeCode.UNCHECKED_EXERCISE),
            notices(goingLightOn(ExerciseCautionTag.KNEE)),
        )
    }

    @Test
    fun `a manual edit above go light warns without changing the numbers`() {
        val plan = plan(goingLightOn(ExerciseCautionTag.SHOULDER))
        val bench = plan.exercises.first()
        val edited =
            editor.editExercise(plan, bench.id, RuleExerciseForm(bench.name, "8", "5", "20"))

        val check = checker.check(edited)

        assertEquals(8, edited.exercises.first().sets)
        assertTrue(check.blockers.isEmpty())
        assertTrue(check.notices.any { it.code == PlanNoticeCode.OVER_GO_LIGHT })
    }

    @Test
    fun `the default weight tag goes away only when the weight or exercise changes`() {
        val plan = plan(PlanningRules())
        val bench = plan.exercises.first()
        fun tagged(form: RuleExerciseForm) =
            bench.id in
                editor.editExercise(plan, bench.id, form).reviewInfo!!.defaultWeightExerciseIds

        assertTrue(tagged(RuleExerciseForm(bench.name, "4", "8", "20")))
        assertTrue(!tagged(RuleExerciseForm(bench.name, "5", "5", "40")))
        assertTrue(!tagged(RuleExerciseForm("Push-ups", "5", "5", "20")))
    }

    private fun plan(rules: PlanningRules): GeneratedPlan = runBlocking {
        val result =
            rulePlanGenerator(FakeTimeProvider())
                .generate(PlanningIntake(PlanningGoal.STRENGTH, setOf(1), rules = rules))
        (result as PlanGenerationResult.Success).plan
    }
}
