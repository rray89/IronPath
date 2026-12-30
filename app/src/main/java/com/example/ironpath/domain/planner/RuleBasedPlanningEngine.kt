package com.example.ironpath.domain.planner

import java.time.DayOfWeek
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.TimeSource

@Singleton
class RuleBasedPlanningEngine
@Inject
constructor(
    private val planFactory: RuleBasedPlanFactory,
    private val planValidator: PlanValidator,
) : PlanningEngine {
    override val type = PlanningEngineType.RULE_BASED

    override suspend fun generate(request: PlanningRequest): PlanningResult {
        val violations = request.basicViolations()
        if (violations.isNotEmpty()) {
            return PlanningResult.Failure(PlanningFailure.InvalidRequest(violations))
        }

        val startedAt = TimeSource.Monotonic.markNow()
        val draftResult =
            planFactory.create(
                request = request,
                providerMetadata =
                    PlanningProviderMetadata(
                        engineType = type,
                        generationDurationMillis = 0,
                    ),
            )
        if (draftResult is RuleBasedDraftResult.Failure) {
            return PlanningResult.Failure(PlanningFailure.InvalidRequest(draftResult.violations))
        }
        val draft = (draftResult as RuleBasedDraftResult.Success).draft
        val generationDurationMillis = startedAt.elapsedNow().inWholeMilliseconds

        val completedDraft =
            draft.copy(
                providerMetadata =
                    draft.providerMetadata.copy(
                        generationDurationMillis = generationDurationMillis,
                    )
            )
        return when (
            val validation =
                planValidator.adjustAndValidate(completedDraft, request.validationContext(type))
        ) {
            is PlanValidationResult.Valid -> PlanningResult.Success(validation.validatedPlan.draft)
            is PlanValidationResult.Invalid ->
                PlanningResult.Failure(
                    PlanningFailure.InvalidRequest(
                        validation.violations.map(PlanViolation::message).distinct()
                    )
                )
        }
    }
}

internal sealed interface RuleBasedDraftResult {
    data class Success(val draft: PlanDraft) : RuleBasedDraftResult

    data class Failure(val violations: List<String>) : RuleBasedDraftResult
}

/**
 * Builds a week from fixed templates, without AI. It reads the same intake and rules as the AI
 * planners: ineligible exercises are swapped for the same muscle, exercise names in the preference
 * and dislike notes steer the choice, and the result stays inside the user's own suggestions.
 */
@Singleton
class RuleBasedPlanFactory
@Inject
constructor(
    private val exerciseCatalog: ExerciseCatalog,
    private val exerciseEligibilityPolicy: ExerciseEligibilityPolicy,
    private val notesMatcher: TrainingNotesMatcher,
    private val rulesAdjuster: PlanRulesAdjuster,
) {
    internal constructor(
        exerciseCatalog: ExerciseCatalog
    ) : this(
        exerciseCatalog,
        ExerciseEligibilityPolicy(exerciseCatalog),
        TrainingNotesMatcher(exerciseCatalog),
        PlanRulesAdjuster(exerciseCatalog),
    )

    internal fun create(
        request: PlanningRequest,
        providerMetadata: PlanningProviderMetadata,
    ): RuleBasedDraftResult {
        val context = request.validationContext(PlanningEngineType.RULE_BASED)
        val rules = context.rules
        val choice =
            ExerciseChoice(
                eligible = exerciseEligibilityPolicy.eligibleEntries(context),
                preferred = notesMatcher.preferred(request.intake.exercisePreferences),
                disliked = notesMatcher.disliked(request.intake.exerciseDislikes),
            )
        if (choice.eligible.isEmpty()) return RuleBasedDraftResult.Failure(listOf(NOTHING_FITS))

        val adjustments = mutableListOf<String>()
        val sortedDays = request.selectedDays.sorted()
        val restDays = rules.activeLimit(AdviceKind.MUSCLE_REST_DAYS) ?: 0
        val templates = selectTemplates(request.goal, sortedDays, restDays)
        val filled =
            sortedDays.mapIndexed { index, dayOfWeek ->
                val template = templates[index]
                WorkoutDraft(
                    dayOfWeek = dayOfWeek,
                    scheduledDate = request.targetWeekStart.plusDays((dayOfWeek - 1).toLong()),
                    title = template.title,
                    exercises =
                        fill(template, dayOfWeek, choice, adjustments).map {
                            it.startingFrom(context.recentExerciseLoads)
                        },
                )
            }
        val workouts =
            fillEmptyDays(filled, choice, restDays, context.recentExerciseLoads, adjustments)

        // Go light reduces the template's own sets first, then the suggestions trim what is left.
        // A day that loses all its Go light exercises is filled with others, if there are any.
        val notLight =
            choice.copy(eligible = choice.eligible.filter { it.lightAreas(rules).isEmpty() })
        val reduced =
            rulesAdjuster.adjustTemplate(
                PlanDraft(
                    targetWeekStart = request.targetWeekStart,
                    workouts = workouts,
                    providerMetadata = providerMetadata,
                    adjustments = adjustments.distinct(),
                    unusedNotes = unusedNotes(request.intake),
                ),
                context,
                mayEmptyDays = notLight.eligible.isNotEmpty(),
            )
        val refilled = mutableListOf<String>()
        val lightened =
            reduced.copy(
                workouts =
                    fillEmptyDays(
                        reduced.workouts,
                        notLight,
                        restDays,
                        context.recentExerciseLoads,
                        refilled,
                    ),
                adjustments = reduced.adjustments + refilled,
            )
        return RuleBasedDraftResult.Success(followSuggestions(lightened, rules))
    }

    private data class ExerciseChoice(
        val eligible: List<ExerciseCatalogEntry>,
        val preferred: Set<ExerciseCatalogEntry>,
        val disliked: Set<ExerciseCatalogEntry>,
    )

    private fun fill(
        template: RuleBasedWorkoutTemplate,
        dayOfWeek: Int,
        choice: ExerciseChoice,
        adjustments: MutableList<String>,
    ): List<ExerciseDraft> {
        val used = mutableSetOf<ExerciseCatalogEntry>()
        return template.exercises.mapNotNull { prescription ->
            val original = exerciseCatalog.require(prescription.catalogId)
            val options =
                choice.eligible.filter {
                    it.primaryMuscleGroup == original.primaryMuscleGroup && it !in used
                }
            val selected =
                options
                    .firstOrNull { it in choice.preferred && it !in choice.disliked }
                    ?.takeUnless { original in options && original in choice.preferred }
                    ?: original.takeIf { it in options && it !in choice.disliked }
                    ?: options.firstOrNull { it !in choice.disliked }
                    ?: original.takeIf { it in options }
                    ?: options.firstOrNull()

            val day = dayOfWeek.dayName()
            if (selected == null) {
                adjustments +=
                    "$day: left out ${original.displayName}. No other " +
                        "${original.primaryMuscleGroup.label().lowercase()} exercise fits your rules, " +
                        "equipment and experience."
                return@mapNotNull null
            }
            used += selected
            if (selected != original) {
                val reason =
                    when {
                        original !in choice.eligible ->
                            "to fit your rules, equipment and experience"
                        original in choice.disliked -> "because of your exercise dislikes"
                        selected in choice.preferred -> "because of your exercise preferences"
                        else -> "so no exercise repeats"
                    }
                adjustments +=
                    "$day: ${selected.displayName} instead of ${original.displayName} $reason."
            }
            ExerciseDraft(
                catalogId = selected.id,
                sets = prescription.sets,
                reps = prescription.reps,
                targetWeightKg = 0.0,
            )
        }
    }

    /**
     * Avoiding a whole area can empty a day, such as shoulder work in a mobility template. Fill it
     * with what is still allowed rather than failing the week.
     */
    private fun fillEmptyDays(
        workouts: List<WorkoutDraft>,
        choice: ExerciseChoice,
        restDays: Int,
        recentLoads: List<RecentExerciseLoad>,
        adjustments: MutableList<String>,
    ): List<WorkoutDraft> {
        val result = workouts.toMutableList()
        workouts.forEachIndexed { index, workout ->
            if (workout.exercises.isNotEmpty()) return@forEachIndexed
            val nearbyMuscles =
                result
                    .filter {
                        it !== workout &&
                            kotlin.math.abs(it.dayOfWeek - workout.dayOfWeek) <= restDays
                    }
                    .flatMap { it.trainingMuscles(exerciseCatalog) }
                    .toSet()
            val replacements =
                choice.eligible
                    .sortedWith(
                        compareBy(
                            { it in choice.disliked },
                            { it.primaryMuscleGroup in nearbyMuscles },
                            { it !in choice.preferred },
                        )
                    )
                    .distinctBy(ExerciseCatalogEntry::primaryMuscleGroup)
                    .take(FILLED_DAY_EXERCISES)
            adjustments +=
                "${workout.dayOfWeek.dayName()}: nothing in ${workout.title} fits your rules, so " +
                    "this day uses ${replacements.joinToString(" and ") { it.displayName }}."
            result[index] =
                workout.copy(
                    title = FILLED_DAY_TITLE,
                    exercises =
                        replacements.map { entry ->
                            ExerciseDraft(
                                    catalogId = entry.id,
                                    sets = FILLED_DAY_SETS,
                                    reps =
                                        if (entry.id == ExerciseCatalogIds.PLANK_HOLD) 1
                                        else FILLED_DAY_REPS,
                                    targetWeightKg = 0.0,
                                )
                                .startingFrom(recentLoads)
                        },
                )
        }
        return result
    }

    private fun ExerciseDraft.startingFrom(recentLoads: List<RecentExerciseLoad>): ExerciseDraft =
        exerciseCatalog.require(catalogId).startingLoad(recentLoads).let {
            copy(targetWeightKg = it.weightKg, isDefaultWeight = it.isDefault)
        }

    /** Keeps the asked number of days between the same muscles, or as many as the week allows. */
    private fun selectTemplates(
        goal: PlanningGoal,
        sortedDays: List<Int>,
        restDays: Int,
    ): List<RuleBasedWorkoutTemplate> {
        val pool = RuleBasedWorkoutTemplates.poolForGoal(goal)
        return (restDays downTo 1).firstNotNullOfOrNull { rest ->
            templatesWithRest(pool, sortedDays, rest)
        } ?: sortedDays.indices.map { pool[it % pool.size] }
    }

    private fun templatesWithRest(
        pool: List<RuleBasedWorkoutTemplate>,
        sortedDays: List<Int>,
        restDays: Int,
    ): List<RuleBasedWorkoutTemplate>? {
        val selected = mutableListOf<RuleBasedWorkoutTemplate>()

        fun search(index: Int): Boolean {
            if (index == sortedDays.size) return true
            val restingMuscles =
                selected
                    .filterIndexed { earlier, _ ->
                        sortedDays[index] - sortedDays[earlier] <= restDays
                    }
                    .flatMap { it.trainingMuscles() }
                    .toSet()
            for (offset in pool.indices) {
                val candidate = pool[(index + offset) % pool.size]
                if (candidate.trainingMuscles().any(restingMuscles::contains)) continue
                selected += candidate
                if (search(index + 1)) return true
                selected.removeAt(selected.lastIndex)
            }
            return false
        }

        return selected.takeIf { search(0) }
    }

    private fun RuleBasedWorkoutTemplate.trainingMuscles(): Set<PrimaryMuscleGroup> =
        exercises
            .map { exerciseCatalog.require(it.catalogId).primaryMuscleGroup }
            .filterNot { it == PrimaryMuscleGroup.CORE || it == PrimaryMuscleGroup.FULL_BODY }
            .toSet()

    /** The app writes this plan itself, so it has no reason to go over the user's suggestions. */
    private fun followSuggestions(draft: PlanDraft, rules: PlanningRules): PlanDraft {
        val adjustments = draft.adjustments.toMutableList()
        var workouts = draft.workouts
        fun trim(limit: Int, message: String, matches: (ExerciseDraft) -> Boolean) {
            val trimmed = workouts.trimSets(limit, matches)
            if (trimmed != workouts) adjustments += message
            workouts = trimmed
        }

        rules.activeLimit(AdviceKind.SETS_PER_EXERCISE)?.let { limit ->
            val capped =
                workouts.map { workout ->
                    workout.copy(
                        exercises = workout.exercises.map { it.copy(sets = minOf(it.sets, limit)) }
                    )
                }
            if (capped != workouts) {
                adjustments += "Kept every exercise at $limit sets or fewer, your suggestion."
            }
            workouts = capped
        }
        rules.activeLimit(AdviceKind.MUSCLE_WEEKLY_SETS)?.let { limit ->
            PrimaryMuscleGroup.entries.forEach { muscle ->
                trim(
                    limit,
                    "${muscle.label()}: trimmed to $limit sets this week, your suggestion."
                ) {
                    exerciseCatalog.require(it.catalogId).primaryMuscleGroup == muscle
                }
            }
        }
        rules.activeLimit(AdviceKind.WEEKLY_SETS)?.let { limit ->
            trim(limit, "Trimmed the week to $limit sets, your suggestion.") { true }
        }
        return draft.copy(workouts = workouts, adjustments = adjustments)
    }

    private fun unusedNotes(intake: PlanningIntake): Set<TrainingNoteField> =
        intake.writtenNotes().filterTo(mutableSetOf()) { field ->
            when (field) {
                TrainingNoteField.INJURY_NOTES -> true
                TrainingNoteField.EXERCISE_PREFERENCES ->
                    notesMatcher.preferred(intake.exercisePreferences).isEmpty()
                TrainingNoteField.EXERCISE_DISLIKES ->
                    notesMatcher.disliked(intake.exerciseDislikes).isEmpty()
            }
        }

    private companion object {
        const val NOTHING_FITS =
            "No exercise fits your rules, equipment and experience. Change one of them and try again."
        const val FILLED_DAY_TITLE = "Full Body"
        const val FILLED_DAY_EXERCISES = 3
        const val FILLED_DAY_SETS = 3
        const val FILLED_DAY_REPS = 10
    }
}

private fun PlanningRequest.basicViolations(): List<String> = buildList {
    if (targetWeekStart.dayOfWeek != DayOfWeek.MONDAY) {
        add("Target week must start on Monday")
    }
    if (selectedDays.isEmpty()) {
        add("At least one training day is required")
    }
    if (selectedDays.size > PlanValidationLimits.MAX_TRAINING_DAYS) {
        add("Choose no more than six training days")
    }
    if (selectedDays.any { it !in 1..7 }) {
        add("Training days must use ISO values 1 through 7")
    }
}
