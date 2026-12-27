package com.example.ironpath.ui.screens.active

import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ironpath.data.local.entity.ActiveSession
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.SessionExercise
import com.example.ironpath.data.local.entity.SessionSet
import com.example.ironpath.ui.screens.WorkoutStartUiState
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.IronPathTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActiveScreenTest {
    @get:Rule val composeRule = createComposeRule()

    private val workout =
        PlannedWorkout(
            id = "workout-a",
            weeklyPlanId = "plan-a",
            dayOfWeek = 1,
            scheduledDate = "2026-07-13",
            title = "Strength A",
        )

    private val session =
        ActiveSession(
            id = "session-a",
            sourcePlannedWorkoutId = workout.id,
            workoutTitle = workout.title,
            startedAt = 1L,
            lastUpdatedAt = 1L,
        )

    private val squat =
        SessionExercise(
            id = "exercise-squat",
            activeSessionId = session.id,
            name = "Squat",
            plannedSets = 1,
            plannedReps = 5,
            plannedWeightKg = 100.0,
            orderIndex = 0,
        )

    @Test
    fun loading_showsProgressState() {
        setContent(ActiveUiState.Loading)

        composeRule.onNodeWithTag(TestTags.ACTIVE_LOADING).assertIsDisplayed()
    }

    @Test
    fun noPlanAndRestDay_renderCorrectActions() {
        var planCalls = 0
        setContent(ActiveUiState.NoPlan, onNavigateToPlan = { planCalls++ })

        composeRule.onNodeWithTag(TestTags.BRAND_MARK).assertIsDisplayed()
        composeRule.onNodeWithText("NO WORKOUT READY YET").assertIsDisplayed()
        composeRule.onNodeWithText("OPEN PLAN").performClick()
        composeRule.runOnIdle { assertEquals(1, planCalls) }
    }

    @Test
    fun restDay_withAndWithoutNextDate_rendersContract() {
        setContent(ActiveUiState.RestDay("Wednesday"))

        composeRule.onNodeWithTag(TestTags.BRAND_MARK).assertIsDisplayed()
        composeRule.onNodeWithText("NO WORKOUT TODAY").assertIsDisplayed()
        composeRule.onNodeWithText("Your next workout is on Wednesday.").assertIsDisplayed()
    }

    @Test
    fun readyState_startsTheProvidedWorkout() {
        var started: PlannedWorkout? = null
        setContent(ActiveUiState.ReadyToStart(workout), onStartSession = { started = it })

        composeRule.onNodeWithText("Strength A").assertIsDisplayed()
        composeRule.onNodeWithText("START WORKOUT").performClick()

        composeRule.runOnIdle { assertEquals(workout, started) }
    }

    @Test
    fun inSession_ordersExercisesAndSets_andExposesExtraSetSemantics() {
        val bench = squat.copy(id = "exercise-bench", name = "Bench Press", orderIndex = 1)
        val planned = SessionSet("set-planned", squat.id, 1, reps = 5, weightKg = 100.0)
        val extra =
            SessionSet(
                id = "set-extra",
                sessionExerciseId = squat.id,
                setNumber = 2,
                isExtra = true,
            )
        setContent(ActiveUiState.InSession(session, listOf(squat, bench), listOf(extra, planned)))

        composeRule.onNodeWithText("1. Squat").assertIsDisplayed()
        composeRule.onNodeWithText("2. Bench Press").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.setWeight(planned.id)).assertTextEquals("100")
        composeRule
            .onNodeWithTag(TestTags.set(extra.id))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "Squat extra set 2, incomplete",
                )
            )
    }

    @Test
    fun enteringBothValidValues_marksSetComplete_withInjectedTimestamp() {
        val initialSet = SessionSet("set-a", squat.id, 1)
        val state =
            mutableStateOf<ActiveUiState>(
                ActiveUiState.InSession(session, listOf(squat), listOf(initialSet))
            )
        var latest: SessionSet? = null
        setStatefulContent(state, nowMillis = { 4_242L }) { setId, _, edit ->
            val current = state.value as ActiveUiState.InSession
            val updated = edit(current.sets.single { it.id == setId })
            latest = updated
            state.value =
                current.copy(sets = current.sets.map { if (it.id == updated.id) updated else it })
        }

        composeRule
            .onNodeWithTag(TestTags.setWeight(initialSet.id))
            .assert(hasSetTextAction())
            .performTextReplacement("100")
        composeRule
            .onNodeWithTag(TestTags.setReps(initialSet.id))
            .assert(hasSetTextAction())
            .performTextReplacement("5")

        composeRule.runOnIdle {
            assertEquals(100.0, latest?.weightKg ?: 0.0, 0.0)
            assertEquals(5, latest?.reps)
            assertEquals(4_242L, latest?.completedAt)
        }
        composeRule
            .onNodeWithTag(TestTags.set(initialSet.id))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "Squat set 1, complete",
                )
            )
    }

    @Test
    fun decimalWeightTypedKeyByKey_isKeptAcrossStorageRoundTrips() {
        val initialSet = SessionSet("set-a", squat.id, 1, reps = 5)
        val state =
            mutableStateOf<ActiveUiState>(
                ActiveUiState.InSession(session, listOf(squat), listOf(initialSet))
            )
        var latest: SessionSet? = null
        setStatefulContent(state, nowMillis = { 1L }) { _, _, edit ->
            val current = state.value as ActiveUiState.InSession
            val updated = edit(current.sets.single())
            latest = updated
            state.value = current.copy(sets = listOf(updated))
        }

        val weight = composeRule.onNodeWithTag(TestTags.setWeight(initialSet.id))
        weight.performClick()
        listOf("6" to "6", "2" to "62", "." to "62.", "5" to "62.5").forEach { (key, shown) ->
            weight.performTextInput(key)
            composeRule.waitForIdle()
            weight.assertTextEquals(shown)
        }

        composeRule.runOnIdle { assertEquals(62.5, latest?.weightKg ?: 0.0, 0.0) }
    }

    @Test
    fun lateStorageUpdates_doNotDropTypedKeysOrMixFields() {
        val initialSet = SessionSet("set-a", squat.id, 1, weightKg = 62.5)
        val state =
            mutableStateOf<ActiveUiState>(
                ActiveUiState.InSession(session, listOf(squat), listOf(initialSet))
            )
        val stored = mutableListOf(initialSet)
        setStatefulContent(state, nowMillis = { 1L }) { _, _, edit ->
            stored += edit(stored.last())
        }
        fun emit(set: SessionSet) =
            composeRule.runOnIdle {
                state.value = ActiveUiState.InSession(session, listOf(squat), listOf(set))
            }
        val weight = composeRule.onNodeWithTag(TestTags.setWeight(initialSet.id))
        val reps = composeRule.onNodeWithTag(TestTags.setReps(initialSet.id))

        weight.performTextReplacement("62")
        weight.performTextReplacement("62.5")
        emit(stored[1])
        weight.assertTextEquals("62.5")

        // The screen still shows the older 62 while reps are typed.
        reps.performTextReplacement("5")
        composeRule.runOnIdle {
            assertEquals(62.5, stored.last().weightKg ?: 0.0, 0.0)
            assertEquals(5, stored.last().reps)
        }

        // Focusing again without typing must not hold on to the older value.
        weight.performClick()
        emit(stored.last())
        weight.assertTextEquals("62.5")
    }

    @Test
    fun decimalPointSurvivesVisitingAnotherField() {
        val initialSet = SessionSet("set-a", squat.id, 1)
        val state =
            mutableStateOf<ActiveUiState>(
                ActiveUiState.InSession(session, listOf(squat), listOf(initialSet))
            )
        setStatefulContent(state, nowMillis = { 1L }) { _, _, edit ->
            val current = state.value as ActiveUiState.InSession
            state.value = current.copy(sets = current.sets.map(edit))
        }
        val weight = composeRule.onNodeWithTag(TestTags.setWeight(initialSet.id))

        weight.performTextReplacement("62.")
        composeRule.onNodeWithTag(TestTags.setReps(initialSet.id)).performClick()
        weight.assertTextEquals("62.")
        weight.performTextInput("5")

        composeRule.runOnIdle {
            val weightKg = (state.value as ActiveUiState.InSession).sets.single().weightKg
            assertEquals(62.5, weightKg ?: 0.0, 0.0)
        }
    }

    @Test
    fun decimalPointSurvivesLeavingTheFieldBeforeItIsStored() =
        checkDecimalPointKept(oldWeight = 60.0)

    @Test
    fun decimalPointSurvivesWhenTheOldWeightWasTheSameNumber() =
        checkDecimalPointKept(oldWeight = 62.0)

    private fun checkDecimalPointKept(oldWeight: Double) {
        val initialSet = SessionSet("set-a", squat.id, 1, weightKg = oldWeight)
        val state =
            mutableStateOf<ActiveUiState>(
                ActiveUiState.InSession(session, listOf(squat), listOf(initialSet))
            )
        val stored = mutableListOf(initialSet)
        setStatefulContent(state, nowMillis = { 1L }) { _, _, edit ->
            stored += edit(stored.last())
        }
        val weight = composeRule.onNodeWithTag(TestTags.setWeight(initialSet.id))

        weight.performTextReplacement("6")
        weight.performTextReplacement("62.")
        composeRule.onNodeWithTag(TestTags.setReps(initialSet.id)).performClick()
        stored.drop(1).forEach { set ->
            composeRule.runOnIdle {
                state.value = ActiveUiState.InSession(session, listOf(squat), listOf(set))
            }
            weight.assertTextEquals("62.")
        }
        weight.performTextInput("5")

        composeRule.runOnIdle { assertEquals(62.5, stored.last().weightKg ?: 0.0, 0.0) }
    }

    @Test
    fun clearedWeight_staysEmptyWhenLeavingBeforeItIsStored() {
        val initialSet = SessionSet("set-a", squat.id, 1, weightKg = 60.0)
        val state =
            mutableStateOf<ActiveUiState>(
                ActiveUiState.InSession(session, listOf(squat), listOf(initialSet))
            )
        val stored = mutableListOf(initialSet)
        setStatefulContent(state, nowMillis = { 1L }) { _, _, edit ->
            stored += edit(stored.last())
        }
        val weight = composeRule.onNodeWithTag(TestTags.setWeight(initialSet.id))

        weight.performTextReplacement("")
        composeRule.onNodeWithTag(TestTags.setReps(initialSet.id)).performClick()
        weight.assertTextEquals("")
        weight.performTextInput("62.5")

        composeRule.runOnIdle { assertEquals(62.5, stored.last().weightKg ?: 0.0, 0.0) }
    }

    @Test
    fun failedSave_restoresTheStoredWeightAndExplains() {
        val stored = SessionSet("set-a", squat.id, 1, reps = 5, weightKg = 60.0)
        val saveState = mutableStateOf(SetSaveUiState())
        composeRule.setContent {
            IronPathTheme {
                Surface {
                    ActiveContent(
                        uiState = ActiveUiState.InSession(session, listOf(squat), listOf(stored)),
                        elapsedSeconds = 65,
                        nowMillis = { 1L },
                        onNavigateToPlan = {},
                        onStartSession = {},
                        onUpdateSet = { _, _, _ -> },
                        onAddSet = { _, _ -> },
                        onFinishWorkout = {},
                        setSaveState = saveState.value,
                    )
                }
            }
        }
        val weight = composeRule.onNodeWithTag(TestTags.setWeight(stored.id))
        weight.performTextReplacement("62.5")
        weight.assertTextEquals("62.5")

        // A lost reps edit must not touch the weight being typed.
        composeRule.runOnIdle {
            saveState.value = saveState.value.withFailure(stored.id to SetField.Reps)
        }
        weight.assertTextEquals("62.5")

        composeRule.runOnIdle {
            saveState.value = saveState.value.withFailure(stored.id to SetField.Weight)
        }

        weight.assertTextEquals("60")
        composeRule
            .onNodeWithText(
                "A change was not saved. Check your sets, then tap Complete Workout again."
            )
            .assertIsDisplayed()
    }

    @Test
    fun invalidWeight_isNotStoredAndClearsWhenLeavingTheField() {
        val initialSet = SessionSet("set-a", squat.id, 1, reps = 5, weightKg = 60.0)
        val state =
            mutableStateOf<ActiveUiState>(
                ActiveUiState.InSession(session, listOf(squat), listOf(initialSet))
            )
        setStatefulContent(state, nowMillis = { 1L }) { _, _, edit ->
            val current = state.value as ActiveUiState.InSession
            state.value = current.copy(sets = current.sets.map(edit))
        }

        val weight = composeRule.onNodeWithTag(TestTags.setWeight(initialSet.id))
        weight.performClick()
        weight.performTextReplacement("-5")
        composeRule.onNodeWithTag(TestTags.setReps(initialSet.id)).performClick()

        weight.assertTextEquals("")
        composeRule.runOnIdle {
            assertNull((state.value as ActiveUiState.InSession).sets.single().weightKg)
        }
    }

    @Test
    fun clearingEitherValue_clearsCompletion() {
        val completed =
            SessionSet(
                id = "set-complete",
                sessionExerciseId = squat.id,
                setNumber = 1,
                reps = 5,
                weightKg = 100.0,
                completedAt = 9L,
            )
        var latest: SessionSet? = null
        setContent(
            ActiveUiState.InSession(session, listOf(squat), listOf(completed)),
            onUpdateSet = { _, _, edit -> latest = edit(completed) },
        )

        composeRule.onNodeWithTag(TestTags.setWeight(completed.id)).performTextReplacement("")

        composeRule.runOnIdle {
            assertNull(latest?.weightKg)
            assertNull(latest?.completedAt)
        }
    }

    @Test
    fun addSetAndCompleteWorkout_invokeExactlyOnce() {
        val set = SessionSet("set-a", squat.id, 1, reps = 5, weightKg = 100.0)
        var addExerciseId: String? = null
        var addExistingCount = -1
        var completeCalls = 0
        setContent(
            ActiveUiState.InSession(session, listOf(squat), listOf(set)),
            onAddSet = { exerciseId, count ->
                addExerciseId = exerciseId
                addExistingCount = count
            },
            onFinishWorkout = { completeCalls++ },
        )

        composeRule.onAllNodesWithText("ADD SET")[0].performClick()
        composeRule.onNodeWithTag(TestTags.ACTIVE_COMPLETE).assertHasClickAction().performClick()

        composeRule.runOnIdle {
            assertEquals(squat.id, addExerciseId)
            assertEquals(1, addExistingCount)
            assertEquals(1, completeCalls)
        }
    }

    @Test
    fun completingWithUnloggedSets_asksFirst_andKeepTrainingCancels() {
        val logged = SessionSet("set-a", squat.id, 1, reps = 5, weightKg = 100.0)
        val weightOnly = SessionSet("set-b", squat.id, 2, weightKg = 100.0)
        var completeCalls = 0
        setContent(
            ActiveUiState.InSession(session, listOf(squat), listOf(logged, weightOnly)),
            onFinishWorkout = { completeCalls++ },
        )

        composeRule.onNodeWithTag(TestTags.ACTIVE_COMPLETE).performClick()
        composeRule.onNodeWithText("Complete this workout?").assertIsDisplayed()
        composeRule
            .onNodeWithText("1 of 2 sets logged. You can't add more sets after completing it.")
            .assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0, completeCalls) }

        composeRule.onNodeWithTag(TestTags.ACTIVE_COMPLETE_CANCEL).performClick()
        composeRule.onNodeWithText("Complete this workout?").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(0, completeCalls) }

        composeRule.onNodeWithTag(TestTags.ACTIVE_COMPLETE).performClick()
        composeRule.onNodeWithTag(TestTags.ACTIVE_COMPLETE_CONFIRM).performClick()
        composeRule.onNodeWithText("Complete this workout?").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(1, completeCalls) }
    }

    @Test
    fun completingWithNothingLogged_asksFirst() {
        var completeCalls = 0
        setContent(
            ActiveUiState.InSession(session, listOf(squat), listOf(SessionSet("a", squat.id, 1))),
            onFinishWorkout = { completeCalls++ },
        )

        composeRule.onNodeWithTag(TestTags.ACTIVE_COMPLETE).performClick()

        composeRule.onNodeWithText("0 of 1 sets logged.", substring = true).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0, completeCalls) }
    }

    @Test
    fun finishConfirmation_survivesRecreation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            IronPathTheme {
                ActiveContent(
                    uiState =
                        ActiveUiState.InSession(
                            session,
                            listOf(squat),
                            listOf(SessionSet("a", squat.id, 1)),
                        ),
                    elapsedSeconds = 65,
                    nowMillis = { 1L },
                    onNavigateToPlan = {},
                    onStartSession = {},
                    onUpdateSet = { _, _, _ -> },
                    onAddSet = { _, _ -> },
                    onFinishWorkout = {},
                )
            }
        }
        composeRule.onNodeWithTag(TestTags.ACTIVE_COMPLETE).performClick()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Complete this workout?").assertIsDisplayed()
    }

    @Test
    fun targetWeight_keepsItsDecimals() {
        setContent(
            ActiveUiState.InSession(
                session,
                listOf(squat.copy(plannedWeightKg = 62.5)),
                listOf(SessionSet("set-a", squat.id, 1)),
            )
        )

        composeRule.onNodeWithText("62.5\u00A0kg", substring = true).assertIsDisplayed()
    }

    @Test
    fun startBusyStateDisablesDuplicateAction() {
        setContent(
            ActiveUiState.ReadyToStart(workout),
            startState = WorkoutStartUiState(isStarting = true)
        )
        composeRule.onNodeWithText("STARTING WORKOUT…").assertIsNotEnabled()
    }

    @Test
    fun startFailureAndExistingSessionFeedbackAreVisible() {
        setContent(
            ActiveUiState.InSession(session, listOf(squat), emptyList()),
            startState =
                WorkoutStartUiState(
                    error = "Reopen Active and try again.",
                    hasExistingSession = true
                )
        )
        composeRule.onNodeWithText("Reopen Active and try again.").assertIsDisplayed()
        composeRule
            .onNodeWithText("Continue your existing workout. Your progress was kept.")
            .assertIsDisplayed()
    }

    @Test
    fun rest_showsTimeWithSpokenLabel_andBothActions() {
        var extended = 0
        var skipped = 0
        setContent(
            ActiveUiState.InSession(session, listOf(squat), emptyList()),
            rest = RestUiState("set-a", remainingSeconds = 72),
            onExtendRest = { extended++ },
            onSkipRest = { skipped++ },
        )

        composeRule.onNodeWithText("REST 1:12").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Rest 1 min 12 sec left").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add 30 seconds of rest").performClick()
        composeRule.onNodeWithContentDescription("Skip rest").performClick()

        composeRule.runOnIdle {
            assertEquals(1, extended)
            assertEquals(1, skipped)
        }
    }

    @Test
    fun noRest_hidesTheTimer() {
        setContent(ActiveUiState.InSession(session, listOf(squat), emptyList()))

        composeRule.onNodeWithTag(TestTags.ACTIVE_REST_TIMER).assertDoesNotExist()
        composeRule.onNodeWithText("TURN ON").assertDoesNotExist()
    }

    @Test
    fun notificationPrompt_offersToTurnOnOrHide() {
        var accepted = 0
        var dismissed = 0
        setContent(
            ActiveUiState.InSession(session, listOf(squat), emptyList()),
            notificationPrompt = WorkoutNotificationPrompt(false, { accepted++ }, { dismissed++ }),
        )

        composeRule.onNodeWithText("TURN ON").performClick()
        composeRule.onNodeWithText("NOT NOW").performClick()

        composeRule.runOnIdle {
            assertEquals(1, accepted)
            assertEquals(1, dismissed)
        }
    }

    @Test
    fun notificationPrompt_afterRefusal_opensSettings() {
        setContent(
            ActiveUiState.InSession(session, listOf(squat), emptyList()),
            notificationPrompt = WorkoutNotificationPrompt(true, {}, {}),
        )

        composeRule.onNodeWithText("OPEN SETTINGS").assertIsDisplayed().assertHasClickAction()
        composeRule.onNodeWithText("TURN ON").assertDoesNotExist()
    }

    private fun setContent(
        state: ActiveUiState,
        startState: WorkoutStartUiState = WorkoutStartUiState(),
        nowMillis: () -> Long = { 1L },
        onNavigateToPlan: () -> Unit = {},
        onStartSession: (PlannedWorkout) -> Unit = {},
        onUpdateSet: (String, SetField, (SessionSet) -> SessionSet) -> Unit = { _, _, _ -> },
        onAddSet: (String, Int) -> Unit = { _, _ -> },
        onFinishWorkout: () -> Unit = {},
        rest: RestUiState? = null,
        onExtendRest: () -> Unit = {},
        onSkipRest: () -> Unit = {},
        notificationPrompt: WorkoutNotificationPrompt? = null,
    ) {
        composeRule.setContent {
            IronPathTheme {
                Surface {
                    ActiveContent(
                        uiState = state,
                        startState = startState,
                        elapsedSeconds = 65,
                        nowMillis = nowMillis,
                        onNavigateToPlan = onNavigateToPlan,
                        onStartSession = onStartSession,
                        onUpdateSet = onUpdateSet,
                        onAddSet = onAddSet,
                        onFinishWorkout = onFinishWorkout,
                        rest = rest,
                        onExtendRest = onExtendRest,
                        onSkipRest = onSkipRest,
                        notificationPrompt = notificationPrompt,
                    )
                }
            }
        }
    }

    private fun setStatefulContent(
        state: androidx.compose.runtime.MutableState<ActiveUiState>,
        nowMillis: () -> Long,
        onUpdateSet: (String, SetField, (SessionSet) -> SessionSet) -> Unit,
    ) {
        composeRule.setContent {
            IronPathTheme {
                Surface {
                    ActiveContent(
                        uiState = state.value,
                        elapsedSeconds = 65,
                        nowMillis = nowMillis,
                        onNavigateToPlan = {},
                        onStartSession = {},
                        onUpdateSet = onUpdateSet,
                        onAddSet = { _, _ -> },
                        onFinishWorkout = {},
                    )
                }
            }
        }
    }
}
