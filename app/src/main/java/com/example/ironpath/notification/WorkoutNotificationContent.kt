package com.example.ironpath.notification

import com.example.ironpath.domain.session.WorkoutProgress
import com.example.ironpath.ui.components.weightNumberText

internal const val WORKOUT_NOTIFICATION_LIFETIME_MILLIS = 3 * 60 * 60 * 1_000L

/** What the notification says, without any Android types. */
data class WorkoutNotificationContent(
    val sessionId: String,
    val title: String,
    val text: String,
    /** Present only during a rest. The system counts down to its end without the app running. */
    val rest: RestCountdown?,
    /** Status bar chip text. Null during a rest, because it would hide the countdown there. */
    val chipText: String?,
    val loggedSets: Int,
    val setsPerExercise: List<Int>,
    /** The system removes the notification after this time, even if the app is gone. */
    val timeoutMillis: Long,
)

data class RestCountdown(val setId: String, val endsAt: Long)

/** Returns null for a workout that was left open too long to still be in progress. */
internal fun workoutNotificationContent(
    progress: WorkoutProgress,
    now: Long,
): WorkoutNotificationContent? {
    val timeout =
        (progress.lastActivityAt + WORKOUT_NOTIFICATION_LIFETIME_MILLIS - now).coerceAtMost(
            WORKOUT_NOTIFICATION_LIFETIME_MILLIS
        )
    if (timeout <= 0) return null
    val next = progress.nextSet
    val rest = progress.rest?.takeIf { it.remainingMillis(now) > 0 }
    // An exact alarm can be refused, so this text must also be true after the rest ends.
    return WorkoutNotificationContent(
        sessionId = progress.sessionId,
        title =
            next?.let { "Next: ${it.exerciseName}, set ${it.setNumber} of ${it.setCount}" }
                ?: "All sets logged",
        text =
            next?.let {
                "Target ${it.targetReps} reps @ ${weightNumberText(it.targetWeightKg)} kg · " +
                    "${progress.loggedSets} of ${progress.totalSets} sets logged"
            } ?: "Open IronPath to complete your workout.",
        rest = rest?.let { RestCountdown(it.setId, it.endsAt) },
        chipText = if (rest == null) "${progress.loggedSets}/${progress.totalSets}" else null,
        loggedSets = progress.loggedSets,
        setsPerExercise = progress.setsPerExercise,
        timeoutMillis = timeout,
    )
}
