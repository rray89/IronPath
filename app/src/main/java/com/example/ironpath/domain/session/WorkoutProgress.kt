package com.example.ironpath.domain.session

import com.example.ironpath.data.local.entity.ActiveSession
import com.example.ironpath.data.local.entity.SessionExercise
import com.example.ironpath.data.local.entity.SessionSet

const val DEFAULT_REST_MILLIS = 90_000L
const val REST_EXTENSION_MILLIS = 30_000L

/** Where the person is in the workout, calculated from stored sets. */
data class WorkoutProgress(
    val sessionId: String,
    /** Null when every set is logged. */
    val nextSet: NextSet?,
    /** The rest after the latest logged set. It stays here after it ends, so it can be extended. */
    val rest: Rest?,
    val loggedSets: Int,
    val setsPerExercise: List<Int>,
    val lastActivityAt: Long,
) {
    val totalSets: Int
        get() = setsPerExercise.sum()
}

data class NextSet(
    val exerciseName: String,
    val exerciseNumber: Int,
    val setNumber: Int,
    val setCount: Int,
    val targetReps: Int,
    val targetWeightKg: Double,
)

data class Rest(val setId: String, val startedAt: Long, val endsAt: Long) {
    /** Zero when the rest is over, or when the clock was moved back to before it started. */
    fun remainingMillis(now: Long): Long =
        if (now < startedAt) 0L else (endsAt - now).coerceAtLeast(0L)
}

/** A skipped or extended rest. It applies only to the completion that started that rest. */
internal data class RestAdjustment(val setId: String, val startedAt: Long, val endsAt: Long)

internal fun workoutProgress(
    session: ActiveSession,
    exercises: List<SessionExercise>,
    sets: List<SessionSet>,
    adjustment: RestAdjustment?,
): WorkoutProgress? {
    val setsByExercise =
        exercises
            .sortedBy { it.orderIndex }
            .map { exercise ->
                exercise to
                    sets.filter { it.sessionExerciseId == exercise.id }.sortedBy { it.setNumber }
            }
    val ordered = setsByExercise.flatMap { it.second }
    if (ordered.isEmpty()) return null

    val lastLogged = ordered.filter { it.completedAt != null }.maxByOrNull { it.completedAt ?: 0L }
    // People change the order when equipment is busy, so continue from the latest set.
    val next =
        ordered.drop(ordered.indexOf(lastLogged) + 1).firstOrNull { it.completedAt == null }
            ?: ordered.firstOrNull { it.completedAt == null }

    val nextSet =
        next?.let {
            val exerciseIndex = setsByExercise.indexOfFirst { (_, own) -> it in own }
            val (exercise, own) = setsByExercise[exerciseIndex]
            NextSet(
                exerciseName = exercise.name,
                exerciseNumber = exerciseIndex + 1,
                setNumber = it.setNumber,
                setCount = own.size,
                targetReps = exercise.plannedReps,
                targetWeightKg = exercise.plannedWeightKg,
            )
        }
    val restStartedAt = lastLogged?.completedAt
    val rest =
        if (nextSet == null || lastLogged == null || restStartedAt == null) {
            null
        } else {
            val adjustedEnd =
                adjustment
                    ?.takeIf { it.setId == lastLogged.id && it.startedAt == restStartedAt }
                    ?.endsAt
            Rest(lastLogged.id, restStartedAt, adjustedEnd ?: (restStartedAt + DEFAULT_REST_MILLIS))
        }

    return WorkoutProgress(
        sessionId = session.id,
        nextSet = nextSet,
        rest = rest,
        loggedSets = ordered.count { it.completedAt != null },
        setsPerExercise = setsByExercise.map { it.second.size }.filter { it > 0 },
        lastActivityAt = maxOf(session.startedAt, restStartedAt ?: session.startedAt),
    )
}
