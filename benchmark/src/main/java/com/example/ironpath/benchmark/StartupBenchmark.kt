package com.example.ironpath.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val benchmarkRule = MacrobenchmarkRule()

    @Test fun coldStartup() = measureStartup(StartupMode.COLD)

    @Test fun warmStartup() = measureStartup(StartupMode.WARM)

    @Test fun returningHomeColdStartup() = measureStartup(StartupMode.COLD, returningHome = true)

    private fun measureStartup(startupMode: StartupMode, returningHome: Boolean = false) {
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
            startupMode = startupMode,
            iterations = 10,
            setupBlock = {
                // WARM runs an unmeasured launch (iteration == null) before iteration 0.
                // Clearing data between measured launches would kill that warmed process.
                if (startupMode == StartupMode.COLD || iteration == null) {
                    clearTargetAppData()
                }
                if (returningHome) {
                    // Complete real onboarding outside the trace, preserving the empty local Home.
                    startAppAndDismissEntry()
                    device.requireObject(By.text("No workout plan yet"))
                    // StartupMode.COLD kills the app after setup, retaining onboarding.
                }
                pressHome()
                if (startupMode == StartupMode.WARM && iteration != null) {
                    check(device.executeShellCommand("pidof $TARGET_PACKAGE").trim().isNotEmpty()) {
                        "Expected the warmed app process before launching Entry"
                    }
                }
            },
        ) {
            startActivityAndWait()
            val content =
                if (returningHome) By.text("No workout plan yet") else By.res(ENTRY_GET_STARTED)
            device.requireObject(content)
        }
    }
}
