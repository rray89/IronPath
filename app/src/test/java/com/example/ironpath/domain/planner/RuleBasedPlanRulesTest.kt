package com.example.ironpath.domain.planner

import com.example.ironpath.testutil.FakeTimeProvider
import com.example.ironpath.testutil.avoiding
import com.example.ironpath.testutil.goingLightOn
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the no-AI planner uses every field of the intake. */
class RuleBasedPlanRulesTest {
    private val catalog = DefaultExerciseCatalog()
    private val engine =
        RuleBasedPlanningEngine(
            RuleBasedPlanFactory(catalog),
            PlanValidator(catalog, FakeTimeProvider()),
        )
    private val strengthDay = PlanningIntake(PlanningGoal.STRENGTH, setOf(1))

    @Test
    fun `go light halves the template and names the area`() {
        val plan = plan(strengthDay.copy(rules = goingLightOn(ExerciseCautionTag.SHOULDER)))

        assertEquals(listOf(3, 2, 2), plan.exercises().map { it.sets })
        assertTrue(
            "Barbell Bench Press on Monday: 3 sets instead of 5. You chose Go light for Shoulder." in
                plan.adjustments
        )
    }

    @Test
    fun `a weekly cap below the number of light exercises leaves some out`() {
        val rules = goingLightOn(ExerciseCautionTag.SHOULDER).withGoLightReduction(90)
        fun shoulderSets(plan: PlanDraft) =
            plan
                .exercises()
                .filter { ExerciseCautionTag.SHOULDER in catalog.require(it.catalogId).cautionTags }
                .sumOf { it.sets }

        val oneDay = plan(PlanningIntake(PlanningGoal.RETURN_TO_ROUTINE, setOf(1), rules = rules))
        val fullWeek =
            plan(PlanningIntake(PlanningGoal.RETURN_TO_ROUTINE, (1..6).toSet(), rules = rules))

        assertEquals(2, shoulderSets(oneDay))
        assertTrue(oneDay.adjustments.any { "Go light for Shoulder allows 2 sets a week" in it })
        assertEquals(6, fullWeek.workouts.size)
        assertTrue(fullWeek.workouts.all { it.exercises.isNotEmpty() })
        assertTrue(shoulderSets(fullWeek) <= 2)
    }

    @Test
    fun `a day whose area is avoided is filled with what is still allowed`() {
        val plan =
            plan(
                PlanningIntake(
                    goal = PlanningGoal.RETURN_TO_ROUTINE,
                    selectedDays = setOf(1, 3),
                    rules = avoiding(ExerciseCautionTag.SHOULDER),
                )
            )

        assertEquals("Full Body", plan.workouts.first().title)
        assertTrue(plan.workouts.first().exercises.isNotEmpty())
        assertTrue(
            plan.exercises().none {
                ExerciseCautionTag.SHOULDER in catalog.require(it.catalogId).cautionTags
            }
        )
        assertTrue(plan.adjustments.any { it.startsWith("Monday: nothing in Upper Mobility fits") })
    }

    @Test
    fun `a single avoided exercise is swapped`() {
        val plan =
            plan(
                strengthDay.copy(
                    rules =
                        PlanningRules()
                            .withAvoidedExercise(
                                ExerciseCatalogIds.BARBELL_BENCH_PRESS,
                                avoided = true,
                            )
                )
            )

        assertFalse(plan.exercises().any { it.catalogId == ExerciseCatalogIds.BARBELL_BENCH_PRESS })
        assertEquals(3, plan.exercises().size)
    }

    @Test
    fun `dislikes and preferences choose exercises for the same muscle`() {
        val disliked = plan(strengthDay.copy(exerciseDislikes = "tricep dips"))
        val preferred = plan(strengthDay.copy(exercisePreferences = "push-ups"))

        assertTrue(
            "Monday: Tricep Rope Pushdowns instead of Tricep Dips because of your exercise " +
                "dislikes." in disliked.adjustments
        )
        assertTrue(
            "Monday: Push-ups instead of Barbell Bench Press because of your exercise " +
                "preferences." in preferred.adjustments
        )
        assertTrue(disliked.unusedNotes.isEmpty() && preferred.unusedNotes.isEmpty())
    }

    @Test
    fun `a disliked exercise stays when nothing else is available`() {
        val plan =
            plan(
                PlanningIntake(
                    goal = PlanningGoal.GENERAL_FITNESS,
                    selectedDays = setOf(1),
                    availableEquipment = setOf(Equipment.BODYWEIGHT),
                    exerciseDislikes = "push-ups",
                )
            )

        assertTrue(plan.exercises().any { it.catalogId == ExerciseCatalogIds.PUSH_UPS })
    }

    @Test
    fun `notes it cannot read are reported as not used`() {
        val plan =
            plan(
                strengthDay.copy(
                    injuryNotes = "Knee hurt last year, fine now",
                    exercisePreferences = "short sessions",
                    exerciseDislikes = "burpees",
                )
            )

        assertEquals(
            setOf(TrainingNoteField.INJURY_NOTES, TrainingNoteField.EXERCISE_PREFERENCES),
            plan.unusedNotes,
        )
    }

    @Test
    fun `the user's lower suggestions shape the template`() {
        val rules =
            PlanningRules()
                .withAdvice(AdviceKind.SETS_PER_EXERCISE, AdviceSetting(3))
                .withAdvice(AdviceKind.WEEKLY_SETS, AdviceSetting(20))
                .withAdvice(AdviceKind.MUSCLE_WEEKLY_SETS, AdviceSetting(5))

        val plan = plan(PlanningIntake(PlanningGoal.STRENGTH, setOf(1, 2, 3, 4, 5), rules = rules))

        assertTrue(plan.exercises().all { it.sets in 1..3 })
        assertEquals(20, plan.exercises().sumOf { it.sets })
        assertTrue(
            plan
                .exercises()
                .groupBy { catalog.require(it.catalogId).primaryMuscleGroup }
                .values
                .all { group -> group.sumOf(ExerciseDraft::sets) <= 5 }
        )
    }

    @Test
    fun `an impossible rest suggestion still gives a full week`() {
        val rules =
            PlanningRules().withAdvice(AdviceKind.MUSCLE_REST_DAYS, AdviceSetting(limit = 3))
        val off =
            PlanningRules()
                .withAdvice(AdviceKind.MUSCLE_REST_DAYS, AdviceSetting(1, enabled = false))

        listOf(rules, off).forEach {
            val intake = PlanningIntake(PlanningGoal.RETURN_TO_ROUTINE, (1..6).toSet(), rules = it)
            assertEquals(6, plan(intake).workouts.size)
        }
    }

    @Test
    fun `avoiding every area still leaves a plan and avoiding everything explains itself`() {
        assertTrue(
            plan(strengthDay.copy(rules = avoiding(*ExerciseCautionTag.entries.toTypedArray())))
                .exercises()
                .isNotEmpty()
        )

        val nothing =
            catalog.entries.fold(PlanningRules()) { rules, entry ->
                rules.withAvoidedExercise(entry.id, avoided = true)
            }
        val result = generate(strengthDay.copy(rules = nothing)) as PlanningResult.Failure
        assertTrue(
            (result.reason as PlanningFailure.InvalidRequest)
                .violations
                .single()
                .startsWith("No exercise fits your rules")
        )
    }

    private fun plan(intake: PlanningIntake) = (generate(intake) as PlanningResult.Success).draft

    private fun generate(intake: PlanningIntake) = runBlocking {
        engine.generate(PlanningRequest(LocalDate.parse("2026-07-20"), intake))
    }

    private fun PlanDraft.exercises() = workouts.flatMap(WorkoutDraft::exercises)
}
