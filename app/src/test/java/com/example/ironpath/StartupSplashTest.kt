package com.example.ironpath

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSplashTest {
    @Test
    fun firstScreenReleasesSplashWithoutMinimumDelay() {
        assertTrue(shouldKeepStartupSplash(loading = true, elapsedMillis = 0))
        assertFalse(shouldKeepStartupSplash(loading = false, elapsedMillis = 0))
    }

    @Test
    fun unresolvedStartupStopsBlockingDrawAtTwoSeconds() {
        assertTrue(shouldKeepStartupSplash(loading = true, elapsedMillis = 1_999))
        assertFalse(shouldKeepStartupSplash(loading = true, elapsedMillis = 2_000))
        assertFalse(shouldKeepStartupSplash(loading = true, elapsedMillis = 10_000))
    }
}
