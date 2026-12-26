package com.example.ironpath.domain.planner

import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.data.local.entity.WorkoutStatus
import com.example.ironpath.testutil.FakeTimeProvider
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutDateRulesTest {

    @Test
    fun `next full week crosses months and years and follows a future accepted week`() {
        for ((today, expected) in
            listOf(
                "2026-12-31" to "2027-01-04",
                "2026-08-30" to "2026-08-31",
                "2026-08-31" to "2026-09-07",
                "2026-01-31" to "2026-02-02"
            )) {
            val monday = nextPlanningWeekStart(LocalDate.parse(today))
            assertEquals(expected, monday.toString())
            assertEquals(java.time.DayOfWeek.MONDAY, monday.dayOfWeek)
            assertEquals(java.time.DayOfWeek.SUNDAY, monday.plusDays(6).dayOfWeek)
        }
        assertEquals(
            LocalDate.parse("2027-01-11"),
            nextPlanningWeekStart(LocalDate.parse("2026-12-31"), LocalDate.parse("2027-01-10"))
        )
        assertEquals(
            LocalDate.parse("2027-01-04"),
            nextPlanningWeekStart(LocalDate.parse("2026-12-31"), LocalDate.parse("2026-12-20"))
        )
    }

    private fun workout(
        id: String,
        scheduledDate: String,
        dayOfWeek: Int = 1,
        status: WorkoutStatus = WorkoutStatus.Upcoming,
    ) =
        PlannedWorkout(
            id = id,
            weeklyPlanId = "plan-1",
            dayOfWeek = dayOfWeek,
            scheduledDate = scheduledDate,
            title = id,
            status = status,
        )

    @Test
    fun `next week can be planned once nothing is left to train`() {
        val today = LocalDate.parse("2026-07-16")
        val missed = workout("missed", "2026-07-15", dayOfWeek = 3)
        val done = workout("done", "2026-07-14", dayOfWeek = 2, status = WorkoutStatus.Completed)
        val skipped = workout("skipped", "2026-07-17", status = WorkoutStatus.Skipped)
        val dueToday = workout("today", today.toString(), dayOfWeek = 4)
        val later = workout("later", "2026-07-19", dayOfWeek = 7)

        assertTrue(listOf(done).canPlanNextWeek(today))
        assertTrue(listOf(done, missed, skipped).canPlanNextWeek(today))
        assertTrue(listOf(missed).canPlanNextWeek(today))
        assertFalse(listOf(done, missed, dueToday).canPlanNextWeek(today))
        assertFalse(listOf(done, missed, later).canPlanNextWeek(today))
        assertTrue(listOf(done, missed, dueToday).canPlanNextWeek(today.plusDays(1)))
        assertFalse(emptyList<PlannedWorkout>().canPlanNextWeek(today))
    }

    @Test
    fun `upcoming workouts leave out missed ones and follow the calendar`() {
        val today = LocalDate.parse("2026-07-16")
        val missed = workout("missed", "2026-07-15")
        val dueToday = workout("today", "2026-07-16", dayOfWeek = 4)
        val later = workout("later", "2026-07-18", dayOfWeek = 6)
        val done = workout("done", "2026-07-17", status = WorkoutStatus.Completed)

        assertEquals(
            listOf(dueToday, later),
            listOf(later, missed, done, dueToday).upcomingWorkouts(today),
        )
        assertEquals(listOf(later), listOf(dueToday, later).upcomingWorkouts(today.plusDays(1)))
    }

    @Test
    fun `plan week is named from today`() {
        fun plan(start: String, end: String) =
            WeeklyPlan(id = "plan", startDate = start, endDate = end, createdAt = 1L)
        val plan = plan("2027-01-04", "2027-01-10")

        for ((today, expected) in
            listOf(
                "2026-12-27" to PlanWeek.Later,
                "2026-12-28" to PlanWeek.Next,
                "2027-01-03" to PlanWeek.Next,
                "2027-01-04" to PlanWeek.Current,
                "2027-01-10" to PlanWeek.Current,
                "2027-01-11" to PlanWeek.Past,
            )) {
            assertEquals(today, expected, plan.weekRelativeTo(LocalDate.parse(today)))
        }
        // A plan may also start in the middle of the current week.
        assertEquals(
            PlanWeek.Current,
            plan("2026-07-17", "2026-07-23").weekRelativeTo(LocalDate.parse("2026-07-16")),
        )
        assertEquals(
            PlanWeek.Current,
            plan("not-a-date", "2026-07-23").weekRelativeTo(LocalDate.parse("2026-07-16")),
        )
    }

    @Test
    fun `today ignores invalid completed skipped and past workouts`() {
        val today = LocalDate.parse("2026-07-16")
        val expected = workout("today", today.toString(), dayOfWeek = 4)
        val workouts =
            listOf(
                workout("invalid", "not-a-date"),
                workout("completed", today.toString(), status = WorkoutStatus.Completed),
                workout("skipped", today.toString(), status = WorkoutStatus.Skipped),
                workout("past", today.minusDays(1).toString()),
                expected,
            )

        assertEquals(expected, workouts.findWorkoutScheduledToday(today))
    }

    @Test
    fun `next upcoming sorts by scheduled date then day of week`() {
        val today = LocalDate.parse("2026-07-16")
        val laterDay = workout("later-day", "2026-07-18", dayOfWeek = 6)
        val tieSecond = workout("tie-second", "2026-07-17", dayOfWeek = 5)
        val expected = workout("tie-first", "2026-07-17", dayOfWeek = 2)

        assertEquals(
            expected,
            listOf(laterDay, tieSecond, expected).findNextUpcomingWorkout(today),
        )
    }

    @Test
    fun `same weekday next week is not today`() {
        val today = LocalDate.parse("2026-07-16")
        val nextWeek =
            workout(
                id = "next-week",
                scheduledDate = today.plusWeeks(1).toString(),
                dayOfWeek = today.dayOfWeek.value,
            )

        assertNull(listOf(nextWeek).findWorkoutScheduledToday(today))
        assertEquals(nextWeek, listOf(nextWeek).findNextUpcomingWorkout(today))
    }

    @Test
    fun `year boundary returns January workout after December`() {
        val today = LocalDate.parse("2026-12-31")
        val januaryWorkout = workout("new-year", "2027-01-01", dayOfWeek = 5)

        assertEquals(
            januaryWorkout,
            listOf(
                    workout("past", "2026-12-30", dayOfWeek = 3),
                    januaryWorkout,
                )
                .findNextUpcomingWorkout(today),
        )
    }

    @Test
    fun `DST transition dates remain calendar-date based in America Vancouver`() {
        val timeProvider =
            FakeTimeProvider(
                instant = Instant.parse("2026-03-08T09:30:00Z"),
                zoneId = ZoneId.of("America/Vancouver"),
            )
        val workout = workout("dst-day", "2026-03-08", dayOfWeek = 7)

        assertEquals(workout, listOf(workout).findWorkoutScheduledToday(timeProvider.today()))

        timeProvider.advanceBy(Duration.ofHours(2))
        assertEquals(LocalDate.parse("2026-03-08"), timeProvider.today())
        assertEquals(workout, listOf(workout).findWorkoutScheduledToday(timeProvider.today()))
    }

    @Test
    fun `empty list returns null for today and next`() {
        val today = LocalDate.parse("2026-07-16")

        assertNull(emptyList<PlannedWorkout>().findWorkoutScheduledToday(today))
        assertNull(emptyList<PlannedWorkout>().findNextUpcomingWorkout(today))
    }
}
