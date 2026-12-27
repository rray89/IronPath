package com.example.ironpath.notification

import com.example.ironpath.domain.session.WorkoutProgressTracker
import com.example.ironpath.testutil.FakeTimeProvider
import com.example.ironpath.testutil.WorkoutFlows
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutNotificationControllerTest {
    private val time = FakeTimeProvider()
    private val workout = WorkoutFlows(time.epochMillis())
    private val presenter = FakePresenter()
    private val dismissed = FakeDismissedWorkouts()
    private val controller =
        WorkoutNotificationController(
            WorkoutProgressTracker(workout.repository, time),
            presenter,
            dismissed,
            time,
        )

    @Test
    fun `shows the next set, then the rest, then removes a completed workout`() = runTest {
        backgroundScope.launch { controller.run() }
        runCurrent()
        assertNull(presenter.shown)

        workout.start()
        runCurrent()
        assertEquals("Next: Squat, set 1 of 3", presenter.shown?.title)
        assertEquals("Target 5 reps @ 62.5 kg · 0 of 3 sets logged", presenter.shown?.text)
        assertEquals("0/3", presenter.shown?.chipText)
        assertNull(presenter.shown?.rest)

        workout.log(1, time.epochMillis())
        runCurrent()
        assertEquals("Next: Squat, set 2 of 3", presenter.shown?.title)
        assertEquals(
            RestCountdown("s1", time.epochMillis() + 90_000),
            presenter.shown?.rest,
        )
        assertNull(presenter.shown?.chipText)

        workout.session.value = null
        runCurrent()
        assertNull(presenter.shown)
    }

    @Test
    fun `replaces the countdown once when the rest ends`() = runTest {
        workout.start()
        workout.log(1, time.epochMillis())
        backgroundScope.launch { controller.run() }
        runCurrent()
        assertEquals(1, presenter.posts)

        time.advanceBy(Duration.ofSeconds(90))
        advanceTimeBy(90_001)

        assertNull(presenter.shown?.rest)
        assertEquals("1/3", presenter.shown?.chipText)
        assertEquals(2, presenter.posts)
    }

    @Test
    fun `asks to complete the workout when every set is logged`() = runTest {
        workout.start()
        (1..3).forEach { workout.log(it, time.epochMillis()) }

        controller.refresh()

        assertEquals("All sets logged", presenter.shown?.title)
        assertNull(presenter.shown?.rest)
        assertEquals("3/3", presenter.shown?.chipText)
    }

    @Test
    fun `actions change the shown rest even when nothing is following the workout`() = runTest {
        workout.start()
        workout.log(1, time.epochMillis())

        controller.extendRest("s1")
        assertEquals(time.epochMillis() + 120_000, presenter.shown?.rest?.endsAt)

        controller.skipRest("s1")
        assertNull(presenter.shown?.rest)
    }

    @Test
    fun `an action after completion does not bring the notification back`() = runTest {
        workout.start()
        workout.log(1, time.epochMillis())
        controller.refresh()
        workout.session.value = null

        controller.extendRest("s1")

        assertNull(presenter.shown)
    }

    @Test
    fun `a dismissed workout stays hidden and the next workout is shown`() = runTest {
        workout.start()
        controller.refresh()
        presenter.shown = null
        controller.onDismissed("session")

        workout.log(1, time.epochMillis())
        controller.refresh()
        assertNull(presenter.shown)

        dismissed.sessionId = "earlier-session"
        controller.refresh()
        assertEquals("session", presenter.shown?.sessionId)
    }

    @Test
    fun `posts nothing without permission and appears after it is granted`() = runTest {
        presenter.allowed = false
        workout.start()
        controller.refresh()
        assertNull(presenter.shown)

        presenter.allowed = true
        controller.refresh()
        assertEquals("session", presenter.shown?.sessionId)
    }

    @Test
    fun `a workout left open expires three hours after the last activity`() = runTest {
        workout.start()
        time.advanceBy(Duration.ofHours(2))
        workout.log(1, time.epochMillis())
        time.advanceBy(Duration.ofHours(3).minusMillis(1))
        controller.refresh()
        assertEquals(1L, presenter.shown?.timeoutMillis)

        time.advanceBy(Duration.ofMillis(1))
        controller.refresh()
        assertNull(presenter.shown)
    }

    @Test
    fun `a clock moved back never extends the lifetime`() = runTest {
        workout.start()
        time.advanceBy(Duration.ofHours(-5))

        controller.refresh()

        assertEquals(WORKOUT_NOTIFICATION_LIFETIME_MILLIS, presenter.shown?.timeoutMillis)
    }

    @Test
    fun `clear removes the notification`() = runTest {
        workout.start()
        controller.refresh()

        controller.clear()

        assertNull(presenter.shown)
    }

    private class FakePresenter : WorkoutNotificationPresenter {
        var allowed = true
        var shown: WorkoutNotificationContent? = null
        var posts = 0

        override fun canPost() = allowed

        override fun post(content: WorkoutNotificationContent) {
            shown = content
            posts++
        }

        override fun cancel() {
            shown = null
        }
    }

    private class FakeDismissedWorkouts : DismissedWorkoutStore {
        var sessionId: String? = null

        override fun isDismissed(sessionId: String) = this.sessionId == sessionId

        override fun markDismissed(sessionId: String) {
            this.sessionId = sessionId
        }
    }
}
