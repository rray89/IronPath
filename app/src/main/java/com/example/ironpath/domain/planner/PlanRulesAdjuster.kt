package com.example.ironpath.domain.planner

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Brings a generated draft inside the user's Go light rules and fills in default weights, whoever
 * wrote the draft. It lowers numbers instead of discarding the plan, and records every change it
 * makes for the review. Running it again on its own output changes nothing.
 *
 * It never runs on the user's manual edits: those only get a [PlanNotice].
 */
@Singleton
class PlanRulesAdjuster @Inject constructor(private val exerciseCatalog: ExerciseCatalog) {
    fun adjust(draft: PlanDraft, context: PlanValidationContext): PlanDraft =
        adjust(draft, context, reduceTemplateSets = false)

    /** Templates know nothing about the rules, so their own sets are reduced before the caps. */
    internal fun adjustTemplate(draft: PlanDraft, context: PlanValidationContext): PlanDraft =
        adjust(draft, context, reduceTemplateSets = true)

    private fun adjust(
        draft: PlanDraft,
        context: PlanValidationContext,
        reduceTemplateSets: Boolean,
    ): PlanDraft {
        val rules = context.rules
        val capped =
            draft.workouts.mapExercises { exercise ->
                if (exercise.lightAreas(rules).isEmpty()) return@mapExercises exercise
                val ownSets =
                    if (reduceTemplateSets) rules.lightTemplateSets(exercise.sets)
                    else exercise.sets
                exercise.copy(sets = minOf(ownSets, rules.lightSetsPerExercise))
            }
        val lightened =
            rules.lightAreas.fold(capped) { workouts, area ->
                workouts.trimSets(rules.lightWeeklySetsPerArea) { exercise ->
                    area in exercise.lightAreas(rules)
                }
            }
        val adjusted = lightened.mapExercises { it.withCheckedLoad(context) }
        return draft.copy(
            workouts = adjusted,
            adjustments = draft.adjustments + changes(draft.workouts, adjusted, rules),
        )
    }

    private fun ExerciseDraft.withCheckedLoad(context: PlanValidationContext): ExerciseDraft {
        val entry = exerciseCatalog.find(catalogId) ?: return this
        val starting = entry.startingLoad(context.recentExerciseLoads)
        return when {
            starting.isDefault -> copy(targetWeightKg = starting.weightKg, isDefaultWeight = true)
            entry.lightAreas(context.rules).isNotEmpty() && targetWeightKg > starting.weightKg ->
                copy(targetWeightKg = starting.weightKg)
            else -> this
        }
    }

    private fun changes(
        before: List<WorkoutDraft>,
        after: List<WorkoutDraft>,
        rules: PlanningRules,
    ): List<String> =
        before.zip(after).flatMap { (oldWorkout, newWorkout) ->
            oldWorkout.exercises.zip(newWorkout.exercises).mapNotNull { (old, new) ->
                val parts =
                    listOfNotNull(
                        "${new.sets} sets instead of ${old.sets}".takeIf { old.sets != new.sets },
                        "${new.targetWeightKg.kgText()} instead of ${old.targetWeightKg.kgText()}"
                            .takeIf {
                                !new.isDefaultWeight && old.targetWeightKg != new.targetWeightKg
                            },
                    )
                if (parts.isEmpty()) return@mapNotNull null
                val entry = exerciseCatalog.require(new.catalogId)
                "${entry.displayName} on ${newWorkout.dayOfWeek.dayName()}: " +
                    "${parts.joinToString(" and ")}. " +
                    "You chose Go light for ${entry.lightAreas(rules).labels()}."
            }
        }

    private fun ExerciseDraft.lightAreas(rules: PlanningRules): Set<ExerciseCautionTag> =
        exerciseCatalog.find(catalogId)?.lightAreas(rules).orEmpty()
}

private fun List<WorkoutDraft>.mapExercises(
    transform: (ExerciseDraft) -> ExerciseDraft
): List<WorkoutDraft> = map { it.copy(exercises = it.exercises.map(transform)) }

/**
 * Lowers the matching exercises to [limit] sets in total, taking one set at a time from the longest
 * (the latest one when equal). Every exercise keeps at least one set.
 */
internal fun List<WorkoutDraft>.trimSets(
    limit: Int,
    matches: (ExerciseDraft) -> Boolean,
): List<WorkoutDraft> {
    val sets = map { workout -> workout.exercises.map(ExerciseDraft::sets).toMutableList() }
    val positions = flatMapIndexed { workoutIndex, workout ->
        workout.exercises.indices
            .filter { matches(workout.exercises[it]) }
            .map { workoutIndex to it }
    }
    var excess = positions.sumOf { (workout, exercise) -> sets[workout][exercise].toLong() } - limit
    while (excess > 0) {
        val (workout, exercise) =
            positions.asReversed().maxByOrNull { (w, e) -> sets[w][e] } ?: break
        if (sets[workout][exercise] <= 1) break
        sets[workout][exercise] -= 1
        excess -= 1
    }
    return mapIndexed { workoutIndex, workout ->
        workout.copy(
            exercises =
                workout.exercises.mapIndexed { index, exercise ->
                    exercise.copy(sets = sets[workoutIndex][index])
                }
        )
    }
}

internal fun Set<ExerciseCautionTag>.labels(): String =
    sorted().joinToString(" and ") { it.areaLabel() }

internal fun Double.kgText(): String = "${toString().removeSuffix(".0")} kg"

internal fun Int.dayName(): String =
    java.time.DayOfWeek.of(coerceIn(1, 7)).name.lowercase().replaceFirstChar(Char::uppercaseChar)
