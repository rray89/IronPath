package com.example.ironpath.data.backup

import com.example.ironpath.domain.planner.PlanningRulesRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * Removes the planning rules together with the Room profile. The rules can hint at an injury, so
 * they go first: if they cannot be cleared nothing is removed, and if Room then refuses they are
 * put back.
 */
class LocalDataResetter
@Inject
constructor(
    private val roomStore: RoomBackupStore,
    private val planningRules: PlanningRulesRepository,
) : LocalProfileResetter {
    override suspend fun resetLocalProfile(
        pendingSignOutUid: String?,
        expectedProfileGeneration: Long?,
    ): LocalProfileResetResult {
        val previous = planningRules.rules.first()
        if (!planningRules.clear()) return LocalProfileResetResult.NotCommitted
        val result = roomStore.resetLocalProfile(pendingSignOutUid, expectedProfileGeneration)
        if (result == LocalProfileResetResult.NotCommitted && previous.readable) {
            planningRules.update { previous.rules }
        }
        return result
    }

    override suspend fun clearPendingSignOut(uid: String): Boolean =
        roomStore.clearPendingSignOut(uid)
}
