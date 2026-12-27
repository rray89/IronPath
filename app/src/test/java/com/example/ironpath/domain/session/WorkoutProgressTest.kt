package com.example.ironpath.domain.session

import com.example.ironpath.data.local.entity.ActiveSession
import com.example.ironpath.data.local.entity.SessionExercise
import com.example.ironpath.data.local.entity.SessionSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutProgressTest {
    private val session = ActiveSession("session", "workout", "Push A", START, START)
    private val squat = SessionExercise("squat", "session", "Squat", 2, 5, 100.0, 0)
    private val bench = SessionExercise("bench", "session", "Bench Press", 2, 8, 62.5, 1)

    private fun set(id: String, exercise: SessionExercise, number: Int, completedAt: Long? = null) =
        SessionSet(
            id = id,
            sessionExerciseId = exercise.id,
            setNumber = number,
            reps = completedAt?.let { 5 },
            weightKg = 100.0,
            completedAt = completedAt,
        )

    private fun progress(
        vararg sets: SessionSet,
        adjustment: RestAdjustment? = null,
    ) = workoutProgress(session, listOf(bench, squat), sets.toList(), adjustment)

    @Test
    fun `a new workout points to the first set of the first exercise without a rest`() {
        val result =
            progress(
                set("b1", bench, 1),
                set("s2", squat, 2),
                set("s1", squat, 1),
            )!!

        assertEquals(NextSet("Squat", 1, 1, 2, 5, 100.0), result.nextSet)
        assertNull(result.rest)
        assertEquals(0, result.loggedSets)
        assertEquals(listOf(2, 1), result.setsPerExercise)
        assertEquals(3, result.totalSets)
        assertEquals(START, result.lastActivityAt)
    }

    @Test
    fun `logging a set starts a rest from its completion time`() {
        val result = progress(set("s1", squat, 1, NOW), set("s2", squat, 2), set("b1", bench, 1))!!

        assertEquals(Rest("s1", NOW, NOW + DEFAULT_REST_MILLIS), result.rest)
        assertEquals(2, result.nextSet?.setNumber)
        assertEquals(1, result.loggedSets)
        assertEquals(NOW, result.lastActivityAt)
    }

    @Test
    fun `next set continues from the exercise logged last, then returns to skipped sets`() {
        val outOfOrder =
            progress(
                set("s1", squat, 1),
                set("b1", bench, 1, NOW),
                set("b2", bench, 2),
            )!!
        assertEquals("Bench Press", outOfOrder.nextSet?.exerciseName)
        assertEquals(2, outOfOrder.nextSet?.setNumber)

        val benchDone =
            progress(
                set("s1", squat, 1),
                set("b1", bench, 1, NOW),
                set("b2", bench, 2, NOW + 1),
            )!!
        assertEquals("Squat", benchDone.nextSet?.exerciseName)
        assertEquals("b2", benchDone.rest?.setId)
    }

    @Test
    fun `the latest completion wins over position`() {
        val result =
            progress(
                set("s1", squat, 1, NOW + 5),
                set("s2", squat, 2),
                set("b1", bench, 1, NOW),
                set("b2", bench, 2),
            )!!

        assertEquals("s1", result.rest?.setId)
        assertEquals("Squat", result.nextSet?.exerciseName)
    }

    @Test
    fun `there is no next set or rest when every set is logged`() {
        val result = progress(set("s1", squat, 1, NOW), set("b1", bench, 1, NOW + 1))!!

        assertNull(result.nextSet)
        assertNull(result.rest)
        assertEquals(2, result.loggedSets)
    }

    @Test
    fun `an adjustment applies only to the completion it was made for`() {
        val adjustment = RestAdjustment("s1", NOW, NOW + 5)
        val next = set("s2", squat, 2)

        assertEquals(
            NOW + 5,
            progress(set("s1", squat, 1, NOW), next, adjustment = adjustment)?.rest?.endsAt,
        )
        // The same set cleared and logged again gets a full rest.
        assertEquals(
            NOW + 1 + DEFAULT_REST_MILLIS,
            progress(set("s1", squat, 1, NOW + 1), next, adjustment = adjustment)?.rest?.endsAt,
        )
        assertEquals(
            NOW + DEFAULT_REST_MILLIS,
            progress(set("s2", squat, 2, NOW), set("s1", squat, 1), adjustment = adjustment)
                ?.rest
                ?.endsAt,
        )
    }

    @Test
    fun `a workout without sets has no progress`() {
        assertNull(progress())
    }

    @Test
    fun `remaining time covers both boundaries and a clock moved back`() {
        val rest = Rest("s1", NOW, NOW + 1_000)

        assertEquals(1_000L, rest.remainingMillis(NOW))
        assertEquals(1L, rest.remainingMillis(NOW + 999))
        assertEquals(0L, rest.remainingMillis(NOW + 1_000))
        assertEquals(0L, rest.remainingMillis(NOW + 5_000))
        assertEquals(0L, rest.remainingMillis(NOW - 1))
    }

    private companion object {
        const val START = 1_000L
        const val NOW = 100_000L
    }
}
