package com.example.ironpath.domain.session

import com.example.ironpath.data.repository.SessionRepository
import com.example.ironpath.domain.time.TimeProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The one source of workout progress and rest for both the Active screen and the notification. */
@Singleton
class WorkoutProgressTracker
@Inject
constructor(
    private val sessionRepository: SessionRepository,
    private val timeProvider: TimeProvider,
) {
    private val adjustment = MutableStateFlow<RestAdjustment?>(null)
    private val adjusting = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<WorkoutProgress?> =
        sessionRepository
            .observeActiveSession()
            .flatMapLatest { session ->
                if (session == null) return@flatMapLatest flowOf(null)
                sessionRepository.observeExercisesForSession(session.id).flatMapLatest { exercises
                    ->
                    if (exercises.isEmpty()) return@flatMapLatest flowOf(null)
                    combine(
                        sessionRepository.observeSetsForExercises(exercises.map { it.id }),
                        adjustment,
                    ) { sets, currentAdjustment ->
                        workoutProgress(session, exercises, sets, currentAdjustment)
                    }
                }
            }
            .distinctUntilChanged()

    suspend fun current(): WorkoutProgress? = observe().first()

    /** Adds time to the rest after [setId]. A rest that is already over restarts from now. */
    suspend fun extendRest(setId: String) =
        adjustRest(setId) { rest, now -> maxOf(rest.endsAt, now) + REST_EXTENSION_MILLIS }

    suspend fun skipRest(setId: String) = adjustRest(setId) { rest, now -> minOf(rest.endsAt, now) }

    /** Ignores a request for a rest that a newer set has replaced. */
    private suspend fun adjustRest(setId: String, newEnd: (Rest, Long) -> Long) {
        adjusting.withLock {
            val rest = current()?.rest?.takeIf { it.setId == setId } ?: return
            adjustment.value =
                RestAdjustment(
                    setId = rest.setId,
                    startedAt = rest.startedAt,
                    endsAt = newEnd(rest, timeProvider.epochMillis()),
                )
        }
    }
}
