package com.example.ironpath.notification

import com.example.ironpath.domain.session.WorkoutProgressTracker
import com.example.ironpath.domain.time.TimeProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface WorkoutNotificationPresenter {
    fun canPost(): Boolean

    fun post(content: WorkoutNotificationContent)

    fun cancel()
}

/** Remembers a swiped-away workout notification, so it does not come back. */
interface DismissedWorkoutStore {
    fun isDismissed(sessionId: String): Boolean

    fun markDismissed(sessionId: String)
}

@Singleton
class WorkoutNotificationController
@Inject
constructor(
    private val tracker: WorkoutProgressTracker,
    private val presenter: WorkoutNotificationPresenter,
    private val dismissedWorkouts: DismissedWorkoutStore,
    private val timeProvider: TimeProvider,
) {
    private val rendering = Mutex()

    /** Follows the workout until cancelled. */
    suspend fun run() {
        tracker.observe().collectLatest { progress ->
            refresh()
            val remaining = progress?.rest?.remainingMillis(timeProvider.epochMillis()) ?: 0L
            if (remaining > 0) {
                // Best effort: Android can freeze the app here. The posted text allows for that.
                delay(remaining)
                refresh()
            }
        }
    }

    /**
     * Shows the state as stored now. Reading it under the lock means a late notification action
     * cannot bring back a workout that has just been completed.
     */
    suspend fun refresh() {
        rendering.withLock {
            val content =
                tracker
                    .current()
                    ?.takeUnless { dismissedWorkouts.isDismissed(it.sessionId) }
                    ?.let { workoutNotificationContent(it, timeProvider.epochMillis()) }
            when {
                content == null -> presenter.cancel()
                presenter.canPost() -> presenter.post(content)
            }
        }
    }

    suspend fun clear() = rendering.withLock { presenter.cancel() }

    suspend fun skipRest(setId: String) {
        tracker.skipRest(setId)
        refresh()
    }

    suspend fun extendRest(setId: String) {
        tracker.extendRest(setId)
        refresh()
    }

    fun onDismissed(sessionId: String) = dismissedWorkouts.markDismissed(sessionId)
}
