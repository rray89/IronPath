package com.example.ironpath.ui.screens.active

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ironpath.data.local.AccountDeletionInProgressException
import com.example.ironpath.data.local.StaleProfileGenerationException
import com.example.ironpath.data.local.entity.ActiveSession
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.SessionExercise
import com.example.ironpath.data.local.entity.SessionSet
import com.example.ironpath.data.local.entity.WorkoutLog
import com.example.ironpath.data.repository.PlanRepository
import com.example.ironpath.data.repository.SessionRepository
import com.example.ironpath.domain.account.ProfileGenerationToken
import com.example.ironpath.domain.identity.IdProvider
import com.example.ironpath.domain.planner.findNextUpcomingWorkout
import com.example.ironpath.domain.planner.findWorkoutScheduledToday
import com.example.ironpath.domain.session.StartPlannedWorkoutUseCase
import com.example.ironpath.domain.session.StartWorkoutResult
import com.example.ironpath.domain.session.WorkoutProgressTracker
import com.example.ironpath.domain.time.TimeProvider
import com.example.ironpath.notification.WorkoutNotificationController
import com.example.ironpath.ui.screens.WorkoutStartUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActiveViewModel
@Inject
constructor(
    private val sessionRepository: SessionRepository,
    private val planRepository: PlanRepository,
    private val startPlannedWorkout: StartPlannedWorkoutUseCase,
    private val timeProvider: TimeProvider,
    private val idProvider: IdProvider,
    private val workoutProgress: WorkoutProgressTracker,
    private val workoutNotification: WorkoutNotificationController,
    private val profileGenerationToken: ProfileGenerationToken? = null,
) : ViewModel() {

    private val activeSession = sessionRepository.observeActiveSession()
    private var finishInProgress = false
    /** Keeps set edits in typing order, and lets them land before the workout is finished. */
    private val sessionWrites = Mutex()
    private val latestEdits = mutableMapOf<Pair<String, SetField>, Int>()
    private var checkedFailureCount = 0
    private val _setSaveState = MutableStateFlow(SetSaveUiState())
    val setSaveState = _setSaveState.asStateFlow()
    private val _startState = MutableStateFlow(WorkoutStartUiState())
    val startState = _startState.asStateFlow()

    private val exercises =
        activeSession.flatMapLatest { session ->
            if (session != null) {
                sessionRepository.observeExercisesForSession(session.id)
            } else {
                flowOf(emptyList())
            }
        }

    private val sets =
        exercises.flatMapLatest { exs ->
            val ids = exs.map { it.id }
            if (ids.isNotEmpty()) {
                sessionRepository.observeSetsForExercises(ids)
            } else {
                flowOf(emptyList())
            }
        }

    // Elapsed timer (seconds since session started)
    private val _elapsedSeconds = MutableStateFlow(0L)
    val elapsedSeconds: StateFlow<Long> = _elapsedSeconds.asStateFlow()

    private val everySecond = flow {
        while (true) {
            emit(Unit)
            delay(1_000)
        }
    }

    /** The running rest, or null when there is none. */
    val rest: StateFlow<RestUiState?> =
        combine(workoutProgress.observe(), everySecond) { progress, _ ->
                progress?.rest?.let { rest ->
                    val remaining = rest.remainingMillis(timeProvider.epochMillis())
                    // Round up, so the timer disappears at 0:00 and not one second early.
                    if (remaining > 0) RestUiState(rest.setId, (remaining + 999) / 1_000) else null
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        profileGenerationToken?.let { token ->
            viewModelScope.launch { runCatching { token.initialize() } }
        }
        // Timer coroutine
        viewModelScope.launch {
            while (isActive) {
                delay(1_000)
                val session = sessionRepository.getActiveSession()
                if (session != null) {
                    _elapsedSeconds.value = (timeProvider.epochMillis() - session.startedAt) / 1_000
                }
            }
        }
    }

    // Determine the tab state: no plan, rest day, or session-related
    private val activePlan = planRepository.observeActivePlan()

    private val planWorkouts =
        activePlan.flatMapLatest { plan ->
            if (plan != null) planRepository.observeWorkoutsForPlan(plan.id)
            else flowOf(emptyList())
        }

    private val todayWorkout =
        planWorkouts.map { workouts -> workouts.findWorkoutScheduledToday(timeProvider.today()) }

    private val nextWorkout =
        planWorkouts.map { workouts -> workouts.findNextUpcomingWorkout(timeProvider.today()) }

    private val sessionState =
        combine(activeSession, exercises, sets) { session, exs, allSets ->
            Triple(session, exs, allSets)
        }

    private val planState =
        combine(activePlan, todayWorkout, nextWorkout) { plan, today, next ->
            Triple(plan, today, next)
        }

    val uiState =
        combine(sessionState, planState) { (session, exs, allSets), (plan, today, next) ->
                when {
                    session != null ->
                        ActiveUiState.InSession(
                            session = session,
                            exercises = exs,
                            sets = allSets,
                        )
                    plan == null -> ActiveUiState.NoPlan
                    today != null -> ActiveUiState.ReadyToStart(today)
                    else ->
                        ActiveUiState.RestDay(
                            nextWorkoutDay = next?.let { dayOfWeekFull(it.dayOfWeek) },
                        )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveUiState.Loading)

    fun startSession(workout: PlannedWorkout) {
        if (_startState.value.isStarting) return
        val expectedProfileGeneration = profileGenerationToken?.current()
        if (profileGenerationToken != null && expectedProfileGeneration == null) {
            _startState.value =
                WorkoutStartUiState(error = "Your profile is still loading. Try again.")
            return
        }
        _startState.value = WorkoutStartUiState(isStarting = true)
        viewModelScope.launch {
            try {
                _startState.value =
                    when (startPlannedWorkout(workout.id, expectedProfileGeneration)) {
                        is StartWorkoutResult.Started -> WorkoutStartUiState()
                        is StartWorkoutResult.ExistingSession ->
                            WorkoutStartUiState(hasExistingSession = true)
                        StartWorkoutResult.NotStartable ->
                            WorkoutStartUiState(
                                error = "This workout is no longer available to start today."
                            )
                    }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _startState.value =
                    WorkoutStartUiState(
                        error = "Could not start this workout. Reopen Active and try again."
                    )
            } finally {
                _startState.value = _startState.value.copy(isStarting = false)
            }
        }
    }

    fun updateSet(setId: String, field: SetField, edit: (SessionSet) -> SessionSet) {
        val expectedProfileGeneration = profileGenerationToken?.current()
        if (profileGenerationToken != null && expectedProfileGeneration == null) return
        val key = setId to field
        val editNumber = (latestEdits[key] ?: 0) + 1
        latestEdits[key] = editNumber
        viewModelScope.launch {
            sessionWrites.withLock {
                try {
                    sessionRepository.updateSet(setId, expectedProfileGeneration, edit)
                    _setSaveState.update { it.copy(unsaved = it.unsaved - key) }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: StaleProfileGenerationException) {
                    // Stale workout edits are discarded after a profile reset.
                } catch (_: AccountDeletionInProgressException) {
                    // The workout is being removed with the account.
                } catch (_: Exception) {
                    // Recorded under the lock, so a waiting finish sees it.
                    // A newer edit of the same field replaces this one, unless a finish may be
                    // waiting ahead of it.
                    if (latestEdits[key] == editNumber || finishInProgress) {
                        _setSaveState.update { it.withFailure(key) }
                    }
                }
            }
        }
    }

    fun nowMillis(): Long = timeProvider.epochMillis()

    fun extendRest() {
        val setId = rest.value?.setId ?: return
        viewModelScope.launch { workoutProgress.extendRest(setId) }
    }

    fun skipRest() {
        val setId = rest.value?.setId ?: return
        viewModelScope.launch { workoutProgress.skipRest(setId) }
    }

    fun onNotificationsTurnedOn() {
        viewModelScope.launch { workoutNotification.refresh() }
    }

    fun addExtraSet(exerciseId: String, currentSetCount: Int) {
        val expectedProfileGeneration = profileGenerationToken?.current()
        if (profileGenerationToken != null && expectedProfileGeneration == null) return
        viewModelScope.launch {
            try {
                sessionRepository.insertSet(
                    SessionSet(
                        id = idProvider.newId(),
                        sessionExerciseId = exerciseId,
                        setNumber = currentSetCount + 1,
                        isExtra = true,
                    ),
                    expectedProfileGeneration,
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Stale workout edits are discarded after a profile reset.
            }
        }
    }

    fun finishWorkout(onComplete: () -> Unit) {
        if (finishInProgress) return
        val expectedProfileGeneration = profileGenerationToken?.current()
        if (profileGenerationToken != null && expectedProfileGeneration == null) return
        finishInProgress = true
        viewModelScope.launch {
            try {
                val session = sessionRepository.getActiveSession() ?: return@launch
                val exs = sessionRepository.getExercisesForSession(session.id)

                val now = timeProvider.epochMillis()
                val durationMinutes = ((now - session.startedAt) / 60_000).toInt()

                val log =
                    WorkoutLog(
                        id = idProvider.newId(),
                        title = session.workoutTitle,
                        sourcePlannedWorkoutId = session.sourcePlannedWorkoutId,
                        startedAt = session.startedAt,
                        completedAt = now,
                        durationMinutes = durationMinutes,
                        exerciseCount = exs.size,
                    )

                sessionWrites.withLock {
                    // After a lost edit, the first tap only points the user to the notice.
                    val saveState = _setSaveState.value
                    if (
                        saveState.hasUnsavedEdits && saveState.failureCount != checkedFailureCount
                    ) {
                        checkedFailureCount = saveState.failureCount
                        return@launch
                    }
                    sessionRepository.completeSession(session.id, log, expectedProfileGeneration)
                }

                _setSaveState.update { it.copy(unsaved = emptySet()) }
                _elapsedSeconds.value = 0
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                return@launch
            } finally {
                finishInProgress = false
            }
            onComplete()
        }
    }
}

/**
 * [failures] counts lost edits per set field, so only that field returns to its stored value.
 * [unsaved] lists the fields whose latest edit is still lost.
 */
data class SetSaveUiState(
    val failures: Map<Pair<String, SetField>, Int> = emptyMap(),
    val unsaved: Set<Pair<String, SetField>> = emptySet(),
) {
    val failureCount: Int
        get() = failures.values.sum()

    val hasUnsavedEdits: Boolean
        get() = unsaved.isNotEmpty()

    fun failuresOf(setId: String, field: SetField): Int = failures[setId to field] ?: 0

    fun withFailure(key: Pair<String, SetField>) =
        SetSaveUiState(failures + (key to (failures[key] ?: 0) + 1), unsaved + key)
}

data class RestUiState(val setId: String, val remainingSeconds: Long)

enum class SetField {
    Weight,
    Reps,
}

sealed interface ActiveUiState {
    data object Loading : ActiveUiState

    data object NoPlan : ActiveUiState

    data class RestDay(val nextWorkoutDay: String?) : ActiveUiState

    data class ReadyToStart(val workout: PlannedWorkout) : ActiveUiState

    data class InSession(
        val session: ActiveSession,
        val exercises: List<SessionExercise>,
        val sets: List<SessionSet>,
    ) : ActiveUiState
}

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
