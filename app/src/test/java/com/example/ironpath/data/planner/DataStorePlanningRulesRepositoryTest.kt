package com.example.ironpath.data.planner

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.example.ironpath.domain.planner.AdviceKind
import com.example.ironpath.domain.planner.AdviceSetting
import com.example.ironpath.domain.planner.AreaRule
import com.example.ironpath.domain.planner.ExerciseCatalogIds
import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.domain.planner.SavedPlanningRules
import com.example.ironpath.testutil.goingLightOn
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStorePlanningRulesRepositoryTest {
    @get:Rule val files = TemporaryFolder()

    private val rules =
        goingLightOn(ExerciseCautionTag.SHOULDER)
            .withArea(ExerciseCautionTag.KNEE, AreaRule.AVOID)
            .withAvoidedExercise(ExerciseCatalogIds.BURPEES, avoided = true)
            .withGoLightReduction(30)
            .withAdvice(AdviceKind.WEEKLY_SETS, AdviceSetting(60, enabled = false))

    @Test
    fun `every rule survives a new process and clearing removes them all`() = runBlocking {
        withRepository { assertTrue(it.update { rules }) }
        withRepository {
            assertEquals(SavedPlanningRules(rules), it.rules.first())
            assertTrue(it.clear())
        }
        withRepository { assertEquals(SavedPlanningRules(PlanningRules()), it.rules.first()) }
    }

    @Test
    fun `an area set back to normal is not restored`() = runBlocking {
        withRepository { repository ->
            repository.update { rules }
            repository.update { it.withArea(ExerciseCautionTag.KNEE, AreaRule.NORMAL) }
        }
        withRepository {
            assertEquals(AreaRule.NORMAL, it.rules.first().rules.areaRule(ExerciseCautionTag.KNEE))
        }
    }

    @Test
    fun `a store that fails is reported on read and on write`() = runBlocking {
        val store = FailingStore()
        val repository = DataStorePlanningRulesRepository(store)

        assertFalse(repository.rules.first().readable)
        assertFalse(repository.update { rules })
    }

    private suspend fun withRepository(block: suspend (DataStorePlanningRulesRepository) -> Unit) {
        val job = Job()
        val store =
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
                File(files.root, "rules.preferences_pb")
            }
        try {
            block(DataStorePlanningRulesRepository(store))
        } finally {
            job.cancelAndJoin()
        }
    }

    private class FailingStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow {
            throw IOException("disk")
            @Suppress("UNREACHABLE_CODE") emit(emptyPreferences())
        }

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences = throw IOException("disk")
    }
}
