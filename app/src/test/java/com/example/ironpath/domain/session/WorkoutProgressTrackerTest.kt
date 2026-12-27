package com.example.ironpath.domain.session

import app.cash.turbine.test
import com.example.ironpath.testutil.FakeTimeProvider
import com.example.ironpath.testutil.WorkoutFlows
import java.time.Duration
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutProgressTrackerTest {
    private val time = FakeTimeProvider()
    private val workout = WorkoutFlows(time.epochMillis())
    private val tracker = WorkoutProgressTracker(workout.repository, time)

    private suspend fun remaining() = tracker.current()?.rest?.remainingMillis(time.epochMillis())

    @Test
    fun `follows the workout from start to removal`() = runTest {
        tracker.observe().test {
            assertNull(awaitItem())
            workout.start()
            assertEquals(0, awaitItem()?.loggedSets)
            workout.log(1, time.epochMillis())
            assertEquals(1, awaitItem()?.loggedSets)
            workout.session.value = null
            assertNull(awaitItem())
        }
    }

    @Test
    fun `a session whose exercises are already deleted has no progress`() = runTest {
        workout.start()
        workout.exercises.value = emptyList()

        assertNull(tracker.current())
    }

    @Test
    fun `extending adds time and repeats add up`() = runTest {
        workout.start()
        workout.log(1, time.epochMillis())
        time.advanceBy(Duration.ofSeconds(80))

        launch { tracker.extendRest("s1") }
        launch { tracker.extendRest("s1") }
        testScheduler.advanceUntilIdle()

        assertEquals(70_000L, remaining())
    }

    @Test
    fun `extending a finished rest restarts it from now`() = runTest {
        workout.start()
        workout.log(1, time.epochMillis())
        time.advanceBy(Duration.ofSeconds(200))

        tracker.extendRest("s1")

        assertEquals(REST_EXTENSION_MILLIS, remaining())
    }

    @Test
    fun `skipping ends this rest and the next set still gets a full one`() = runTest {
        workout.start()
        workout.log(1, time.epochMillis())

        tracker.skipRest("s1")
        assertEquals(0L, remaining())

        time.advanceBy(Duration.ofSeconds(30))
        workout.log(2, time.epochMillis())
        assertEquals(DEFAULT_REST_MILLIS, remaining())
    }

    @Test
    fun `an action for a replaced rest is ignored`() = runTest {
        workout.start()
        workout.log(1, time.epochMillis())
        time.advanceBy(Duration.ofSeconds(1))
        workout.log(2, time.epochMillis())

        tracker.skipRest("s1")
        tracker.extendRest("s1")

        assertEquals(DEFAULT_REST_MILLIS, remaining())
    }

    @Test
    fun `actions without a workout do nothing`() = runTest {
        tracker.skipRest("s1")
        tracker.extendRest("s1")

        assertNull(tracker.current())
    }
}
