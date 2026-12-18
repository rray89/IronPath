package com.example.ironpath.data.onboarding

import android.content.Context
import android.content.SharedPreferences
import com.example.ironpath.di.OnboardingBindingsModule
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OnboardingStoreBindingTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun `production binding migrates from the legacy name into the transfer allowlist file`() =
        runTest {
            val legacy = mockk<SharedPreferences>()
            val editor = mockk<SharedPreferences.Editor>()
            every { legacy.contains("onboarding_completed") } returns true
            every { legacy.all } returns mapOf("onboarding_completed" to true)
            every { legacy.edit() } returns editor
            every { editor.remove("onboarding_completed") } returns editor
            every { editor.commit() } returns true
            val context = mockk<Context>()
            every { context.applicationContext } returns context
            every { context.filesDir } returns files.root
            every {
                context.getSharedPreferences("ironpath_onboarding", Context.MODE_PRIVATE)
            } returns legacy

            val store = OnboardingBindingsModule.provideOnboardingDataStore(context)
            assertTrue(DataStoreOnboardingRepository(store).isCompleted())
            assertTrue(File(files.root, "datastore/ironpath_onboarding.preferences_pb").isFile)
        }
}
