package com.example.ironpath.domain.planner

import com.example.ironpath.testutil.goingLightOn
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanRulesAdjusterTest {
    private val catalog = DefaultExerciseCatalog()
    private val adjuster = PlanRulesAdjuster(catalog)
    private val monday = LocalDate.parse("2026-07-20")

    @Test
    fun `go light lowers sets and weight and says what changed`() {
        val context =
            context(
                goingLightOn(ExerciseCautionTag.KNEE),
                RecentExerciseLoad(ExerciseCatalogIds.GOBLET_SQUATS, 16.0),
                RecentExerciseLoad(ExerciseCatalogIds.HAMMER_CURLS, 10.0),
            )
        val draft =
            draft(
                listOf(
                    ExerciseDraft(ExerciseCatalogIds.GOBLET_SQUATS, 5, 10, 20.0),
                    ExerciseDraft(ExerciseCatalogIds.HAMMER_CURLS, 5, 10, 30.0),
                )
            )

        val adjusted = adjuster.adjust(draft, context)

        val (squat, curl) = adjusted.workouts.single().exercises
        assertEquals(3, squat.sets)
        assertEquals(16.0, squat.targetWeightKg, 0.0)
        assertEquals("Other areas keep the provider's numbers", 5, curl.sets)
        assertEquals(30.0, curl.targetWeightKg, 0.0)
        assertEquals(
            listOf(
                "Goblet Squats on Monday: 3 sets instead of 5 and 16 kg instead of 20 kg. " +
                    "You chose Go light for Knee."
            ),
            adjusted.adjustments,
        )
    }

    @Test
    fun `a light area stays inside its weekly cap and every exercise keeps a set`() {
        val shoulder =
            listOf(
                ExerciseCatalogIds.PUSH_UPS,
                ExerciseCatalogIds.WALL_SLIDES,
                ExerciseCatalogIds.BAND_PULL_APARTS,
            )
        val draft = draft(*Array(3) { shoulder.map { id -> ExerciseDraft(id, 3, 10, 0.0) } })

        val adjusted = adjuster.adjust(draft, context(goingLightOn(ExerciseCautionTag.SHOULDER)))

        val sets = adjusted.workouts.flatMap { it.exercises }.map { it.sets }
        assertEquals(12, sets.sum())
        assertTrue(sets.all { it in 1..2 })
    }

    @Test
    fun `an AI draft over a tiny weekly cap loses exercises but never a whole day`() {
        val rules = goingLightOn(ExerciseCautionTag.SHOULDER).withGoLightReduction(90)
        val context = context(rules)
        val ids =
            listOf(
                ExerciseCatalogIds.PUSH_UPS,
                ExerciseCatalogIds.WALL_SLIDES,
                ExerciseCatalogIds.BAND_PULL_APARTS,
            )

        val adjusted =
            adjuster.adjust(
                draft(
                    ids.map { ExerciseDraft(it, 3, 10, 0.0) },
                    listOf(ExerciseDraft(ids.first(), 3, 10, 0.0)),
                ),
                context,
            )

        assertEquals(listOf(1, 1), adjusted.workouts.map { it.exercises.size })
        assertEquals(2, adjusted.workouts.flatMap { it.exercises }.sumOf { it.sets })
        assertTrue(
            "Monday: left out Band Pull-aparts. Go light for Shoulder allows 2 sets a week." in
                adjusted.adjustments
        )
        assertEquals(adjusted, adjuster.adjust(adjusted, context))
    }

    @Test
    fun `without history the weight is a marked default whatever the provider proposed`() {
        val draft =
            draft(
                listOf(
                    ExerciseDraft(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 3, 5, 100.0),
                    ExerciseDraft(ExerciseCatalogIds.HAMMER_CURLS, 3, 5, 0.0),
                    ExerciseDraft(ExerciseCatalogIds.KETTLEBELL_SWINGS, 3, 5, Double.NaN),
                    ExerciseDraft(ExerciseCatalogIds.LEG_PRESS, 3, 5, 80.0),
                    ExerciseDraft(ExerciseCatalogIds.PUSH_UPS, 3, 5, 0.0),
                )
            )

        val exercises = adjuster.adjust(draft, context(PlanningRules())).workouts.single().exercises

        assertEquals(listOf(20.0, 5.0, 8.0, 10.0, 0.0), exercises.map { it.targetWeightKg })
        assertEquals(listOf(true, true, true, true, false), exercises.map { it.isDefaultWeight })
    }

    @Test
    fun `recorded weights are never replaced by a default`() {
        val adjusted =
            adjuster.adjust(
                draft(listOf(ExerciseDraft(ExerciseCatalogIds.DEADLIFT, 3, 5, 105.0))),
                context(
                    PlanningRules(),
                    RecentExerciseLoad(ExerciseCatalogIds.DEADLIFT, 100.0),
                ),
            )

        val deadlift = adjusted.workouts.single().exercises.single()
        assertEquals(105.0, deadlift.targetWeightKg, 0.0)
        assertFalse(deadlift.isDefaultWeight)
    }

    @Test
    fun `adjusting twice changes nothing more`() {
        val context = context(goingLightOn(ExerciseCautionTag.SHOULDER, ExerciseCautionTag.KNEE))
        val once =
            adjuster.adjust(
                draft(
                    listOf(
                        ExerciseDraft(ExerciseCatalogIds.PUSH_UPS, 6, 10, 0.0),
                        ExerciseDraft(ExerciseCatalogIds.GOBLET_SQUATS, 6, 10, 40.0),
                    )
                ),
                context,
            )

        assertEquals(once, adjuster.adjust(once, context))
    }

    @Test
    fun `unknown exercises and broken numbers are left for the validator`() {
        val broken =
            draft(
                listOf(
                    ExerciseDraft(ExerciseCatalogId("made-up"), -4, 10, 5.0),
                    ExerciseDraft(ExerciseCatalogIds.PUSH_UPS, -4, 10, 0.0),
                )
            )

        assertEquals(
            broken,
            adjuster.adjust(broken, context(goingLightOn(ExerciseCautionTag.SHOULDER))),
        )
    }

    private fun context(rules: PlanningRules, vararg loads: RecentExerciseLoad) =
        PlanValidationContext(
            expectedTargetWeekStart = monday,
            invokedEngineType = PlanningEngineType.ON_DEVICE_AI,
            selectedDays = setOf(1),
            experience = TrainingExperience.INTERMEDIATE,
            availableEquipment = Equipment.entries.toSet(),
            rules = rules,
            recentExerciseLoads = loads.toList(),
        )

    private fun draft(vararg days: List<ExerciseDraft>) =
        PlanDraft(
            targetWeekStart = monday,
            workouts =
                days.mapIndexed { index, exercises ->
                    WorkoutDraft(index * 2 + 1, monday.plusDays(index * 2L), "Day", exercises)
                },
            providerMetadata = PlanningProviderMetadata(PlanningEngineType.ON_DEVICE_AI, 1),
        )
}
