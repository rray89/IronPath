package com.example.ironpath.data.backup

import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.testutil.FakePlanningRulesRepository
import com.example.ironpath.testutil.avoiding
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDataResetterTest {
    private val rules = avoiding(ExerciseCautionTag.KNEE)
    private val repository = FakePlanningRulesRepository(rules)
    private val room = mockk<RoomBackupStore>()
    private val resetter = LocalDataResetter(room, repository)

    @Test
    fun `removing local data also removes the planning rules`() = runTest {
        val committed = LocalProfileResetResult.Committed(installationMarkerUpdated = true)
        coEvery { room.resetLocalProfile("uid", 7) } returns committed

        assertEquals(committed, resetter.resetLocalProfile("uid", 7))
        assertEquals(PlanningRules(), repository.rules.value.rules)
    }

    @Test
    fun `rules come back when Room keeps the data`() = runTest {
        coEvery { room.resetLocalProfile(any(), any()) } returns
            LocalProfileResetResult.NotCommitted

        resetter.resetLocalProfile()

        assertEquals(rules, repository.rules.value.rules)
    }

    @Test
    fun `nothing is removed when the rules cannot be cleared`() = runTest {
        repository.writesSucceed = false

        assertEquals(LocalProfileResetResult.NotCommitted, resetter.resetLocalProfile())
        coVerify(exactly = 0) { room.resetLocalProfile(any(), any()) }
    }

    @Test
    fun `finishing a sign out leaves the next user's rules alone`() = runTest {
        coEvery { room.clearPendingSignOut("uid") } returns true

        assertTrue(resetter.clearPendingSignOut("uid"))
        assertEquals(rules, repository.rules.value.rules)
    }
}
