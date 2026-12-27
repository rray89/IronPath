package com.example.ironpath.ui.screens.active

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.example.ironpath.data.local.StaleProfileGenerationException
import com.example.ironpath.data.local.entity.ActiveSession
import com.example.ironpath.data.local.entity.PlannedExercise
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.SessionExercise
import com.example.ironpath.data.local.entity.SessionSet
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.data.local.entity.WorkoutStatus
import com.example.ironpath.data.repository.PlanRepository
import com.example.ironpath.data.repository.SessionRepository
import com.example.ironpath.domain.session.StartPlannedWorkoutUseCase
import com.example.ironpath.domain.session.StartWorkoutResult
import com.example.ironpath.domain.session.WorkoutProgressTracker
import com.example.ironpath.notification.WorkoutNotificationController
import com.example.ironpath.testutil.FakeIdProvider
import com.example.ironpath.testutil.FakeTimeProvider
import com.example.ironpath.util.MainDispatcherRule
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveViewModelTest {

    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private lateinit var sessionRepository: SessionRepository
    private lateinit var planRepository: PlanRepository
    private lateinit var startPlannedWorkout: StartPlannedWorkoutUseCase
    private lateinit var viewModel: ActiveViewModel
    private val timeProvider = FakeTimeProvider()
    private val idProvider = FakeIdProvider()
    private val workoutNotification = mockk<WorkoutNotificationController>(relaxed = true)

    private val activeSessionFlow = MutableStateFlow<ActiveSession?>(null)
    private val activePlanFlow = MutableStateFlow<WeeklyPlan?>(null)
    private val workoutsFlow = MutableStateFlow<List<PlannedWorkout>>(emptyList())

    private val plan =
        WeeklyPlan(
            id = "plan1",
            startDate = "2026-04-14",
            endDate = "2026-04-20",
            createdAt = timeProvider.epochMillis(),
        )

    private val session =
        ActiveSession(
            id = "session1",
            sourcePlannedWorkoutId = "workout1",
            workoutTitle = "Push A",
            startedAt = timeProvider.epochMillis() - 60_000,
            lastUpdatedAt = timeProvider.epochMillis() - 60_000,
        )

    private fun makeWorkout(
        id: String = "workout1",
        dayOfWeek: Int = 1,
        status: WorkoutStatus = WorkoutStatus.Upcoming,
        scheduledDate: String = "2026-04-${13 + dayOfWeek}",
    ) =
        PlannedWorkout(
            id = id,
            weeklyPlanId = "plan1",
            dayOfWeek = dayOfWeek,
            scheduledDate = scheduledDate,
            title = "Workout $id",
            status = status,
        )

    private fun makePlannedExercise(id: String = "ex1", workoutId: String = "workout1") =
        PlannedExercise(
            id = id,
            plannedWorkoutId = workoutId,
            name = "Bench Press",
            sets = 3,
            reps = 10,
            weightKg = 60.0,
            orderIndex = 0,
        )

    private fun makeSessionExercise(id: String = "sex1", sets: Int = 3) =
        SessionExercise(
            id = id,
            activeSessionId = "session1",
            name = "Bench Press",
            plannedSets = sets,
            plannedReps = 10,
            plannedWeightKg = 60.0,
            orderIndex = 0,
        )

    private fun dayOfWeekFull(dow: Int): String =
        when (dow) {
            1 -> "Monday"
            2 -> "Tuesday"
            3 -> "Wednesday"
            4 -> "Thursday"
            5 -> "Friday"
            6 -> "Saturday"
            7 -> "Sunday"
            else -> "?"
        }

    @Before
    fun setUp() {
        sessionRepository = mockk(relaxed = true)
        planRepository = mockk(relaxed = true)
        startPlannedWorkout = mockk(relaxed = true)
        coEvery { startPlannedWorkout(any(), any()) } returns StartWorkoutResult.Started("session1")

        every { sessionRepository.observeActiveSession() } returns activeSessionFlow
        every { sessionRepository.observeExercisesForSession(any()) } returns flowOf(emptyList())
        every { sessionRepository.observeSetsForExercises(any()) } returns flowOf(emptyList())
        every { planRepository.observeActivePlan() } returns activePlanFlow
        every { planRepository.observeWorkoutsForPlan(any()) } returns workoutsFlow
        coEvery { sessionRepository.getActiveSession() } returns null

        viewModel =
            ActiveViewModel(
                sessionRepository,
                planRepository,
                startPlannedWorkout,
                timeProvider,
                idProvider,
                WorkoutProgressTracker(sessionRepository, timeProvider),
                workoutNotification,
            )
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        clearAllMocks()
        unmockkAll()
    }

    /**
     * Runs the test block and then cancels the ViewModel's scope before runTest drains virtual
     * time. Required because ActiveViewModel has an infinite timer loop (delay + while(isActive));
     * without cancellation, runTest's post-block advanceUntilIdle() would spin it forever and OOM.
     */
    private fun runTestCancelling(block: suspend TestScope.() -> Unit) = runTest {
        try {
            block()
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    // -- rest timer --

    private fun startRest() {
        val exercise = makeSessionExercise(sets = 2)
        every { sessionRepository.observeExercisesForSession(any()) } returns
            flowOf(listOf(exercise))
        every { sessionRepository.observeSetsForExercises(any()) } returns
            flowOf(
                listOf(
                    SessionSet("set1", exercise.id, 1, 10, 60.0, false, timeProvider.epochMillis()),
                    SessionSet("set2", exercise.id, 2, weightKg = 60.0),
                )
            )
        activeSessionFlow.value = session
    }

    @Test
    fun `rest counts down in whole seconds and disappears at zero`() = runTestCancelling {
        viewModel.rest.test {
            assertEquals(null, awaitItem())
            startRest()
            assertEquals(RestUiState("set1", 90), awaitItem())
            timeProvider.advanceBy(Duration.ofMillis(89_500))
            assertEquals(RestUiState("set1", 1), awaitItem())
            timeProvider.advanceBy(Duration.ofMillis(500))
            assertEquals(null, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `rest can be extended and skipped`() = runTestCancelling {
        // Without a rest both actions do nothing.
        viewModel.extendRest()
        viewModel.skipRest()
        viewModel.rest.test {
            assertEquals(null, awaitItem())
            startRest()
            assertEquals(90L, awaitItem()?.remainingSeconds)
            viewModel.extendRest()
            assertEquals(120L, awaitItem()?.remainingSeconds)
            viewModel.skipRest()
            assertEquals(null, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `turning notifications on shows the workout at once`() = runTestCancelling {
        viewModel.onNotificationsTurnedOn()

        coVerify(exactly = 1) { workoutNotification.refresh() }
    }

    // -- uiState transitions --

    @Test
    fun `uiState emits NoPlan when no active plan and no session`() = runTestCancelling {
        viewModel.uiState.test {
            var state = awaitItem()
            while (state !is ActiveUiState.NoPlan) state = awaitItem()
            assertEquals(ActiveUiState.NoPlan, state)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `uiState emits InSession when active session is present`() = runTestCancelling {
        viewModel.uiState.test {
            awaitItem() // Loading
            activeSessionFlow.value = session
            var state = awaitItem()
            while (state !is ActiveUiState.InSession) state = awaitItem()
            assertEquals(session, state.session)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `uiState emits ReadyToStart when plan has today workout and no active session`() =
        runTestCancelling {
            val today = timeProvider.today()
            val todayWorkout =
                makeWorkout(
                    dayOfWeek = today.dayOfWeek.value,
                    status = WorkoutStatus.Upcoming,
                    scheduledDate = today.toString(),
                )

            viewModel.uiState.test {
                awaitItem() // Loading
                activePlanFlow.value = plan
                workoutsFlow.value = listOf(todayWorkout)
                var state = awaitItem()
                while (state !is ActiveUiState.ReadyToStart) state = awaitItem()
                assertEquals(todayWorkout, state.workout)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `uiState emits RestDay when same-weekday workout is scheduled in the future`() =
        runTestCancelling {
            val nextWeekSameDay = timeProvider.today().plusWeeks(1)
            val futureWorkout =
                makeWorkout(
                    dayOfWeek = nextWeekSameDay.dayOfWeek.value,
                    status = WorkoutStatus.Upcoming,
                    scheduledDate = nextWeekSameDay.toString(),
                )

            viewModel.uiState.test {
                awaitItem() // Loading
                activePlanFlow.value = plan
                workoutsFlow.value = listOf(futureWorkout)
                var state = awaitItem()
                while (state !is ActiveUiState.RestDay || state.nextWorkoutDay == null) {
                    state = awaitItem()
                }
                assertEquals(
                    dayOfWeekFull(nextWeekSameDay.dayOfWeek.value),
                    state.nextWorkoutDay,
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `uiState emits RestDay when plan exists but no workout for today`() = runTestCancelling {
        val todayDow = timeProvider.today().dayOfWeek.value
        val otherDow = if (todayDow == 1) 2 else 1
        val otherWorkout = makeWorkout(dayOfWeek = otherDow, status = WorkoutStatus.Upcoming)

        viewModel.uiState.test {
            awaitItem() // Loading
            activePlanFlow.value = plan
            workoutsFlow.value = listOf(otherWorkout)
            var state = awaitItem()
            while (state !is ActiveUiState.RestDay) state = awaitItem()
            assertEquals(ActiveUiState.RestDay(nextWorkoutDay = null), state)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // -- startSession --

    @Test
    fun `startSession delegates to shared planned workout starter`() = runTestCancelling {
        val workout = makeWorkout()

        viewModel.startSession(workout)

        coVerify(exactly = 1) { startPlannedWorkout(workout.id) }
    }

    @Test
    fun `start ignores duplicate taps exposes busy and preserves existing result`() =
        runTestCancelling {
            val gate = CompletableDeferred<Unit>()
            coEvery { startPlannedWorkout(any(), any()) } coAnswers
                {
                    gate.await()
                    StartWorkoutResult.ExistingSession("old")
                }
            viewModel.startSession(makeWorkout())
            assertTrue(viewModel.startState.value.isStarting)
            viewModel.startSession(makeWorkout())
            coVerify(exactly = 1) { startPlannedWorkout(any(), any()) }
            gate.complete(Unit)
            mainDispatcherRule.testDispatcher.scheduler.runCurrent()
            assertFalse(viewModel.startState.value.isStarting)
            assertTrue(viewModel.startState.value.hasExistingSession)
        }

    @Test
    fun `start failure and stale source show recoverable feedback then allow retry`() =
        runTestCancelling {
            coEvery { startPlannedWorkout(any(), any()) } throws IllegalStateException("failed")
            viewModel.startSession(makeWorkout())
            assertTrue(viewModel.startState.value.error!!.contains("Could not start"))
            coEvery { startPlannedWorkout(any(), any()) } returns StartWorkoutResult.NotStartable
            viewModel.startSession(makeWorkout())
            assertTrue(viewModel.startState.value.error!!.contains("no longer available"))
            coEvery { startPlannedWorkout(any(), any()) } returns StartWorkoutResult.Started("new")
            viewModel.startSession(makeWorkout())
            assertEquals(null, viewModel.startState.value.error)
            assertFalse(viewModel.startState.value.isStarting)
        }

    // -- updateSet --

    @Test
    fun `updateSet delegates to sessionRepository`() = runTestCancelling {
        val edit = { set: SessionSet -> set.copy(reps = 10) }

        viewModel.updateSet("set1", SetField.Reps, edit)

        coVerify(exactly = 1) { sessionRepository.updateSet("set1", null, edit) }
    }

    @Test
    fun `set edits are written in order and finish waits for them`() = runTestCancelling {
        val first = { set: SessionSet -> set.copy(weightKg = 62.0) }
        val second = { set: SessionSet -> set.copy(weightKg = 62.5) }
        val gate = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        coEvery { sessionRepository.updateSet("set1", null, first) } coAnswers
            {
                gate.await()
                calls += "first"
            }
        coEvery { sessionRepository.updateSet("set1", null, second) } coAnswers
            {
                calls += "second"
            }
        coEvery { sessionRepository.getActiveSession() } returns session
        coEvery { sessionRepository.getExercisesForSession(any()) } returns emptyList()
        coEvery { sessionRepository.completeSession(any(), any()) } coAnswers { calls += "finish" }

        viewModel.updateSet("set1", SetField.Weight, first)
        viewModel.updateSet("set1", SetField.Weight, second)
        viewModel.finishWorkout {}
        gate.complete(Unit)

        assertEquals(listOf("first", "second", "finish"), calls)
    }

    @Test
    fun `failed set edit is reported and stops the finish that followed it`() = runTestCancelling {
        val gate = CompletableDeferred<Unit>()
        coEvery { sessionRepository.updateSet("set1", null, any()) } coAnswers
            {
                gate.await()
                throw IllegalStateException("disk full")
            }
        coEvery { sessionRepository.getActiveSession() } returns session
        coEvery { sessionRepository.getExercisesForSession(any()) } returns emptyList()
        var finished = 0

        viewModel.updateSet("set1", SetField.Weight) { it.copy(weightKg = 62.5) }
        viewModel.finishWorkout { finished++ }
        gate.complete(Unit)

        assertEquals(1, viewModel.setSaveState.value.failureCount)
        assertTrue(viewModel.setSaveState.value.hasUnsavedEdits)
        coVerify(exactly = 0) { sessionRepository.completeSession(any(), any()) }
        assertEquals(0, finished)

        // The user has now seen the problem, so a corrected edit and a new finish go through.
        coEvery { sessionRepository.updateSet("set1", null, any()) } returns Unit
        viewModel.updateSet("set1", SetField.Weight) { it.copy(weightKg = 62.5) }
        assertFalse(viewModel.setSaveState.value.hasUnsavedEdits)
        viewModel.finishWorkout { finished++ }
        assertEquals(1, finished)
    }

    @Test
    fun `saving reps keeps the notice for a lost weight and the next finish waits`() =
        runTestCancelling {
            coEvery { sessionRepository.updateSet("set1", null, any()) } throws
                IllegalStateException("disk full")
            coEvery { sessionRepository.getActiveSession() } returns session
            coEvery { sessionRepository.getExercisesForSession(any()) } returns emptyList()
            viewModel.updateSet("set1", SetField.Weight) { it.copy(weightKg = 62.5) }
            coEvery { sessionRepository.updateSet("set1", null, any()) } returns Unit
            viewModel.updateSet("set1", SetField.Reps) { it.copy(reps = 5) }

            assertEquals(
                setOf("set1" to SetField.Weight),
                viewModel.setSaveState.value.unsaved,
            )
            viewModel.finishWorkout {}
            coVerify(exactly = 0) { sessionRepository.completeSession(any(), any()) }
        }

    @Test
    fun `lost keystroke is not reported when a newer edit of the field saves`() =
        runTestCancelling {
            val gate = CompletableDeferred<Unit>()
            val first = { set: SessionSet -> set.copy(weightKg = 6.0) }
            val second = { set: SessionSet -> set.copy(weightKg = 62.0) }
            coEvery { sessionRepository.updateSet("set1", null, first) } coAnswers
                {
                    gate.await()
                    throw IllegalStateException("busy")
                }
            coEvery { sessionRepository.updateSet("set1", null, second) } returns Unit

            viewModel.updateSet("set1", SetField.Weight, first)
            viewModel.updateSet("set1", SetField.Weight, second)
            gate.complete(Unit)

            assertEquals(SetSaveUiState(), viewModel.setSaveState.value)
        }

    @Test
    fun `edit typed after finish does not hide an earlier failure from it`() = runTestCancelling {
        val gate = CompletableDeferred<Unit>()
        val first = { set: SessionSet -> set.copy(weightKg = 62.0) }
        val second = { set: SessionSet -> set.copy(weightKg = 62.5) }
        coEvery { sessionRepository.updateSet("set1", null, first) } coAnswers
            {
                gate.await()
                throw IllegalStateException("busy")
            }
        coEvery { sessionRepository.updateSet("set1", null, second) } returns Unit
        coEvery { sessionRepository.getActiveSession() } returns session
        coEvery { sessionRepository.getExercisesForSession(any()) } returns emptyList()

        viewModel.updateSet("set1", SetField.Weight, first)
        viewModel.finishWorkout {}
        viewModel.updateSet("set1", SetField.Weight, second)
        gate.complete(Unit)

        coVerify(exactly = 0) { sessionRepository.completeSession(any(), any()) }
        coVerify(exactly = 1) { sessionRepository.updateSet("set1", null, second) }
    }

    @Test
    fun `finishing clears a failure so the next workout starts clean`() = runTestCancelling {
        coEvery { sessionRepository.updateSet("set1", null, any()) } throws
            IllegalStateException("disk full")
        coEvery { sessionRepository.getActiveSession() } returns session
        coEvery { sessionRepository.getExercisesForSession(any()) } returns emptyList()
        viewModel.updateSet("set1", SetField.Weight) { it.copy(weightKg = 62.5) }
        assertTrue(viewModel.setSaveState.value.hasUnsavedEdits)

        viewModel.finishWorkout {}
        assertTrue(viewModel.setSaveState.value.hasUnsavedEdits)
        viewModel.finishWorkout {}

        assertFalse(viewModel.setSaveState.value.hasUnsavedEdits)
    }

    @Test
    fun `set edit discarded by a profile reset is not reported as a failure`() = runTestCancelling {
        coEvery { sessionRepository.updateSet("set1", null, any()) } throws
            StaleProfileGenerationException()

        viewModel.updateSet("set1", SetField.Weight) { it.copy(weightKg = 62.5) }

        assertEquals(SetSaveUiState(), viewModel.setSaveState.value)
    }

    // -- addExtraSet --

    @Test
    fun `addExtraSet inserts SessionSet with isExtra true and incremented setNumber`() =
        runTestCancelling {
            val capturedSet = slot<SessionSet>()
            coEvery { sessionRepository.insertSet(capture(capturedSet)) } returns Unit

            viewModel.addExtraSet("sex1", currentSetCount = 3)

            assertTrue(capturedSet.captured.isExtra)
            assertEquals(4, capturedSet.captured.setNumber)
            assertEquals("sex1", capturedSet.captured.sessionExerciseId)
        }

    // -- finishWorkout --

    @Test
    fun `finishWorkout calls completeSession with log containing correct title and duration`() =
        runTestCancelling {
            val startedAt = timeProvider.epochMillis() - 120_000
            val activeSession = session.copy(startedAt = startedAt, lastUpdatedAt = startedAt)

            coEvery { sessionRepository.getActiveSession() } returns activeSession
            coEvery { sessionRepository.getExercisesForSession(any()) } returns
                listOf(makeSessionExercise())
            var callbackInvoked = false
            viewModel.finishWorkout { callbackInvoked = true }

            coVerify {
                sessionRepository.completeSession(
                    activeSession.id,
                    match { log ->
                        log.id == "test-id-1" &&
                            log.title == "Push A" &&
                            log.completedAt == timeProvider.epochMillis() &&
                            log.durationMinutes == 2 &&
                            log.exerciseCount == 1
                    },
                )
            }
            assertTrue(callbackInvoked)
        }

    @Test
    fun `finishWorkout delegates completion without a second plan mutation`() = runTestCancelling {
        val workout = makeWorkout()
        coEvery { sessionRepository.getActiveSession() } returns session
        coEvery { sessionRepository.getExercisesForSession(any()) } returns
            listOf(makeSessionExercise())
        coEvery { planRepository.getWorkoutById("workout1") } returns workout

        viewModel.finishWorkout {}

        coVerify(exactly = 1) { sessionRepository.completeSession(any(), any()) }
        coVerify(exactly = 0) { planRepository.getWorkoutById(any()) }
        coVerify(exactly = 0) { planRepository.updateWorkout(any()) }
    }

    @Test
    fun `finishWorkout resets elapsedSeconds to 0`() = runTestCancelling {
        coEvery { sessionRepository.getActiveSession() } returns session
        coEvery { sessionRepository.getExercisesForSession(any()) } returns emptyList()
        viewModel.finishWorkout {}

        assertEquals(0L, viewModel.elapsedSeconds.value)
    }

    @Test
    fun `finishWorkout does nothing when no active session`() = runTestCancelling {
        coEvery { sessionRepository.getActiveSession() } returns null

        viewModel.finishWorkout {}

        coVerify(exactly = 0) { sessionRepository.completeSession(any(), any()) }
    }

    @Test
    fun `finishWorkout ignores second request while completion is in progress`() =
        runTestCancelling {
            val completionGate = CompletableDeferred<Unit>()
            coEvery { sessionRepository.getActiveSession() } returns session
            coEvery { sessionRepository.getExercisesForSession(any()) } returns
                listOf(makeSessionExercise())
            coEvery { sessionRepository.completeSession(any(), any()) } coAnswers
                {
                    completionGate.await()
                }

            viewModel.finishWorkout {}
            viewModel.finishWorkout {}

            coVerify(exactly = 1) { sessionRepository.completeSession(any(), any()) }
            completionGate.complete(Unit)
        }

    @Test
    fun `finishWorkout does not invoke callback when repository completion fails`() =
        runTestCancelling {
            coEvery { sessionRepository.getActiveSession() } returns session
            coEvery { sessionRepository.getExercisesForSession(any()) } returns
                listOf(makeSessionExercise())
            coEvery { sessionRepository.completeSession(any(), any()) } throws
                IllegalStateException("database unavailable")
            var callbackInvoked = false

            viewModel.finishWorkout { callbackInvoked = true }

            assertFalse(callbackInvoked)
        }

    @Test
    fun `finishWorkout allows successful retry after repository completion fails`() =
        runTestCancelling {
            var attempts = 0
            coEvery { sessionRepository.getActiveSession() } returns session
            coEvery { sessionRepository.getExercisesForSession(any()) } returns
                listOf(makeSessionExercise())
            coEvery { sessionRepository.completeSession(any(), any()) } coAnswers
                {
                    attempts++
                    if (attempts == 1) throw IllegalStateException("database unavailable")
                }
            var callbacks = 0

            viewModel.finishWorkout { callbacks++ }
            viewModel.finishWorkout { callbacks++ }

            coVerify(exactly = 2) { sessionRepository.completeSession(any(), any()) }
            assertEquals(1, callbacks)
        }

    @Test
    fun `elapsed timer uses injected time`() = runTestCancelling {
        coEvery { sessionRepository.getActiveSession() } returns session

        timeProvider.advanceBy(Duration.ofSeconds(5))
        mainDispatcherRule.testDispatcher.scheduler.advanceTimeBy(1_000)
        mainDispatcherRule.testDispatcher.scheduler.runCurrent()

        assertEquals(65L, viewModel.elapsedSeconds.value)
    }
}
