package com.example.ironpath.domain.planner

import com.example.ironpath.data.local.entity.PlannedExercise
import java.time.LocalDate
import javax.inject.Inject

data class RulePlanCheck(
    /** Reasons the plan cannot be accepted yet: it contains something the user avoids. */
    val blockers: List<String> = emptyList(),
    val notices: List<PlanNotice> = emptyList(),
)

/**
 * Re-checks the free-text rule review after every edit. A typed name that is not in the catalog has
 * no movement tags, so the app can only say that it could not check it.
 */
class RulePlanChecker
@Inject
constructor(
    private val exerciseCatalog: ExerciseCatalog,
    private val planAdvisor: PlanAdvisor,
) {
    internal constructor(
        exerciseCatalog: ExerciseCatalog
    ) : this(exerciseCatalog, PlanAdvisor(exerciseCatalog))

    fun check(plan: GeneratedPlan): RulePlanCheck {
        val info = plan.reviewInfo ?: return RulePlanCheck()
        val rules = info.context.rules
        val entries = plan.exercises.associateWith { exerciseCatalog.findByNormalizedName(it.name) }
        val avoided = entries.values.filterNotNull().distinct().filter { it.isAvoided(rules) }
        val unchecked =
            entries.filterValues { it == null }.keys.map(PlannedExercise::name).distinct()
        return RulePlanCheck(
            blockers =
                avoided.map {
                    "You chose to avoid ${it.displayName}. Remove it, or change Your Rules in setup."
                },
            notices =
                planAdvisor.advise(plan.toDraft(entries, info), info.context) +
                    unchecked
                        .takeIf { rules.hasLimits }
                        .orEmpty()
                        .map { name ->
                            PlanNotice(
                                PlanNoticeCode.UNCHECKED_EXERCISE,
                                "$name is not in the exercise catalog, so it can't be checked " +
                                    "against your rules.",
                            )
                        },
        )
    }

    private fun GeneratedPlan.toDraft(
        entries: Map<PlannedExercise, ExerciseCatalogEntry?>,
        info: PlanReviewInfo,
    ) =
        PlanDraft(
            targetWeekStart = LocalDate.parse(plan.startDate),
            workouts =
                workouts.map { workout ->
                    WorkoutDraft(
                        dayOfWeek = workout.dayOfWeek,
                        scheduledDate = LocalDate.parse(workout.scheduledDate),
                        title = workout.title,
                        exercises =
                            exercises
                                .filter { it.plannedWorkoutId == workout.id }
                                .sortedBy(PlannedExercise::orderIndex)
                                .map { exercise ->
                                    ExerciseDraft(
                                        catalogId =
                                            entries[exercise]?.id
                                                ?: ExerciseCatalogId(exercise.name),
                                        sets = exercise.sets,
                                        reps = exercise.reps,
                                        targetWeightKg = exercise.weightKg,
                                    )
                                },
                    )
                },
            providerMetadata = PlanningProviderMetadata(PlanningEngineType.RULE_BASED, 0),
            unusedNotes = info.unusedNotes,
        )
}
