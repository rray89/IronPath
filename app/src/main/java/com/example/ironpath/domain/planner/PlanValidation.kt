package com.example.ironpath.domain.planner

import com.example.ironpath.domain.time.TimeProvider
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

enum class TrainingExperience {
    BEGINNER,
    INTERMEDIATE,
    ADVANCED,
}

data class RecentExerciseLoad(
    val catalogId: ExerciseCatalogId,
    val maxWeightKg: Double,
)

data class PlanValidationContext(
    val expectedTargetWeekStart: LocalDate,
    val invokedEngineType: PlanningEngineType,
    val selectedDays: Set<Int>,
    val experience: TrainingExperience,
    val availableEquipment: Set<Equipment>,
    val rules: PlanningRules = PlanningRules(),
    val recentExerciseLoads: List<RecentExerciseLoad> = emptyList(),
    val exerciseDislikes: String = "",
)

internal fun PlanningRequest.validationContext(engineType: PlanningEngineType) =
    PlanValidationContext(
        expectedTargetWeekStart = targetWeekStart,
        invokedEngineType = engineType,
        selectedDays = selectedDays,
        experience = intake.experience,
        availableEquipment = intake.availableEquipment,
        rules = intake.rules,
        recentExerciseLoads = intake.recentTraining.exerciseLoads,
        exerciseDislikes = intake.exerciseDislikes,
    )

/**
 * What a plan can hold at all. These catch broken numbers; how much training is sensible is the
 * user's choice and lives in [PlanningRules].
 */
object PlanValidationLimits {
    const val MIN_TRAINING_DAYS = 1
    const val MAX_TRAINING_DAYS = 6
    const val MIN_EXERCISES_PER_DAY = 1
    const val MAX_EXERCISES_PER_DAY = 8
    const val MIN_SETS_PER_EXERCISE = 1
    const val MAX_SETS_PER_EXERCISE = 20
    const val MIN_REPS_PER_SET = 1
    const val MAX_REPS_PER_SET = 30
    const val MIN_WEIGHT_KG = 0.0
    const val MAX_WEIGHT_KG = 300.0
}

object PlanDraftTextLimits {
    const val MAX_RATIONALE_LENGTH = 300
    const val MAX_WARNING_LENGTH = 180
    const val MAX_WARNING_COUNT = 5
}

enum class PlanViolationCode {
    TARGET_WEEK_NOT_MONDAY,
    TARGET_WEEK_MISMATCH,
    INVALID_REQUESTED_DAYS,
    WORKOUT_COUNT_OUT_OF_RANGE,
    WORKOUT_COUNT_MISMATCH,
    SELECTED_DAYS_MISMATCH,
    DUPLICATE_WORKOUT_DAY,
    DAY_OUT_OF_RANGE,
    DATE_OUTSIDE_TARGET_WEEK,
    DATE_DAY_MISMATCH,
    WORKOUT_IN_PAST,
    BLANK_WORKOUT_TITLE,
    EXERCISE_COUNT_OUT_OF_RANGE,
    DUPLICATE_EXERCISE,
    UNKNOWN_EXERCISE,
    INVALID_SET_COUNT,
    INVALID_REP_COUNT,
    INVALID_WEIGHT,
    MISSING_TARGET_LOAD,
    MISSING_EQUIPMENT,
    AI_EXERCISE_NOT_ALLOWED,
    BEGINNER_EXERCISE_NOT_ALLOWED,
    AVOIDED_BY_USER,
    INVALID_PROVIDER_METADATA,
}

data class PlanViolation(
    val code: PlanViolationCode,
    val message: String,
    val workoutDay: Int? = null,
    val exerciseCatalogId: ExerciseCatalogId? = null,
)

sealed interface PlanValidationResult {
    data class Valid(val validatedPlan: ValidatedPlanDraft) : PlanValidationResult

    data class Invalid(
        val violations: List<PlanViolation>,
        val notices: List<PlanNotice> = emptyList(),
    ) : PlanValidationResult
}

class ValidatedPlanDraft
private constructor(
    val draft: PlanDraft,
    val context: PlanValidationContext,
    val validatedAt: Instant,
    val notices: List<PlanNotice>,
) {
    internal companion object {
        fun create(
            draft: PlanDraft,
            context: PlanValidationContext,
            validatedAt: Instant,
            notices: List<PlanNotice> = emptyList(),
        ) = ValidatedPlanDraft(draft, context, validatedAt, notices)
    }
}

/**
 * The only way to a [ValidatedPlanDraft]. It blocks plans that are broken or contain something the
 * user avoids; everything that is a matter of judgement comes back as a [PlanNotice].
 */
@Singleton
class PlanValidator
@Inject
constructor(
    private val exerciseCatalog: ExerciseCatalog,
    private val timeProvider: TimeProvider,
    private val exerciseEligibilityPolicy: ExerciseEligibilityPolicy,
    private val rulesAdjuster: PlanRulesAdjuster,
    private val planAdvisor: PlanAdvisor,
) {
    internal constructor(
        exerciseCatalog: ExerciseCatalog,
        timeProvider: TimeProvider,
    ) : this(
        exerciseCatalog,
        timeProvider,
        ExerciseEligibilityPolicy(exerciseCatalog),
        PlanRulesAdjuster(exerciseCatalog),
        PlanAdvisor(exerciseCatalog),
    )

    /** For provider output: applies the user's rules to the numbers, then validates. */
    fun adjustAndValidate(
        draft: PlanDraft,
        context: PlanValidationContext,
    ): PlanValidationResult = validate(rulesAdjuster.adjust(draft, context), context)

    /** For the user's own edits: validates the numbers exactly as they are. */
    fun validate(
        draft: PlanDraft,
        context: PlanValidationContext,
    ): PlanValidationResult {
        val draftSnapshot = draft.validationSnapshot()
        val contextSnapshot = context.validationSnapshot()
        val violations = mutableListOf<PlanViolation>()

        validatePlanShape(draftSnapshot, contextSnapshot, violations)
        draftSnapshot.workouts.forEach { workout ->
            validateWorkout(draftSnapshot, workout, contextSnapshot, violations)
        }
        val notices = planAdvisor.advise(draftSnapshot, contextSnapshot)

        return if (violations.isEmpty()) {
            PlanValidationResult.Valid(
                ValidatedPlanDraft.create(
                    draftSnapshot,
                    contextSnapshot,
                    timeProvider.now(),
                    notices,
                )
            )
        } else {
            PlanValidationResult.Invalid(violations.distinct(), notices)
        }
    }

    private fun validatePlanShape(
        draft: PlanDraft,
        context: PlanValidationContext,
        violations: MutableList<PlanViolation>,
    ) {
        if (draft.targetWeekStart.dayOfWeek != DayOfWeek.MONDAY) {
            violations.add(
                violation(
                    PlanViolationCode.TARGET_WEEK_NOT_MONDAY,
                    "The target week must start on Monday.",
                )
            )
        }
        if (draft.targetWeekStart != context.expectedTargetWeekStart) {
            violations.add(
                violation(
                    PlanViolationCode.TARGET_WEEK_MISMATCH,
                    "The draft does not match the week selected by the app.",
                )
            )
        }

        val selectedDaysAreValid =
            context.selectedDays.size in
                PlanValidationLimits.MIN_TRAINING_DAYS..PlanValidationLimits.MAX_TRAINING_DAYS &&
                context.selectedDays.all { it in 1..7 }
        if (!selectedDaysAreValid) {
            violations.add(
                violation(
                    PlanViolationCode.INVALID_REQUESTED_DAYS,
                    "Choose between one and six training days in the target week.",
                )
            )
        }

        if (
            draft.workouts.size !in
                PlanValidationLimits.MIN_TRAINING_DAYS..PlanValidationLimits.MAX_TRAINING_DAYS
        ) {
            violations.add(
                violation(
                    PlanViolationCode.WORKOUT_COUNT_OUT_OF_RANGE,
                    "A plan must contain between one and six workouts.",
                )
            )
        }
        if (draft.workouts.size != context.selectedDays.size) {
            violations.add(
                violation(
                    PlanViolationCode.WORKOUT_COUNT_MISMATCH,
                    "The workout count does not match the requested training-day count.",
                )
            )
        }

        val workoutDays = draft.workouts.map(WorkoutDraft::dayOfWeek)
        if (workoutDays.toSet() != context.selectedDays) {
            violations.add(
                violation(
                    PlanViolationCode.SELECTED_DAYS_MISMATCH,
                    "The workout days do not match the selected training days.",
                )
            )
        }
        if (workoutDays.size != workoutDays.toSet().size) {
            violations.add(
                violation(
                    PlanViolationCode.DUPLICATE_WORKOUT_DAY,
                    "Only one workout may be scheduled per day.",
                )
            )
        }
        if (draft.providerMetadata.generationDurationMillis < 0) {
            violations.add(
                violation(
                    PlanViolationCode.INVALID_PROVIDER_METADATA,
                    "Generation duration cannot be negative.",
                )
            )
        }
        if (draft.providerMetadata.engineType != context.invokedEngineType) {
            violations.add(
                violation(
                    PlanViolationCode.INVALID_PROVIDER_METADATA,
                    "The draft provider does not match the invoked planning engine.",
                )
            )
        }
    }

    private fun validateWorkout(
        draft: PlanDraft,
        workout: WorkoutDraft,
        context: PlanValidationContext,
        violations: MutableList<PlanViolation>,
    ) {
        if (workout.dayOfWeek !in 1..7) {
            violations.add(
                violation(
                    PlanViolationCode.DAY_OUT_OF_RANGE,
                    "Workout day must be between Monday and Sunday.",
                    workout,
                )
            )
        }

        val weekEnd = context.expectedTargetWeekStart.plusDays(6)
        if (workout.scheduledDate !in context.expectedTargetWeekStart..weekEnd) {
            violations.add(
                violation(
                    PlanViolationCode.DATE_OUTSIDE_TARGET_WEEK,
                    "Workout date must be inside the target week.",
                    workout,
                )
            )
        }
        if (
            workout.dayOfWeek in 1..7 &&
                workout.scheduledDate !=
                    context.expectedTargetWeekStart.plusDays((workout.dayOfWeek - 1).toLong())
        ) {
            violations.add(
                violation(
                    PlanViolationCode.DATE_DAY_MISMATCH,
                    "Workout date does not match its day of week.",
                    workout,
                )
            )
        }
        if (workout.scheduledDate.isBefore(timeProvider.today())) {
            violations.add(
                violation(
                    PlanViolationCode.WORKOUT_IN_PAST,
                    "Workout dates cannot be in the past.",
                    workout,
                )
            )
        }
        if (workout.title.isBlank()) {
            violations.add(
                violation(
                    PlanViolationCode.BLANK_WORKOUT_TITLE,
                    "Every workout needs a title.",
                    workout,
                )
            )
        }
        if (
            workout.exercises.size !in
                PlanValidationLimits.MIN_EXERCISES_PER_DAY..PlanValidationLimits
                        .MAX_EXERCISES_PER_DAY
        ) {
            violations.add(
                violation(
                    PlanViolationCode.EXERCISE_COUNT_OUT_OF_RANGE,
                    "A workout must contain between one and eight exercises.",
                    workout,
                )
            )
        }

        val exerciseIds = workout.exercises.map(ExerciseDraft::catalogId)
        if (exerciseIds.size != exerciseIds.toSet().size) {
            violations.add(
                violation(
                    PlanViolationCode.DUPLICATE_EXERCISE,
                    "The same exercise cannot appear twice in one workout.",
                    workout,
                )
            )
        }

        workout.exercises.forEach { exercise ->
            validateExercise(draft, workout, exercise, context, violations)
        }
    }

    private fun validateExercise(
        draft: PlanDraft,
        workout: WorkoutDraft,
        exercise: ExerciseDraft,
        context: PlanValidationContext,
        violations: MutableList<PlanViolation>,
    ) {
        val catalogEntry = exerciseCatalog.find(exercise.catalogId)
        if (catalogEntry == null) {
            violations.add(
                violation(
                    PlanViolationCode.UNKNOWN_EXERCISE,
                    "The draft contains an exercise that is not in the catalog.",
                    workout,
                    exercise,
                )
            )
        }

        if (
            exercise.sets !in
                PlanValidationLimits.MIN_SETS_PER_EXERCISE..PlanValidationLimits
                        .MAX_SETS_PER_EXERCISE
        ) {
            violations.add(
                violation(
                    PlanViolationCode.INVALID_SET_COUNT,
                    "Sets must be between 1 and 20.",
                    workout,
                    exercise,
                )
            )
        }
        if (
            exercise.reps !in
                PlanValidationLimits.MIN_REPS_PER_SET..PlanValidationLimits.MAX_REPS_PER_SET
        ) {
            violations.add(
                violation(
                    PlanViolationCode.INVALID_REP_COUNT,
                    "Reps must be between 1 and 30.",
                    workout,
                    exercise,
                )
            )
        }
        if (
            !exercise.targetWeightKg.isFinite() ||
                exercise.targetWeightKg !in
                    PlanValidationLimits.MIN_WEIGHT_KG..PlanValidationLimits.MAX_WEIGHT_KG
        ) {
            violations.add(
                violation(
                    PlanViolationCode.INVALID_WEIGHT,
                    "Target weight must be a finite value from 0 to 300 kg.",
                    workout,
                    exercise,
                )
            )
        }

        if (catalogEntry == null) return

        if (catalogEntry.requiresTargetLoad() && exercise.targetWeightKg == 0.0) {
            violations.add(
                violation(
                    PlanViolationCode.MISSING_TARGET_LOAD,
                    "Set a target load for ${catalogEntry.displayName} before accepting.",
                    workout,
                    exercise,
                )
            )
        }

        exerciseEligibilityPolicy.evaluate(catalogEntry, context).reasons.forEach { reason ->
            val (code, message) = reason.violationFor(catalogEntry)
            violations.add(
                violation(
                    code,
                    message,
                    workout,
                    exercise,
                )
            )
        }
    }

    private fun violation(
        code: PlanViolationCode,
        message: String,
        workout: WorkoutDraft? = null,
        exercise: ExerciseDraft? = null,
    ) =
        PlanViolation(
            code = code,
            message = message,
            workoutDay = workout?.dayOfWeek,
            exerciseCatalogId = exercise?.catalogId,
        )
}

private fun ExerciseIneligibilityReason.violationFor(
    entry: ExerciseCatalogEntry
): Pair<PlanViolationCode, String> =
    when (this) {
        ExerciseIneligibilityReason.MISSING_EQUIPMENT ->
            PlanViolationCode.MISSING_EQUIPMENT to
                "Required equipment is not available for ${entry.displayName}."
        ExerciseIneligibilityReason.AI_NOT_ALLOWED ->
            PlanViolationCode.AI_EXERCISE_NOT_ALLOWED to
                "${entry.displayName} cannot be represented safely in an AI draft."
        ExerciseIneligibilityReason.BEGINNER_NOT_SUITABLE ->
            PlanViolationCode.BEGINNER_EXERCISE_NOT_ALLOWED to
                "${entry.displayName} is not available in beginner drafts."
        ExerciseIneligibilityReason.AVOIDED_BY_USER ->
            PlanViolationCode.AVOIDED_BY_USER to
                "You chose to avoid ${entry.displayName}. Change it in Your Rules to include it."
    }

private fun PlanDraft.validationSnapshot() =
    copy(
        workouts =
            workouts.map { workout ->
                workout.copy(exercises = workout.exercises.map { it.copy() })
            },
        rationale = rationale?.normalizedModelText(PlanDraftTextLimits.MAX_RATIONALE_LENGTH),
        warnings =
            warnings
                .asSequence()
                .map { it.normalizedModelText(PlanDraftTextLimits.MAX_WARNING_LENGTH) }
                .filter(String::isNotBlank)
                .take(PlanDraftTextLimits.MAX_WARNING_COUNT)
                .toList(),
        providerMetadata =
            providerMetadata.copy(
                sharedTrainingNotesEvidence = providerMetadata.sharedTrainingNotesEvidence.toList()
            ),
        adjustments = adjustments.toList(),
        unusedNotes = unusedNotes.toSet(),
    )

internal fun String.normalizedModelText(maxLength: Int): String =
    map { character -> if (character.isISOControl()) ' ' else character }
        .joinToString(separator = "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(maxLength)

private fun PlanValidationContext.validationSnapshot() =
    copy(
        selectedDays = selectedDays.toSet(),
        availableEquipment = availableEquipment.toSet(),
        recentExerciseLoads = recentExerciseLoads.map { it.copy() },
    )
