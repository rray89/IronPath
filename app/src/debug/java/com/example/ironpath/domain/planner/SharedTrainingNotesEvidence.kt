package com.example.ironpath.domain.planner

import javax.inject.Inject

class SharedTrainingNotesEvidence
@Inject
constructor(
    private val notesMatcher: TrainingNotesMatcher,
    private val eligibilityPolicy: ExerciseEligibilityPolicy,
) {
    fun summarize(draft: PlanDraft, request: PlanningRequest): List<String> {
        val allExercises = draft.workouts.flatMap(WorkoutDraft::exercises)
        val setsById =
            allExercises.groupBy(ExerciseDraft::catalogId).mapValues { (_, exercises) ->
                exercises.sumOf(ExerciseDraft::sets)
            }
        val context = request.validationContext(PlanningEngineType.DEBUG_REMOTE_AI)
        return request.intake.trainingNotesForSharing().mapNotNull { note ->
            describe(
                note.field.title,
                note.text,
                setsById,
                context,
                matchCautionTags = note.field == TrainingNoteField.INJURY_NOTES,
            )
        }
    }

    private fun describe(
        label: String,
        note: String,
        setsById: Map<ExerciseCatalogId, Int>,
        context: PlanValidationContext,
        matchCautionTags: Boolean = false,
    ): String? {
        if (note.isBlank()) return null
        val matches = notesMatcher.match(note, matchCautionTags)
        if (matches.isEmpty()) return "$label — No catalog match to verify in this draft."

        val included = matches.filter { it.id in setsById }
        val omitted =
            matches.filterNot { it.id in setsById }.map { eligibilityPolicy.evaluate(it, context) }
        val eligibleOmitted = omitted.filter(ExerciseEligibility::isEligible)
        val excludedExamples =
            omitted
                .filterNot(ExerciseEligibility::isEligible)
                .distinctBy(ExerciseEligibility::reasons)
                .take(MAX_EXAMPLES)
        val findings =
            listOfNotNull(
                included.takeIf(List<*>::isNotEmpty)?.let { entries ->
                    "Includes " +
                        entries.take(MAX_EXAMPLES).joinToString(" and ") { entry ->
                            val sets = setsById.getValue(entry.id)
                            "${entry.displayName} ($sets ${if (sets == 1) "set" else "sets"})"
                        } +
                        "."
                },
                eligibleOmitted.takeIf(List<*>::isNotEmpty)?.let { entries ->
                    "Omits " +
                        entries.take(MAX_EXAMPLES).joinToString(" and ") { it.entry.displayName } +
                        " from the eligible options."
                },
            ) +
                excludedExamples.map { exclusion ->
                    val limits =
                        exclusion.reasons.joinToString(" and ") { reason ->
                            when (reason) {
                                ExerciseIneligibilityReason.AVOIDED_BY_USER -> "Your Rules"
                                ExerciseIneligibilityReason.MISSING_EQUIPMENT ->
                                    "available equipment"
                                ExerciseIneligibilityReason.BEGINNER_NOT_SUITABLE ->
                                    "experience level"
                                ExerciseIneligibilityReason.AI_NOT_ALLOWED ->
                                    "AI catalog restrictions"
                            }
                        }
                    "${exclusion.entry.displayName} was ineligible under $limits."
                }
        return "$label — ${findings.joinToString(" ")}"
    }

    private companion object {
        const val MAX_EXAMPLES = 2
    }
}
