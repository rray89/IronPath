package com.example.ironpath.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ironpath.MainActivity
import com.example.ironpath.data.local.IronPathDatabase
import com.example.ironpath.domain.planner.AreaRule
import com.example.ironpath.domain.planner.DefaultExerciseCatalog
import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.PlanningGoal
import com.example.ironpath.testutil.HiltTestDatabaseRule
import com.example.ironpath.testutil.MutableTimeProvider
import com.example.ironpath.testutil.SequenceIdProvider
import com.example.ironpath.ui.navigation.Route
import com.example.ironpath.ui.testing.TestTags
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class PlanPersistenceJourneyTest {
    @get:Rule(order = 0) val databaseRule = HiltTestDatabaseRule()

    @get:Rule(order = 1) val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 2) val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var database: IronPathDatabase

    @Inject lateinit var timeProvider: MutableTimeProvider

    @Inject lateinit var idProvider: SequenceIdProvider

    @Before
    fun injectAndResetDeterministicProviders() {
        hiltRule.inject()
        timeProvider.reset()
    }

    @Test
    fun generatedPlan_survivesAcceptanceAndActivityRecreation() {
        waitForTag(TestTags.ENTRY_GET_STARTED)
        // Startup installation validation also consumes IDs; reset only after it has finished.
        idProvider.reset()
        composeRule
            .onNodeWithTag(TestTags.ENTRY_GET_STARTED)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        waitForText("No workout plan yet")

        clickNavigationDestination(Route.PLAN)
        waitForText("Primary Goal")

        composeRule.onNodeWithTag(TestTags.planGoal(PlanningGoal.STRENGTH.slug)).performClick()
        composeRule.onNodeWithTag(TestTags.planDay(1)).performClick()
        composeRule.onNodeWithTag(TestTags.planDay(3)).performClick()
        composeRule.onNodeWithTag(TestTags.planDay(5)).performClick()
        composeRule.onNodeWithTag(TestTags.planGoal(PlanningGoal.STRENGTH.slug)).assertIsSelected()
        composeRule.onNodeWithTag(TestTags.planDay(1)).assertIsOn()
        composeRule.onNodeWithTag(TestTags.planDay(3)).assertIsOn()
        composeRule.onNodeWithTag(TestTags.planDay(5)).assertIsOn()

        composeRule.onNodeWithTag(TestTags.PLAN_GENERATE).performScrollTo().performClick()
        waitForText("WEEKLY PLAN")

        composeRule
            .onNodeWithContentDescription("Remove Push A on Monday")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule
            .onNodeWithContentDescription("Remove Pull A on Wednesday")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule
            .onNodeWithContentDescription("Remove Legs on Friday")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.workout("e2e-2")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.workout("e2e-6")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.workout("e2e-10")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Barbell Bench Press").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Barbell Rows").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Barbell Squats").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("ACCEPT PLAN").performScrollTo().performClick()
        waitForText(HOME_SUMMARY)

        composeRule.activityRule.scenario.recreate()

        waitForText(HOME_SUMMARY)
        waitForTag(TestTags.bottomNav(Route.HOME))
        composeRule.onNodeWithTag(TestTags.bottomNav(Route.HOME)).assertIsDisplayed()

        runBlocking {
            val activePlan = requireNotNull(database.planDao().getActivePlan())
            val workouts = database.planDao().getWorkoutsForPlan(activePlan.id)
            val exerciseCount =
                workouts.sumOf { workout ->
                    database.planDao().getExercisesForWorkout(workout.id).size
                }

            assertEquals("2026-07-20", activePlan.startDate)
            assertEquals("2026-07-26", activePlan.endDate)
            assertEquals(3, workouts.size)
            assertEquals(listOf(1, 3, 5), workouts.map { it.dayOfWeek })
            assertEquals(9, exerciseCount)
        }
        assertEquals(1, tableCount("weekly_plans"))
        assertEquals(3, tableCount("planned_workouts"))
        assertEquals(9, tableCount("planned_exercises"))
    }

    @Test
    fun avoidedAreaNeverReachesTheSavedPlan() {
        waitForText("CONTINUE ON THIS DEVICE")
        composeRule.onNodeWithTag(TestTags.ENTRY_GET_STARTED).performScrollTo().performClick()
        waitForText("No workout plan yet")
        clickNavigationDestination(Route.PLAN)
        waitForText("Primary Goal")
        composeRule.onNodeWithTag(TestTags.planGoal(PlanningGoal.STRENGTH.slug)).performClick()
        composeRule.onNodeWithTag(TestTags.planDay(1)).performClick()
        val avoidShoulder =
            TestTags.planAreaRule(ExerciseCautionTag.SHOULDER.name, AreaRule.AVOID.name)
        composeRule.onNodeWithTag(avoidShoulder).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(avoidShoulder).assertIsSelected()

        composeRule.onNodeWithTag(TestTags.PLAN_GENERATE).performScrollTo().performClick()
        waitForText("WEEKLY PLAN")
        composeRule
            .onNodeWithTag(TestTags.PLAN_DEFAULT_WEIGHT_NOTICE)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("ACCEPT PLAN").performScrollTo().performClick()
        waitForText("1 WORKOUTS PLANNED  •  0 COMPLETED")

        val names = runBlocking {
            val plan = requireNotNull(database.planDao().getActivePlan())
            val workout = database.planDao().getWorkoutsForPlan(plan.id).single()
            database.planDao().getExercisesForWorkout(workout.id).map { it.name }
        }
        val shoulderExercises =
            DefaultExerciseCatalog()
                .entries
                .filter { ExerciseCautionTag.SHOULDER in it.cautionTags }
                .map { it.displayName }
        assertTrue(names.isNotEmpty())
        assertEquals(emptyList<String>(), names.filter { it in shoulderExercises })
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun clickNavigationDestination(route: String) {
        val tag = TestTags.bottomNav(route)
        waitForTag(tag)
        composeRule.onNodeWithTag(tag).performClick()
    }

    private fun waitForTag(tag: String) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tableCount(table: String): Int {
        check(table in TABLES)
        return database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use {
            cursor ->
            check(cursor.moveToFirst())
            cursor.getInt(0)
        }
    }

    private companion object {
        const val HOME_SUMMARY = "3 WORKOUTS PLANNED  •  0 COMPLETED"
        val TABLES = setOf("weekly_plans", "planned_workouts", "planned_exercises")
    }
}
