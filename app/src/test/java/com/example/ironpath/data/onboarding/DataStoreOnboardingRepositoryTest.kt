package com.example.ironpath.data.onboarding

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DataStoreOnboardingRepositoryTest {
    private val store = mockk<DataStore<Preferences>>()
    private val repository = DataStoreOnboardingRepository(store)

    @Test
    fun `only a stored true completes onboarding`() = runTest {
        val key = booleanPreferencesKey("onboarding_completed")
        every { store.data } returns flowOf(emptyPreferences())
        assertFalse(repository.isCompleted())
        every { store.data } returns flowOf(preferencesOf(key to false))
        assertFalse(repository.isCompleted())
        every { store.data } returns flowOf(preferencesOf(key to true))
        assertTrue(repository.isCompleted())
    }

    @Test
    fun `read failure propagates for startup retry`() {
        every { store.data } returns flow { throw IOException("unreadable") }
        assertThrows(IOException::class.java) { runTest { repository.isCompleted() } }
    }

    @Test
    fun `failed edits report failure to Entry and DevTools`() = runTest {
        coEvery { store.updateData(any()) } throws IOException("disk full")
        assertFalse(repository.complete())
        assertFalse(repository.reset())
    }

    @Test
    fun `cancellation propagates`() {
        coEvery { store.updateData(any()) } throws CancellationException()
        assertThrows(CancellationException::class.java) { runTest { repository.complete() } }
        assertThrows(CancellationException::class.java) { runTest { repository.reset() } }
    }

    @Test
    fun `unexpected write failures propagate`() {
        coEvery { store.updateData(any()) } throws IllegalStateException("unexpected")
        assertThrows(IllegalStateException::class.java) { runTest { repository.complete() } }
        assertThrows(IllegalStateException::class.java) { runTest { repository.reset() } }
    }
}
