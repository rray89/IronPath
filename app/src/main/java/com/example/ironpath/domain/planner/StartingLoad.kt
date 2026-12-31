package com.example.ironpath.domain.planner

/** The weight a plan starts from, and whether the app had to fall back to a default. */
internal data class StartingLoad(val weightKg: Double, val isDefault: Boolean)

/**
 * Uses the heaviest weight from recent history. Without history the app cannot know what someone
 * can lift, so it starts very light, such as an empty bar, and the review says so.
 */
internal fun ExerciseCatalogEntry.startingLoad(
    recentLoads: List<RecentExerciseLoad>
): StartingLoad {
    if (!requiresTargetLoad) return StartingLoad(0.0, isDefault = false)
    val recentMax = recentLoads.recentMaxFor(id)?.takeIf { it > 0.0 }
    return if (recentMax != null) {
        StartingLoad(recentMax.coerceAtMost(PlanValidationLimits.MAX_WEIGHT_KG), isDefault = false)
    } else {
        StartingLoad(defaultLoadKg(), isDefault = true)
    }
}

internal fun List<RecentExerciseLoad>.recentMaxFor(id: ExerciseCatalogId): Double? =
    asSequence()
        .filter { it.catalogId == id }
        .map(RecentExerciseLoad::maxWeightKg)
        .filter { it.isFinite() && it >= 0.0 }
        .maxOrNull()

private fun ExerciseCatalogEntry.defaultLoadKg(): Double =
    when {
        Equipment.BARBELL in requiredEquipment -> 20.0
        Equipment.DUMBBELL in requiredEquipment -> 5.0
        Equipment.KETTLEBELL in requiredEquipment -> 8.0
        Equipment.CABLE_MACHINE in requiredEquipment -> 10.0
        Equipment.MACHINE in requiredEquipment -> 10.0
        else -> 5.0
    }
