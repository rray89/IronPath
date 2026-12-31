package com.example.ironpath.domain.planner

import com.example.ironpath.data.local.entity.PlannedExercise
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.domain.time.TimeProvider
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class GeneratedPlan(
    val plan: WeeklyPlan,
    val workouts: List<PlannedWorkout>,
    val exercises: List<PlannedExercise>,
    /** What the review needs beyond the saved entities. It is never stored. */
    val reviewInfo: PlanReviewInfo? = null,
)

data class PlanReviewInfo(
    val context: PlanValidationContext,
    val adjustments: List<String> = emptyList(),
    val unusedNotes: Set<TrainingNoteField> = emptySet(),
    /** Planned exercise IDs whose weight is the app's default, not based on history. */
    val defaultWeightExerciseIds: Set<String> = emptySet(),
)

sealed interface PlanGenerationResult {
    data class Success(val plan: GeneratedPlan) : PlanGenerationResult

    data class Failure(val message: String) : PlanGenerationResult
}

/**
 * The setup screen's rule-based button. It asks the same coordinator as the AI flow, so both get
 * the same rules, history and checks, and only the review screen differs.
 */
@Singleton
class PlanGenerator
@Inject
internal constructor(
    private val timeProvider: TimeProvider,
    private val planningCoordinator: AiPlanningCoordinator,
    private val historyProvider: PlanningHistoryProvider,
    private val entityMapper: PlanEntityMapper,
) {
    suspend fun generate(
        intake: PlanningIntake,
        targetWeekStart: LocalDate = nextPlanningWeekStart(timeProvider.today()),
    ): PlanGenerationResult {
        val request =
            PlanningRequest(
                targetWeekStart = targetWeekStart,
                intake =
                    intake.copy(recentTraining = historyProvider.loadRecent(timeProvider.today())),
            )
        return when (val outcome = planningCoordinator.generateRuleBased(request)) {
            is AiPlanningOutcome.Validated ->
                PlanGenerationResult.Success(entityMapper.map(outcome.draft))
            is AiPlanningOutcome.Invalid -> failure(outcome.violations.map(PlanViolation::message))
            is AiPlanningOutcome.Failure ->
                failure((outcome.reason as? PlanningFailure.InvalidRequest)?.violations.orEmpty())
        }
    }

    private fun failure(messages: List<String>) =
        PlanGenerationResult.Failure(messages.firstOrNull() ?: "Could not build a plan. Try again.")
}
