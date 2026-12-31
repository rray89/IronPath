package com.example.ironpath.ui.screens.plan

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ironpath.data.local.entity.PlannedExercise
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.domain.planner.AdviceKind
import com.example.ironpath.domain.planner.AreaRule
import com.example.ironpath.domain.planner.DefaultExerciseCatalog
import com.example.ironpath.domain.planner.Equipment
import com.example.ironpath.domain.planner.ExerciseCatalogIds
import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.GeneratedPlan
import com.example.ironpath.domain.planner.PlanNotice
import com.example.ironpath.domain.planner.PlanNoticeCode
import com.example.ironpath.domain.planner.PlanReviewInfo
import com.example.ironpath.domain.planner.PlanValidationContext
import com.example.ironpath.domain.planner.PlanningEngineType
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.domain.planner.RulePlanCheck
import com.example.ironpath.domain.planner.TrainingExperience
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.IronPathTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanningRulesUiTest {
    @get:Rule val composeRule = createComposeRule()

    private var rules by mutableStateOf(PlanningRules())
    private var injuryNotes by mutableStateOf("")
    private val exercises = DefaultExerciseCatalog().entries

    @Test
    fun areaChoicesAreOneRadioGroupAndGoLightRevealsItsNumber() {
        showSection()
        val knee = ExerciseCautionTag.KNEE.name
        composeRule
            .onNodeWithTag(TestTags.planAreaRule(knee, AreaRule.NORMAL.name))
            .performScrollTo()
            .assertIsSelected()
            .assertContentDescriptionEquals("Knee: Normal")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        composeRule.onNodeWithTag(TestTags.planNumberDown("go_light")).assertDoesNotExist()

        composeRule
            .onNodeWithTag(TestTags.planAreaRule(knee, AreaRule.GO_LIGHT.name))
            .performClick()
            .assertIsSelected()
        composeRule
            .onNodeWithTag(TestTags.planAreaRule(knee, AreaRule.NORMAL.name))
            .assertIsNotSelected()
        composeRule
            .onNodeWithTag(TestTags.planNumberUp("go_light"))
            .performScrollTo()
            .assertContentDescriptionEquals("Increase Go light reduction")
            .performClick()

        assertEquals(60, rules.goLightReductionPercent)
        composeRule
            .onNodeWithTag(TestTags.PLAN_RULES_SUMMARY)
            .performScrollTo()
            .assertTextEquals("Go light: Knee · 5 suggestions on")
    }

    @Test
    fun oneExerciseCanBeAvoidedFromTheCollapsedList() {
        showSection()
        val burpees = TestTags.planAvoidExercise(ExerciseCatalogIds.BURPEES.value)
        composeRule.onNodeWithTag(burpees).assertDoesNotExist()
        composeRule
            .onNodeWithTag(TestTags.PLAN_AVOID_EXERCISES)
            .performScrollTo()
            .assert(state("Collapsed"))
            .performClick()
            .assert(state("Expanded"))
        composeRule
            .onNodeWithTag(burpees)
            .performScrollTo()
            .assertIsOff()
            .assertContentDescriptionEquals("Avoid Burpees")
            .performClick()
            .assertIsOn()

        assertEquals(setOf(ExerciseCatalogIds.BURPEES), rules.avoidedExerciseIds)
        composeRule
            .onNodeWithTag(TestTags.PLAN_RULES_SUMMARY)
            .performScrollTo()
            .assertTextEquals("Avoid: Burpees · 5 suggestions on")
    }

    @Test
    fun suggestionsCanBeChangedSwitchedOffAndRestored() {
        showSection()
        val rest = AdviceKind.MUSCLE_REST_DAYS.name
        composeRule.onNodeWithTag(TestTags.PLAN_ADVICE).performScrollTo().performClick()
        composeRule
            .onNodeWithTag(TestTags.planNumberUp(rest))
            .performScrollTo()
            .assert(state("At least 1 day"))
            .performClick()
            .assert(state("At least 2 days"))
        composeRule
            .onNodeWithTag(TestTags.planAdvice(rest))
            .performScrollTo()
            .assertIsOn()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .performClick()
            .assertIsOff()
        composeRule.onNodeWithTag(TestTags.planNumberUp(rest)).assertDoesNotExist()
        assertEquals(4, rules.enabledAdviceCount)

        composeRule.onNodeWithText("Restore default suggestions").performScrollTo().performClick()
        assertEquals(PlanningRules(), rules)
    }

    @Test
    fun injuryReminderShowsOnlyWhileNotesHaveNoLimitBehindThem() {
        showSection()
        composeRule.onNodeWithTag(TestTags.PLAN_INJURY_REMINDER).assertDoesNotExist()

        composeRule.runOnIdle { injuryNotes = "Sore knee" }
        composeRule
            .onNodeWithTag(TestTags.PLAN_INJURY_REMINDER)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("You can still generate a plan.", substring = true)

        composeRule.runOnIdle { rules = rules.withArea(ExerciseCautionTag.KNEE, AreaRule.GO_LIGHT) }
        composeRule.onNodeWithTag(TestTags.PLAN_INJURY_REMINDER).assertDoesNotExist()
    }

    @Test
    fun reviewSeparatesChangesFromSuggestionsAndTagsDefaultWeights() {
        showReview(
            RulePlanCheck(
                notices =
                    listOf(
                        PlanNotice(PlanNoticeCode.WEEKLY_SETS, "Too many sets"),
                        PlanNotice(PlanNoticeCode.NOTES_NOT_USED, "Notes were not used"),
                    )
            )
        )

        listOf(
                "ADJUSTED TO YOUR SETTINGS",
                "• Fewer sets",
                "OVER YOUR SUGGESTIONS · YOU CAN STILL ACCEPT",
                "• Too many sets",
                "ABOUT WHAT YOU WROTE",
                "• Notes were not used",
            )
            .forEach { composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        composeRule
            .onNodeWithTag(TestTags.PLAN_DEFAULT_WEIGHT_NOTICE)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule
            .onAllNodesWithTag(TestTags.PLAN_DEFAULT_WEIGHT_TAG, useUnmergedTree = true)
            .assertCountEquals(1)
    }

    @Test
    fun avoidedExerciseIsExplainedAndBlocksAccept() {
        var accepted = false
        showReview(
            RulePlanCheck(blockers = listOf("You chose to avoid Squats.")),
            { accepted = true }
        )

        composeRule
            .onNodeWithTag(TestTags.PLAN_RULE_BLOCKER)
            .performScrollTo()
            .assertTextContains("You chose to avoid Squats.", substring = true)
        composeRule.onNodeWithText("ACCEPT PLAN").performScrollTo().assertIsNotEnabled()
        assertFalse(accepted)
    }

    private fun showSection() = setContent {
        PlanningRulesSection(
            rules = rules,
            exercises = exercises,
            actions =
                PlanningRulesActions(
                    onAreaRuleSelected = { area, rule -> rules = rules.withArea(area, rule) },
                    onExerciseAvoided = { id, avoided ->
                        rules = rules.withAvoidedExercise(id, avoided)
                    },
                    onGoLightReductionChanged = { rules = rules.withGoLightReduction(it) },
                    onAdviceChanged = { kind, setting -> rules = rules.withAdvice(kind, setting) },
                    onAdviceReset = { rules = rules.withDefaultAdvice() },
                ),
            message = null,
        )
        PlanningRulesSummary(
            PlannerIntakeUiState(rules = rules, injuryNotes = injuryNotes),
            exercises,
        )
    }

    private fun showReview(check: RulePlanCheck, onAccept: () -> Unit = {}) {
        val week =
            WeeklyPlan("week", startDate = "2026-07-20", endDate = "2026-07-26", createdAt = 1)
        val workout = PlannedWorkout("mon", week.id, 1, "2026-07-20", "Push A")
        val plan =
            GeneratedPlan(
                week,
                listOf(workout),
                listOf(
                    PlannedExercise("bench", workout.id, "Bench", 3, 10, 20.0, 0),
                    PlannedExercise("dips", workout.id, "Dips", 3, 8, 0.0, 1),
                ),
                PlanReviewInfo(
                    context =
                        PlanValidationContext(
                            expectedTargetWeekStart = LocalDate.parse("2026-07-20"),
                            invokedEngineType = PlanningEngineType.RULE_BASED,
                            selectedDays = setOf(1),
                            experience = TrainingExperience.INTERMEDIATE,
                            availableEquipment = Equipment.entries.toSet(),
                        ),
                    adjustments = listOf("Fewer sets"),
                    unusedNotes = emptySet(),
                    defaultWeightExerciseIds = setOf("bench"),
                ),
            )
        composeRule.setContent {
            IronPathTheme {
                Surface { RulePlanReviewScreen(plan, false, {}, {}, onAccept, check = check) }
            }
        }
        assertTrue(plan.workouts.isNotEmpty())
    }

    private fun setContent(content: @Composable () -> Unit) {
        composeRule.setContent {
            IronPathTheme {
                Surface { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }
            }
        }
    }

    private fun state(value: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)
}
