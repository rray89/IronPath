package com.example.ironpath

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSplashTest {
    @Test
    fun fastColdStartHoldsLogoForOneSecondFromCreation() {
        assertTrue(shouldKeepStartupSplash(loading = true, elapsedMillis = 0))
        assertTrue(shouldKeepStartupSplash(loading = false, elapsedMillis = 0))
        assertTrue(shouldKeepStartupSplash(loading = false, elapsedMillis = 999))
        assertFalse(shouldKeepStartupSplash(loading = false, elapsedMillis = 1_000))
    }

    @Test
    fun slowHomeReleasesImmediatelyWhenContentArrivesAfterTheMinimum() {
        assertTrue(shouldKeepStartupSplash(loading = true, elapsedMillis = 1_300))
        assertFalse(shouldKeepStartupSplash(loading = false, elapsedMillis = 1_301))
    }

    @Test
    fun warmLaunchDoesNotRepeatTheLogoMinimum() {
        assertFalse(shouldKeepStartupSplash(loading = false, elapsedMillis = 10, coldStart = false))
        assertTrue(shouldKeepStartupSplash(loading = true, elapsedMillis = 10, coldStart = false))
        assertFalse(
            shouldKeepStartupSplash(loading = true, elapsedMillis = 2_000, coldStart = false)
        )
    }

    @Test
    fun unresolvedStartupStopsBlockingDrawAtTwoSeconds() {
        assertTrue(shouldKeepStartupSplash(loading = true, elapsedMillis = 1_999))
        assertFalse(shouldKeepStartupSplash(loading = true, elapsedMillis = 2_000))
        assertFalse(shouldKeepStartupSplash(loading = true, elapsedMillis = 10_000))
    }
}
