package com.example.ironpath.data.onboarding

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ironpath.ui.navigation.Route
import com.example.ironpath.ui.navigation.startupRoute
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DataStoreOnboardingRepositoryInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "test_onboarding_${UUID.randomUUID()}"
    private val legacy = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @After
    fun cleanUp() {
        context.deleteSharedPreferences(name)
        context.preferencesDataStoreFile(name).delete()
    }

    @Test
    fun freshCompletionAndResetSurviveReopening() = runBlocking {
        withRepository {
            assertEquals(Route.ENTRY, startupRoute(isCompleted()))
            assertTrue(complete())
        }
        withRepository {
            assertEquals(Route.HOME, startupRoute(isCompleted()))
            assertTrue(reset())
        }
        withRepository { assertEquals(Route.ENTRY, startupRoute(isCompleted())) }
    }

    @Test
    fun firstReadMigratesOnlyCompletionAndSkipsEntry() = runBlocking {
        check(
            legacy
                .edit()
                .putBoolean("onboarding_completed", true)
                .putString("other", "private")
                .commit()
        )

        withRepository {
            assertEquals(Route.HOME, startupRoute(isCompleted()))
            assertFalse(legacy.contains("onboarding_completed"))
            assertEquals("private", legacy.getString("other", null))
        }
        withRepository {
            assertTrue(isCompleted())
            assertTrue(reset())
        }
        withRepository { assertFalse(isCompleted()) }
    }

    private suspend fun withRepository(block: suspend OnboardingRepository.() -> Unit) {
        val job = SupervisorJob()
        try {
            val store =
                createOnboardingDataStore(context, name, CoroutineScope(Dispatchers.IO + job))
            DataStoreOnboardingRepository(store).block()
            assertNull(store.data.first()[stringPreferencesKey("other")])
        } finally {
            job.cancelAndJoin()
        }
    }
}
