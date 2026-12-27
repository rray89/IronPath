package com.example.ironpath.data.media

import com.example.ironpath.domain.planner.ExerciseCatalog
import com.example.ironpath.domain.planner.ExerciseCatalogId
import com.example.ironpath.domain.planner.ExerciseCatalogIds
import javax.inject.Inject

/** A small still for a list row, and a larger two-pose animation loaded only when opened. */
data class ExerciseMedia(val thumbnailUrl: String, val animationUrl: String)

/**
 * Finds the drawings for an exercise by its saved name, so no picture data is stored in the
 * database or a backup. An exercise without a drawing of the same movement returns null.
 */
class ExerciseMediaCatalog @Inject constructor(private val exercises: ExerciseCatalog) {
    fun find(exerciseName: String): ExerciseMedia? {
        val file = exercises.findByNormalizedName(exerciseName)?.let { FILES[it.id] } ?: return null
        return ExerciseMedia(
            thumbnailUrl = "$BASE_URL/$file-thumb.png",
            animationUrl = "$BASE_URL/$file.gif",
        )
    }

    private companion object {
        /** A fixed commit: the content behind a URL never changes, so a cached copy stays valid. */
        const val REVISION = "ba95af24d7bad9ff645720d8aa1212b1fed79f54"
        const val BASE_URL =
            "https://raw.githubusercontent.com/rray89/IronPath/$REVISION/media/exercises/v1"

        val FILES: Map<ExerciseCatalogId, String> =
            listOf(
                    ExerciseCatalogIds.BARBELL_BENCH_PRESS,
                    ExerciseCatalogIds.TRICEP_DIPS,
                    ExerciseCatalogIds.WEIGHTED_PULL_UPS,
                    ExerciseCatalogIds.BARBELL_CURLS,
                    ExerciseCatalogIds.BARBELL_SQUATS,
                    ExerciseCatalogIds.ROMANIAN_DEADLIFT,
                    ExerciseCatalogIds.CALF_RAISES,
                    ExerciseCatalogIds.INCLINE_DUMBBELL_PRESS,
                    ExerciseCatalogIds.DUMBBELL_LATERAL_RAISES,
                    ExerciseCatalogIds.TRICEP_ROPE_PUSHDOWNS,
                    ExerciseCatalogIds.DEADLIFT,
                    ExerciseCatalogIds.LAT_PULLDOWNS,
                    ExerciseCatalogIds.DUMBBELL_INCLINE_FLYS,
                    ExerciseCatalogIds.LEG_PRESS,
                    ExerciseCatalogIds.HAMMER_CURLS,
                    ExerciseCatalogIds.PUSH_UPS,
                    ExerciseCatalogIds.SHOULDER_PRESS,
                    ExerciseCatalogIds.WALKING_LUNGES,
                )
                .associateWith { it.value } +
                // The same movement with a lighter weight.
                (ExerciseCatalogIds.LIGHT_DUMBBELL_PRESS to ExerciseCatalogIds.SHOULDER_PRESS.value)
    }
}
