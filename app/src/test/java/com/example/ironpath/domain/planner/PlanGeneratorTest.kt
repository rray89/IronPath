package com.example.ironpath.domain.planner

import com.example.ironpath.testutil.FakePlanningHistory
import com.example.ironpath.testutil.FakeTimeProvider
import com.example.ironpath.testutil.avoiding
import com.example.ironpath.testutil.rulePlanGenerator
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanGeneratorTest {

    private val timeProvider = FakeTimeProvider()
    private val exerciseCatalog = DefaultExerciseCatalog()
    private val generator = rulePlanGenerator(timeProvider)

    private fun PlanGenerator.generate(
        goal: PlanningGoal,
        selectedDays: Set<Int>,
        targetWeekStart: LocalDate = nextMonday,
    ): GeneratedPlan = runBlocking {
        val result = generate(PlanningIntake(goal, selectedDays), targetWeekStart)
        (result as PlanGenerationResult.Success).plan
    }

    private val nextMonday: LocalDate =
        timeProvider.today().with(TemporalAdjusters.next(DayOfWeek.MONDAY))

    @Test
    fun `explicit later target week is used`() {
        val result =
            generator.generate(
                PlanningGoal.STRENGTH,
                setOf(1, 7),
                java.time.LocalDate.parse("2027-01-11")
            )
        assertEquals("2027-01-11", result.plan.startDate)
        assertEquals("2027-01-17", result.plan.endDate)
        assertEquals(listOf("2027-01-11", "2027-01-17"), result.workouts.map { it.scheduledDate })
    }

    @Test
    fun `generate uses injected date timestamp and stable ids`() {
        val timeProvider =
            FakeTimeProvider(
                instant = Instant.parse("2026-07-16T19:00:00Z"),
                zoneId = ZoneId.of("America/Vancouver"),
            )
        val result =
            rulePlanGenerator(timeProvider)
                .generate(
                    goal = PlanningGoal.STRENGTH,
                    selectedDays = setOf(1),
                )

        assertEquals("test-id-1", result.plan.id)
        assertEquals("2026-07-20", result.plan.startDate)
        assertEquals(timeProvider.epochMillis(), result.plan.createdAt)
        assertEquals("test-id-2", result.workouts.single().id)
        assertEquals(listOf("test-id-3", "test-id-4", "test-id-5"), result.exercises.map { it.id })
    }

    // -- workout count --

    @Test
    fun `generate returns one workout per selected day`() {
        val result = generator.generate(PlanningGoal.STRENGTH, setOf(1, 3, 5))
        assertEquals(3, result.workouts.size)
    }

    @Test
    fun `generate with single day returns one workout`() {
        val result = generator.generate(PlanningGoal.HYPERTROPHY, setOf(2))
        assertEquals(1, result.workouts.size)
    }

    @Test
    fun `no selected days fails with a message instead of an empty week`() = runBlocking {
        val result = generator.generate(PlanningIntake(PlanningGoal.HYPERTROPHY, emptySet()))

        assertEquals(
            PlanGenerationResult.Failure("At least one training day is required"),
            result,
        )
    }

    @Test
    fun `seven days fail because the week needs a rest day`() = runBlocking {
        val result =
            generator.generate(PlanningIntake(PlanningGoal.GENERAL_FITNESS, (1..7).toSet()))

        assertEquals(PlanGenerationResult.Failure("Choose no more than six training days"), result)
    }

    @Test
    fun `the setup button follows equipment experience rules and history`() = runBlocking {
        val history =
            FakePlanningHistory(
                RecentTrainingSummary.EMPTY.copy(
                    exerciseLoads =
                        listOf(RecentExerciseLoad(ExerciseCatalogIds.HAMMER_CURLS, 14.0))
                )
            )
        val result =
            rulePlanGenerator(timeProvider, history)
                .generate(
                    PlanningIntake(
                        goal = PlanningGoal.HYPERTROPHY,
                        selectedDays = setOf(1, 2, 4, 5),
                        experience = TrainingExperience.BEGINNER,
                        availableEquipment = setOf(Equipment.DUMBBELL, Equipment.BENCH),
                        rules = avoiding(ExerciseCautionTag.KNEE),
                    )
                ) as PlanGenerationResult.Success
        val plan = result.plan
        val entries =
            plan.exercises.map { requireNotNull(exerciseCatalog.findByNormalizedName(it.name)) }

        assertTrue(entries.all(ExerciseCatalogEntry::beginnerSuitable))
        assertTrue(entries.none { ExerciseCautionTag.KNEE in it.cautionTags })
        assertTrue(
            entries.all {
                setOf(Equipment.DUMBBELL, Equipment.BENCH).containsAll(it.requiredEquipment)
            }
        )
        val info = requireNotNull(plan.reviewInfo)
        plan.exercises.forEach { exercise ->
            if (exercise.name == "Hammer Curls") {
                assertEquals(14.0, exercise.weightKg, 0.0)
                assertTrue(exercise.id !in info.defaultWeightExerciseIds)
            } else {
                assertEquals(5.0, exercise.weightKg, 0.0)
                assertTrue(exercise.id in info.defaultWeightExerciseIds)
            }
        }
        assertTrue(plan.exercises.any { it.name == "Hammer Curls" })
    }

    // -- day assignment --

    @Test
    fun `generate assigns correct dayOfWeek to each workout`() {
        val days = setOf(1, 4, 7) // Mon, Thu, Sun
        val result = generator.generate(PlanningGoal.STRENGTH, days)
        val assignedDays = result.workouts.map { it.dayOfWeek }.toSet()
        assertEquals(days, assignedDays)
    }

    @Test
    fun `generate sorts workouts by dayOfWeek ascending`() {
        val result = generator.generate(PlanningGoal.RETURN_TO_ROUTINE, setOf(5, 2, 7))
        val dows = result.workouts.map { it.dayOfWeek }
        assertEquals(listOf(2, 5, 7), dows)
    }

    // -- scheduled dates --

    @Test
    fun `generate plan startDate is next Monday`() {
        val result = generator.generate(PlanningGoal.STRENGTH, setOf(1))
        assertEquals(nextMonday.toString(), result.plan.startDate)
    }

    @Test
    fun `generate plan endDate is next Sunday`() {
        val result = generator.generate(PlanningGoal.STRENGTH, setOf(1))
        assertEquals(nextMonday.plusDays(6).toString(), result.plan.endDate)
    }

    @Test
    fun `generate scheduledDate is nextMonday plus dayOfWeek minus one`() {
        val result = generator.generate(PlanningGoal.STRENGTH, setOf(1, 3, 5))
        for (workout in result.workouts) {
            val expected = nextMonday.plusDays((workout.dayOfWeek - 1).toLong()).toString()
            assertEquals(expected, workout.scheduledDate)
        }
    }

    // -- template cycling --

    @Test
    fun `six strength days reuse a template without training a muscle two days running`() {
        val result = generator.generate(PlanningGoal.STRENGTH, setOf(1, 2, 3, 4, 5, 6))

        assertEquals(6, result.workouts.size)
        assertTrue(result.workouts.map { it.title }.toSet().size <= 5)
        val restNotices =
            RulePlanChecker(exerciseCatalog).check(result).notices.filter {
                it.code == PlanNoticeCode.MUSCLE_REST
            }
        assertEquals(emptyList<PlanNotice>(), restNotices)
    }

    @Test
    fun `generate produces distinct workout titles for each PlanningGoal`() {
        val goals = PlanningGoal.entries
        val firstTitles =
            goals.map { goal -> generator.generate(goal, setOf(1)).workouts.first().title }
        // Each goal should have a different first workout title
        assertEquals(firstTitles.size, firstTitles.toSet().size)
    }

    // -- exercises --

    @Test
    fun `generate exercises belong to their correct workout`() {
        val result = generator.generate(PlanningGoal.HYPERTROPHY, setOf(1, 3))
        for (exercise in result.exercises) {
            val ownerWorkout = result.workouts.find { it.id == exercise.plannedWorkoutId }
            assertTrue(
                "Exercise ${exercise.name} has no matching workout",
                ownerWorkout != null,
            )
        }
    }

    @Test
    fun `generate exercise orderIndex starts at 0 and increments per workout`() {
        val result = generator.generate(PlanningGoal.STRENGTH, setOf(1))
        val workout = result.workouts.first()
        val exercises = result.exercises.filter { it.plannedWorkoutId == workout.id }
        val indices = exercises.map { it.orderIndex }
        assertEquals((0 until exercises.size).toList(), indices)
    }

    @Test
    fun `generate total exercises equals sum of exercises per template`() {
        // Strength Push A has 3 exercises; selecting 1 day → 3 exercises
        val result = generator.generate(PlanningGoal.STRENGTH, setOf(1))
        assertEquals(3, result.exercises.size)
    }

    @Test
    fun `every generated exercise round trips through history catalog lookup`() {
        val workouts =
            PlanningGoal.entries.flatMap { goal ->
                val result = generator.generate(goal, setOf(1, 2, 3, 4, 5, 6))
                result.workouts.map { workout ->
                    RecentWorkoutSnapshot(
                        title = workout.title,
                        completedOn = nextMonday,
                        exercises =
                            result.exercises
                                .filter { it.plannedWorkoutId == workout.id }
                                .map { exercise ->
                                    RecentLoggedExerciseSnapshot(
                                        name = exercise.name,
                                        completedSetWeightsKg = listOf(1.0),
                                    )
                                },
                    )
                }
            }

        val summary =
            TrainingHistorySummarizer(exerciseCatalog)
                .summarize(
                    today = nextMonday,
                    workouts = workouts,
                    records = emptyList(),
                )

        assertTrue(summary.unresolvedExerciseNames.isEmpty())
        assertEquals(
            workouts.flatMap(RecentWorkoutSnapshot::exercises).map { it.name }.toSet().size,
            summary.exerciseLoads.size,
        )
    }
}
