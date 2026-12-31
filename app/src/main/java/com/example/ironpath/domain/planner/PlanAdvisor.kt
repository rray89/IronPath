package com.example.ironpath.domain.planner

import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class PlanNoticeCode {
    OVER_GO_LIGHT,
    SETS_PER_EXERCISE,
    WEEKLY_SETS,
    MUSCLE_WEEKLY_SETS,
    MUSCLE_REST,
    LOAD_INCREASE,
    DISLIKED_EXERCISE,
    NOTES_NOT_USED,
    UNCHECKED_EXERCISE,
}

/** Something worth knowing before accepting. A notice never blocks a plan. */
data class PlanNotice(
    val code: PlanNoticeCode,
    val message: String,
    val workoutDay: Int? = null,
    val exerciseCatalogId: ExerciseCatalogId? = null,
)

/**
 * Compares a plan with the user's suggestions and notes. Blocking checks are in [PlanValidator].
 */
@Singleton
class PlanAdvisor
@Inject
constructor(
    private val exerciseCatalog: ExerciseCatalog,
    private val notesMatcher: TrainingNotesMatcher,
) {
    internal constructor(
        exerciseCatalog: ExerciseCatalog
    ) : this(exerciseCatalog, TrainingNotesMatcher(exerciseCatalog))

    fun advise(draft: PlanDraft, context: PlanValidationContext): List<PlanNotice> =
        buildList {
                draft.workouts.forEach { workout ->
                    workout.exercises.forEach { exercise ->
                        addAll(exerciseNotices(workout, exercise, context))
                    }
                }
                addAll(volumeNotices(draft, context.rules))
                addAll(restNotices(draft, context.rules))
                addAll(noteNotices(draft, context))
            }
            .distinct()

    private fun exerciseNotices(
        workout: WorkoutDraft,
        exercise: ExerciseDraft,
        context: PlanValidationContext,
    ): List<PlanNotice> = buildList {
        val rules = context.rules
        val entry = exerciseCatalog.find(exercise.catalogId)
        val name = entry?.displayName ?: "This exercise"
        fun notice(code: PlanNoticeCode, message: String) =
            add(PlanNotice(code, message, workout.dayOfWeek, exercise.catalogId))

        val lightAreas = entry?.lightAreas(rules).orEmpty()
        val overLightSets = lightAreas.isNotEmpty() && exercise.sets > rules.lightSetsPerExercise
        if (overLightSets) {
            notice(
                PlanNoticeCode.OVER_GO_LIGHT,
                "$name has ${exercise.sets} sets. Go light for ${lightAreas.labels()} means " +
                    "${rules.lightSetsPerExercise} at most.",
            )
        }
        rules.activeLimit(AdviceKind.SETS_PER_EXERCISE)?.let { limit ->
            if (!overLightSets && exercise.sets > limit) {
                notice(
                    PlanNoticeCode.SETS_PER_EXERCISE,
                    "$name has ${exercise.sets} sets. Your suggestion is $limit at most.",
                )
            }
        }

        val recentMax =
            context.recentExerciseLoads.recentMaxFor(exercise.catalogId) ?: return@buildList
        if (!exercise.targetWeightKg.isFinite()) return@buildList
        if (lightAreas.isNotEmpty()) {
            if (exercise.targetWeightKg > recentMax + TOLERANCE_KG) {
                notice(
                    PlanNoticeCode.OVER_GO_LIGHT,
                    "$name is at ${exercise.targetWeightKg.kgText()}. Go light for " +
                        "${lightAreas.labels()} means no more than your recent " +
                        "${recentMax.kgText()}.",
                )
            }
            return@buildList
        }
        rules.activeLimit(AdviceKind.LOAD_INCREASE_PERCENT)?.let { percent ->
            val allowance = maxOf(MIN_LOAD_INCREASE_KG, recentMax * percent / 100)
            if (exercise.targetWeightKg > recentMax + allowance + TOLERANCE_KG) {
                notice(
                    PlanNoticeCode.LOAD_INCREASE,
                    "$name goes from ${recentMax.kgText()} to " +
                        "${exercise.targetWeightKg.kgText()}. Your suggestion is up to $percent% " +
                        "or ${MIN_LOAD_INCREASE_KG.kgText()} more, whichever is larger.",
                )
            }
        }
    }

    private fun volumeNotices(draft: PlanDraft, rules: PlanningRules): List<PlanNotice> =
        buildList {
            val exercises = draft.workouts.flatMap(WorkoutDraft::exercises)
            rules.lightAreas.sorted().forEach { area ->
                val sets =
                    exercises
                        .filter {
                            area in exerciseCatalog.find(it.catalogId)?.cautionTags.orEmpty()
                        }
                        .sumOf(ExerciseDraft::sets)
                if (sets > rules.lightWeeklySetsPerArea) {
                    add(
                        PlanNotice(
                            PlanNoticeCode.OVER_GO_LIGHT,
                            "${area.areaLabel()} has $sets sets this week. Go light means " +
                                "${rules.lightWeeklySetsPerArea} at most.",
                        )
                    )
                }
            }
            rules.activeLimit(AdviceKind.WEEKLY_SETS)?.let { limit ->
                val sets = exercises.sumOf(ExerciseDraft::sets)
                if (sets > limit) {
                    add(
                        PlanNotice(
                            PlanNoticeCode.WEEKLY_SETS,
                            "The week has $sets sets. Your suggestion is $limit at most.",
                        )
                    )
                }
            }
            rules.activeLimit(AdviceKind.MUSCLE_WEEKLY_SETS)?.let { limit ->
                exercises
                    .groupBy { exerciseCatalog.find(it.catalogId)?.primaryMuscleGroup }
                    .forEach { (muscle, group) ->
                        val sets = group.sumOf(ExerciseDraft::sets)
                        if (muscle != null && sets > limit) {
                            add(
                                PlanNotice(
                                    PlanNoticeCode.MUSCLE_WEEKLY_SETS,
                                    "${muscle.label()} has $sets sets this week. Your " +
                                        "suggestion is $limit at most.",
                                )
                            )
                        }
                    }
            }
        }

    private fun restNotices(draft: PlanDraft, rules: PlanningRules): List<PlanNotice> {
        val restDays = rules.activeLimit(AdviceKind.MUSCLE_REST_DAYS) ?: return emptyList()
        val workouts = draft.workouts.sortedBy(WorkoutDraft::scheduledDate)
        return workouts.flatMapIndexed { index, earlier ->
            workouts.drop(index + 1).flatMap { later ->
                val daysApart = ChronoUnit.DAYS.between(earlier.scheduledDate, later.scheduledDate)
                if (daysApart > restDays) return@flatMap emptyList()
                (earlier.trainingMuscles(exerciseCatalog) intersect
                        later.trainingMuscles(exerciseCatalog))
                    .map { muscle ->
                        PlanNotice(
                            PlanNoticeCode.MUSCLE_REST,
                            "${muscle.label()} is trained on ${earlier.dayOfWeek.dayName()} and " +
                                "${later.dayOfWeek.dayName()}. Your suggestion is $restDays " +
                                "${if (restDays == 1) "day" else "days"} between.",
                            later.dayOfWeek,
                        )
                    }
            }
        }
    }

    private fun noteNotices(draft: PlanDraft, context: PlanValidationContext): List<PlanNotice> =
        buildList {
            val disliked = notesMatcher.disliked(context.exerciseDislikes)
            draft.workouts.forEach { workout ->
                workout.exercises
                    .mapNotNull { exerciseCatalog.find(it.catalogId) }
                    .filter(disliked::contains)
                    .forEach { entry ->
                        add(
                            PlanNotice(
                                PlanNoticeCode.DISLIKED_EXERCISE,
                                "${entry.displayName} is in the plan, but it matches your " +
                                    "exercise dislikes.",
                                workout.dayOfWeek,
                                entry.id,
                            )
                        )
                    }
            }
            if (draft.unusedNotes.isNotEmpty()) {
                val fields = draft.unusedNotes.sorted().joinToString { it.promptLabel }
                add(
                    PlanNotice(
                        PlanNoticeCode.NOTES_NOT_USED,
                        if (draft.providerMetadata.engineType == PlanningEngineType.RULE_BASED)
                            "Not used in this plan: $fields. The rule-based planner only " +
                                "recognizes exercise names in preferences and dislikes. Use Your " +
                                "Rules for anything it must respect."
                        else "Not sent to the AI, so not used in this plan: $fields.",
                    )
                )
            }
        }

    companion object {
        const val MIN_LOAD_INCREASE_KG = 2.5
        private const val TOLERANCE_KG = 0.000_001
    }
}

/** Core and full-body work is exempt from the rest suggestion. */
internal fun WorkoutDraft.trainingMuscles(catalog: ExerciseCatalog): Set<PrimaryMuscleGroup> =
    exercises
        .mapNotNull { catalog.find(it.catalogId)?.primaryMuscleGroup }
        .filterNot { it == PrimaryMuscleGroup.CORE || it == PrimaryMuscleGroup.FULL_BODY }
        .toSet()

internal fun PrimaryMuscleGroup.label(): String =
    name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercaseChar)
