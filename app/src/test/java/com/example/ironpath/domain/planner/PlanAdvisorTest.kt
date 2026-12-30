package com.example.ironpath.domain.planner

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanAdvisorTest {
    private val advisor = PlanAdvisor(DefaultExerciseCatalog())
    private val monday = LocalDate.parse("2026-07-20")

    @Test
    fun `a plan at every suggested number has nothing to report`() {
        val notices =
            advise(
                PlanningRules(),
                1 to listOf(exercise(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 6, 110.0)),
                3 to listOf(exercise(ExerciseCatalogIds.BARBELL_CURLS, 6, 12.5)),
            )

        assertEquals(emptyList<PlanNotice>(), notices)
    }

    @Test
    fun `weight increase allows ten percent or two and a half kilos`() {
        val notices =
            advise(
                PlanningRules(),
                1 to
                    listOf(
                        exercise(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 3, 110.5),
                        exercise(ExerciseCatalogIds.BARBELL_CURLS, 3, 13.0),
                    ),
            )

        assertEquals(
            listOf(PlanNoticeCode.LOAD_INCREASE, PlanNoticeCode.LOAD_INCREASE),
            notices.map(PlanNotice::code),
        )
        assertEquals(
            "Barbell Bench Press goes from 100 kg to 110.5 kg. Your suggestion is up to 10% or " +
                "2.5 kg more, whichever is larger.",
            notices.first().message,
        )
    }

    @Test
    fun `changing the rest suggestion changes what is reported`() {
        val days =
            arrayOf(
                1 to listOf(exercise(ExerciseCatalogIds.PUSH_UPS)),
                2 to listOf(exercise(ExerciseCatalogIds.PLANK_HOLD)),
                3 to listOf(exercise(ExerciseCatalogIds.PUSH_UPS)),
                4 to listOf(exercise(ExerciseCatalogIds.PLANK_HOLD)),
            )
        val twoDays =
            PlanningRules().withAdvice(AdviceKind.MUSCLE_REST_DAYS, AdviceSetting(limit = 2))

        assertTrue(advise(PlanningRules(), *days).isEmpty())
        assertEquals(
            listOf("Chest is trained on Monday and Wednesday. Your suggestion is 2 days between."),
            advise(twoDays, *days).map(PlanNotice::message),
        )
    }

    @Test
    fun `switched off suggestions stay silent`() {
        val off =
            AdviceKind.entries.fold(PlanningRules()) { rules, kind ->
                rules.withAdvice(kind, AdviceSetting(kind.defaultLimit, enabled = false))
            }

        assertTrue(
            advise(
                    off,
                    1 to listOf(exercise(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 20, 300.0)),
                    2 to listOf(exercise(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 20, 300.0)),
                )
                .isEmpty()
        )
    }

    @Test
    fun `an exercise named in the dislikes is pointed out`() {
        val notices =
            advisor.advise(
                draft(1 to listOf(exercise(ExerciseCatalogIds.BURPEES))),
                context(PlanningRules()).copy(exerciseDislikes = "I hate burpees"),
            )

        assertEquals(listOf(PlanNoticeCode.DISLIKED_EXERCISE), notices.map(PlanNotice::code))
        assertEquals(1, notices.single().workoutDay)
    }

    @Test
    fun `notes a provider could not use are named`() {
        val draft =
            draft(1 to listOf(exercise(ExerciseCatalogIds.PUSH_UPS)))
                .copy(
                    unusedNotes =
                        setOf(
                            TrainingNoteField.EXERCISE_PREFERENCES,
                            TrainingNoteField.INJURY_NOTES,
                        )
                )
        val remote =
            draft.copy(
                providerMetadata = PlanningProviderMetadata(PlanningEngineType.DEBUG_REMOTE_AI, 1)
            )

        assertTrue(
            "Injury notes, Exercise preferences" in
                advisor.advise(draft, context(PlanningRules())).single().message
        )
        assertTrue(
            "Not sent to the AI" in
                advisor.advise(remote, context(PlanningRules())).single().message
        )
    }

    private fun advise(rules: PlanningRules, vararg days: Pair<Int, List<ExerciseDraft>>) =
        advisor.advise(draft(*days), context(rules))

    private fun context(rules: PlanningRules) =
        PlanValidationContext(
            expectedTargetWeekStart = monday,
            invokedEngineType = PlanningEngineType.RULE_BASED,
            selectedDays = setOf(1),
            experience = TrainingExperience.INTERMEDIATE,
            availableEquipment = Equipment.entries.toSet(),
            rules = rules,
            recentExerciseLoads =
                listOf(
                    RecentExerciseLoad(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 100.0),
                    RecentExerciseLoad(ExerciseCatalogIds.BARBELL_CURLS, 10.0),
                ),
        )

    private fun draft(vararg days: Pair<Int, List<ExerciseDraft>>) =
        PlanDraft(
            targetWeekStart = monday,
            workouts =
                days.map { (day, exercises) ->
                    WorkoutDraft(day, monday.plusDays(day - 1L), "Day $day", exercises)
                },
            providerMetadata = PlanningProviderMetadata(PlanningEngineType.RULE_BASED, 1),
        )

    private fun exercise(id: ExerciseCatalogId, sets: Int = 3, weightKg: Double = 0.0) =
        ExerciseDraft(id, sets, 10, weightKg)
}
