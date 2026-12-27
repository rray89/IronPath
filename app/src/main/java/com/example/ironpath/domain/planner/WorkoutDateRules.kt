package com.example.ironpath.domain.planner

import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.data.local.entity.WorkoutStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

fun List<PlannedWorkout>.findWorkoutScheduledToday(today: LocalDate): PlannedWorkout? =
    scheduledUpcomingWorkoutsOnOrAfter(today).firstOrNull { it.date == today }?.workout

fun List<PlannedWorkout>.findNextUpcomingWorkout(today: LocalDate): PlannedWorkout? =
    scheduledUpcomingWorkoutsOnOrAfter(today).firstOrNull()?.workout

/** Workouts still open today or later, in date order. Missed ones are left out. */
fun List<PlannedWorkout>.upcomingWorkouts(today: LocalDate): List<PlannedWorkout> =
    scheduledUpcomingWorkoutsOnOrAfter(today).map { it.workout }

/** True once every workout is completed, skipped or missed, so nothing is left to train. */
fun List<PlannedWorkout>.canPlanNextWeek(today: LocalDate): Boolean =
    isNotEmpty() && findNextUpcomingWorkout(today) == null

private fun List<PlannedWorkout>.scheduledUpcomingWorkoutsOnOrAfter(
    today: LocalDate,
): List<ScheduledWorkout> =
    mapNotNull { workout ->
            val scheduledDate =
                runCatching { LocalDate.parse(workout.scheduledDate) }.getOrNull()
                    ?: return@mapNotNull null
            ScheduledWorkout(workout = workout, date = scheduledDate)
        }
        .filter { it.workout.status == WorkoutStatus.Upcoming && !it.date.isBefore(today) }
        .sortedWith(compareBy<ScheduledWorkout> { it.date }.thenBy { it.workout.dayOfWeek })

private data class ScheduledWorkout(
    val workout: PlannedWorkout,
    val date: LocalDate,
)

/** Where an accepted plan sits relative to today's Monday–Sunday week. */
enum class PlanWeek {
    Past,
    Current,
    Next,
    Later,
}

fun WeeklyPlan.weekRelativeTo(today: LocalDate): PlanWeek {
    val start = runCatching { LocalDate.parse(startDate) }.getOrNull() ?: return PlanWeek.Current
    val end = runCatching { LocalDate.parse(endDate) }.getOrNull() ?: return PlanWeek.Current
    val nextMonday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    return when {
        end.isBefore(today) -> PlanWeek.Past
        start.isBefore(nextMonday) -> PlanWeek.Current
        start.isBefore(nextMonday.plusWeeks(1)) -> PlanWeek.Next
        else -> PlanWeek.Later
    }
}

/** A new full week is strictly later than today and the accepted week it replaces. */
fun nextPlanningWeekStart(today: LocalDate, acceptedWeekEnd: LocalDate? = null): LocalDate {
    val nextMonday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    val afterAccepted = acceptedWeekEnd?.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    return if (afterAccepted != null && afterAccepted.isAfter(nextMonday)) afterAccepted
    else nextMonday
}
