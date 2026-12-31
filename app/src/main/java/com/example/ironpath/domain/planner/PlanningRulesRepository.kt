package com.example.ironpath.domain.planner

import kotlinx.coroutines.flow.Flow

/** [readable] is false when saved rules exist but could not be read, so none are in force. */
data class SavedPlanningRules(val rules: PlanningRules, val readable: Boolean = true)

/** Keeps the rules between weeks, on this device only. */
interface PlanningRulesRepository {
    val rules: Flow<SavedPlanningRules>

    /** Applies [transform] to the latest saved rules. Returns false if nothing was saved. */
    suspend fun update(transform: (PlanningRules) -> PlanningRules): Boolean

    suspend fun clear(): Boolean
}
