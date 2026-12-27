package com.example.ironpath.testutil

import com.example.ironpath.data.local.entity.ActiveSession
import com.example.ironpath.data.local.entity.SessionExercise
import com.example.ironpath.data.local.entity.SessionSet
import com.example.ironpath.data.repository.SessionRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow

/** A workout in memory: one exercise with three sets, observed through a mocked repository. */
class WorkoutFlows(startedAt: Long) {
    val session = MutableStateFlow<ActiveSession?>(null)
    val exercises =
        MutableStateFlow(
            listOf(SessionExercise("squat", "session", "Squat", 3, 5, 62.5, orderIndex = 0))
        )
    val sets =
        MutableStateFlow(
            (1..3).map { SessionSet("s$it", "squat", setNumber = it, weightKg = 62.5) }
        )
    val repository =
        mockk<SessionRepository> {
            every { observeActiveSession() } returns session
            every { observeExercisesForSession("session") } returns exercises
            every { observeSetsForExercises(any()) } returns sets
        }

    private val activeSession = ActiveSession("session", "workout", "Push A", startedAt, startedAt)

    fun start() {
        session.value = activeSession
    }

    fun log(setNumber: Int, at: Long) {
        sets.value =
            sets.value.map {
                if (it.setNumber == setNumber) it.copy(reps = 5, completedAt = at) else it
            }
    }
}
