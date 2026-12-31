package com.example.ironpath.data.planner

import android.content.Context
import com.example.ironpath.di.PlanningRulesBindingsModule
import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.testutil.avoiding
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlanningRulesStoreBindingTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun `a corrupt file is reported once and the next change starts clean`() = runBlocking {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns files.root
        // Its own file, so the device transfer allowlist for onboarding does not pick it up.
        val file = File(files.root, "datastore/ironpath_planning_rules.preferences_pb")
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(9, 9, 9, 9))

        val repository =
            DataStorePlanningRulesRepository(
                PlanningRulesBindingsModule.providePlanningRulesDataStore(context)
            )

        val lost = repository.rules.first()
        assertFalse(lost.readable)
        assertEquals(PlanningRules(), lost.rules)

        val rules = avoiding(ExerciseCautionTag.KNEE)
        assertTrue(repository.update { rules })
        val saved = repository.rules.first { it.readable }
        assertEquals(rules, saved.rules)
    }
}
