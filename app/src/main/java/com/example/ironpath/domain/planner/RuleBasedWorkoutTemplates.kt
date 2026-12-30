package com.example.ironpath.domain.planner

internal data class RuleBasedExerciseTemplate(
    val catalogId: ExerciseCatalogId,
    val sets: Int,
    val reps: Int,
)

internal data class RuleBasedWorkoutTemplate(
    val title: String,
    val exercises: List<RuleBasedExerciseTemplate>,
)

internal object RuleBasedWorkoutTemplates {
    val allExerciseIds: Set<ExerciseCatalogId> =
        listOf(strength, hypertrophy, generalFitness, returnToRoutine, maintenance)
            .flatten()
            .flatMap(RuleBasedWorkoutTemplate::exercises)
            .map(RuleBasedExerciseTemplate::catalogId)
            .toSet()

    fun poolForGoal(goal: PlanningGoal): List<RuleBasedWorkoutTemplate> =
        when (goal) {
            PlanningGoal.STRENGTH -> strength
            PlanningGoal.HYPERTROPHY -> hypertrophy
            PlanningGoal.GENERAL_FITNESS -> generalFitness
            PlanningGoal.RETURN_TO_ROUTINE -> returnToRoutine
            PlanningGoal.MAINTENANCE -> maintenance
        }
}

private fun exercise(
    catalogId: ExerciseCatalogId,
    sets: Int,
    reps: Int,
) = RuleBasedExerciseTemplate(catalogId, sets, reps)

private val strength =
    listOf(
        RuleBasedWorkoutTemplate(
            "Push A",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 5, 5),
                exercise(ExerciseCatalogIds.OVERHEAD_PRESS, 4, 6),
                exercise(ExerciseCatalogIds.TRICEP_DIPS, 3, 8),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Pull A",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_ROWS, 5, 5),
                exercise(ExerciseCatalogIds.WEIGHTED_PULL_UPS, 4, 6),
                exercise(ExerciseCatalogIds.BARBELL_CURLS, 3, 8),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Legs",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_SQUATS, 5, 5),
                exercise(ExerciseCatalogIds.ROMANIAN_DEADLIFT, 4, 6),
                exercise(ExerciseCatalogIds.CALF_RAISES, 3, 12),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Push B",
            listOf(
                exercise(ExerciseCatalogIds.INCLINE_DUMBBELL_PRESS, 4, 8),
                exercise(ExerciseCatalogIds.DUMBBELL_LATERAL_RAISES, 3, 12),
                exercise(ExerciseCatalogIds.TRICEP_ROPE_PUSHDOWNS, 3, 10),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Pull B",
            listOf(
                exercise(ExerciseCatalogIds.DEADLIFT, 3, 5),
                exercise(ExerciseCatalogIds.LAT_PULLDOWNS, 4, 8),
                exercise(ExerciseCatalogIds.FACE_PULLS, 3, 15),
            ),
        ),
    )

private val hypertrophy =
    listOf(
        RuleBasedWorkoutTemplate(
            "Chest/Tris",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 4, 10),
                exercise(ExerciseCatalogIds.DUMBBELL_INCLINE_FLYS, 3, 12),
                exercise(ExerciseCatalogIds.TRICEP_ROPE_PUSHDOWNS, 3, 12),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Back/Bis",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_ROWS, 4, 10),
                exercise(ExerciseCatalogIds.LAT_PULLDOWNS, 3, 12),
                exercise(ExerciseCatalogIds.BARBELL_CURLS, 3, 12),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Legs",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_SQUATS, 4, 10),
                exercise(ExerciseCatalogIds.LEG_PRESS, 3, 12),
                exercise(ExerciseCatalogIds.CALF_RAISES, 4, 15),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Shoulders/Arms",
            listOf(
                exercise(ExerciseCatalogIds.OVERHEAD_PRESS, 4, 10),
                exercise(ExerciseCatalogIds.DUMBBELL_LATERAL_RAISES, 3, 15),
                exercise(ExerciseCatalogIds.HAMMER_CURLS, 3, 12),
            ),
        ),
    )

private val generalFitness =
    listOf(
        RuleBasedWorkoutTemplate(
            "Balanced Upper",
            listOf(
                exercise(ExerciseCatalogIds.PUSH_UPS, 3, 20),
                exercise(ExerciseCatalogIds.DUMBBELL_ROWS, 3, 15),
                exercise(ExerciseCatalogIds.SHOULDER_PRESS, 3, 15),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Balanced Lower",
            listOf(
                exercise(ExerciseCatalogIds.BODYWEIGHT_SQUATS, 3, 25),
                exercise(ExerciseCatalogIds.WALKING_LUNGES, 3, 20),
                exercise(ExerciseCatalogIds.CALF_RAISES, 3, 20),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Balanced Full Body",
            listOf(
                exercise(ExerciseCatalogIds.KETTLEBELL_SWINGS, 3, 20),
                exercise(ExerciseCatalogIds.BURPEES, 3, 15),
                exercise(ExerciseCatalogIds.PLANK_HOLD, 3, 1),
            ),
        ),
    )

private val returnToRoutine =
    listOf(
        RuleBasedWorkoutTemplate(
            "Upper Mobility",
            listOf(
                exercise(ExerciseCatalogIds.BAND_PULL_APARTS, 3, 15),
                exercise(ExerciseCatalogIds.WALL_SLIDES, 3, 12),
                exercise(ExerciseCatalogIds.LIGHT_DUMBBELL_PRESS, 3, 12),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Lower Mobility",
            listOf(
                exercise(ExerciseCatalogIds.GOBLET_SQUATS, 3, 12),
                exercise(ExerciseCatalogIds.GLUTE_BRIDGES, 3, 15),
                exercise(ExerciseCatalogIds.CALF_RAISES, 3, 15),
            ),
        ),
    )

private val maintenance =
    listOf(
        RuleBasedWorkoutTemplate(
            "Maintain Upper",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_BENCH_PRESS, 2, 8),
                exercise(ExerciseCatalogIds.DUMBBELL_ROWS, 2, 10),
                exercise(ExerciseCatalogIds.DUMBBELL_LATERAL_RAISES, 2, 12),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Maintain Lower",
            listOf(
                exercise(ExerciseCatalogIds.BARBELL_SQUATS, 2, 8),
                exercise(ExerciseCatalogIds.ROMANIAN_DEADLIFT, 2, 8),
                exercise(ExerciseCatalogIds.CALF_RAISES, 2, 12),
            ),
        ),
        RuleBasedWorkoutTemplate(
            "Maintain Full Body",
            listOf(
                exercise(ExerciseCatalogIds.PUSH_UPS, 2, 12),
                exercise(ExerciseCatalogIds.GOBLET_SQUATS, 2, 10),
                exercise(ExerciseCatalogIds.PLANK_HOLD, 2, 1),
            ),
        ),
    )
