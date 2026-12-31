package com.example.ironpath.dev

import com.example.ironpath.data.backup.BackupBundle
import com.example.ironpath.data.local.entity.LoggedExercise
import com.example.ironpath.data.local.entity.LoggedSet
import com.example.ironpath.data.local.entity.PersonalRecord
import com.example.ironpath.data.local.entity.PlanStatus
import com.example.ironpath.data.local.entity.PlannedExercise
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.RecordSource
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.data.local.entity.WorkoutLog
import com.example.ironpath.data.local.entity.WorkoutStatus
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID

/**
 * Made-up training data for measuring backup and restore. Test builds only.
 *
 * The same count always gives the same rows, and a larger count contains every row of a smaller
 * one, so a history can grow between measurements.
 */
object SyntheticTrainingHistory {
    /** Close to the six-chunk backup limit, with some room left. */
    const val MAX_WORKOUTS = 400

    fun bundle(workoutCount: Int, localChangeRevision: Long = 1): BackupBundle {
        require(workoutCount in 1..MAX_WORKOUTS)
        val workouts = List(workoutCount, ::workout)
        return BackupBundle(
            localChangeRevision = localChangeRevision,
            weeklyPlans = workouts.map { it.plan }.distinct(),
            plannedWorkouts = workouts.map { it.planned },
            plannedExercises = workouts.flatMap { it.plannedExercises },
            workoutLogs = workouts.map { it.log },
            loggedExercises = workouts.flatMap { it.loggedExercises },
            loggedSets = workouts.flatMap { it.loggedSets },
            personalRecords = workouts.mapNotNull { it.record },
        )
    }

    private fun workout(index: Int): SyntheticWorkout {
        val weekIndex = index / WEEKDAYS.size
        val weekday = WEEKDAYS[index % WEEKDAYS.size]
        val monday = LATEST_MONDAY.minusWeeks(weekIndex.toLong())
        val date = monday.plusDays(weekday - 1L)
        val completedAt = date.atTime(LocalTime.of(18, 0)).toInstant(ZoneOffset.UTC).toEpochMilli()
        val title = "Synthetic Workout ${index + 1}"
        val weightKg = 40.0 + index % 40 * 2.5
        val plan =
            WeeklyPlan(
                id = id("plan", weekIndex),
                status = PlanStatus.Archived,
                startDate = monday.toString(),
                endDate = monday.plusDays(6).toString(),
                createdAt = monday.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            )
        val planned =
            PlannedWorkout(
                id = id("planned-workout", index),
                weeklyPlanId = plan.id,
                dayOfWeek = weekday,
                scheduledDate = date.toString(),
                title = title,
                status = WorkoutStatus.Completed,
            )
        val log =
            WorkoutLog(
                id = id("log", index),
                title = title,
                sourcePlannedWorkoutId = planned.id,
                startedAt = completedAt - DURATION_MINUTES * MINUTE_MS,
                completedAt = completedAt,
                durationMinutes = DURATION_MINUTES,
                exerciseCount = EXERCISES.size,
            )
        val loggedExercises =
            EXERCISES.mapIndexed { order, name ->
                LoggedExercise(
                    id = id("logged-exercise", index, order),
                    workoutLogId = log.id,
                    name = name,
                    plannedSets = SETS_PER_EXERCISE,
                    plannedReps = REPS,
                    plannedWeightKg = weightKg,
                    orderIndex = order,
                )
            }
        return SyntheticWorkout(
            plan = plan,
            planned = planned,
            plannedExercises =
                EXERCISES.mapIndexed { order, name ->
                    PlannedExercise(
                        id = id("planned-exercise", index, order),
                        plannedWorkoutId = planned.id,
                        name = name,
                        sets = SETS_PER_EXERCISE,
                        reps = REPS,
                        weightKg = weightKg,
                        orderIndex = order,
                    )
                },
            log = log,
            loggedExercises = loggedExercises,
            loggedSets =
                loggedExercises.flatMap { exercise ->
                    List(SETS_PER_EXERCISE) { set ->
                        LoggedSet(
                            id = id("logged-set", index, exercise.orderIndex, set),
                            loggedExerciseId = exercise.id,
                            setNumber = set + 1,
                            reps = REPS,
                            weightKg = weightKg,
                            completedAt = completedAt,
                        )
                    }
                },
            record =
                if (index % WORKOUTS_PER_RECORD != 0) null
                else
                    PersonalRecord(
                        id = id("record", index),
                        exerciseName = EXERCISES.first(),
                        normalizedExerciseName = EXERCISES.first().lowercase(),
                        weightKg = weightKg,
                        achievedOn = date.toString(),
                        sourceType = RecordSource.Logged,
                        sourceWorkoutLogId = log.id,
                        createdAt = completedAt,
                    ),
        )
    }

    private fun id(type: String, vararg position: Int): String =
        UUID.nameUUIDFromBytes("synthetic-$type-${position.joinToString("-")}".toByteArray())
            .toString()

    private data class SyntheticWorkout(
        val plan: WeeklyPlan,
        val planned: PlannedWorkout,
        val plannedExercises: List<PlannedExercise>,
        val log: WorkoutLog,
        val loggedExercises: List<LoggedExercise>,
        val loggedSets: List<LoggedSet>,
        val record: PersonalRecord?,
    )

    private val LATEST_MONDAY: LocalDate = LocalDate.of(2026, 12, 21)
    private val WEEKDAYS = listOf(1, 2, 4, 6)
    private val EXERCISES =
        listOf(
            "Barbell Bench Press",
            "Barbell Squats",
            "Deadlift",
            "Overhead Press",
            "Barbell Rows",
            "Incline Dumbbell Press",
        )
    private const val SETS_PER_EXERCISE = 4
    private const val REPS = 8
    private const val WORKOUTS_PER_RECORD = 10
    private const val DURATION_MINUTES = 50
    private const val MINUTE_MS = 60_000L
}
