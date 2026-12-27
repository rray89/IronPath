package com.example.ironpath.ui.screens.workoutpreview

import android.content.Context
import android.graphics.Color
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.ErrorResult
import coil3.test.FakeImageLoaderEngine
import com.example.ironpath.data.local.entity.PlannedExercise
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WorkoutStatus
import com.example.ironpath.data.media.ExerciseMedia
import com.example.ironpath.ui.screens.WorkoutStartUiState
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.IronPathTheme
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(DelicateCoilApi::class)
@RunWith(AndroidJUnit4::class)
class WorkoutPreviewScreenTest {
    @get:Rule val composeRule = createComposeRule()

    private val workout =
        PlannedWorkout(
            id = "workout-a",
            weeklyPlanId = "plan-a",
            dayOfWeek = 1,
            scheduledDate = "2026-07-13",
            title = "Strength A",
        )

    private val squat =
        PlannedExercise(
            id = "exercise-squat",
            plannedWorkoutId = workout.id,
            name = "Squat",
            sets = 3,
            reps = 5,
            weightKg = 100.0,
            orderIndex = 0,
        )

    @Test
    fun loading_showsProgressState() {
        setContent(WorkoutPreviewUiState.Loading)

        composeRule.onNodeWithTag(TestTags.WORKOUT_PREVIEW_LOADING).assertIsDisplayed()
    }

    @Test
    fun notFound_showsBackAction() {
        var backCalls = 0
        setContent(WorkoutPreviewUiState.NotFound, onBack = { backCalls++ })

        composeRule.onNodeWithText("WORKOUT NOT FOUND").assertIsDisplayed()
        composeRule.onNodeWithText("GO BACK").performClick()

        composeRule.runOnIdle { assertEquals(1, backCalls) }
    }

    @Test
    fun ready_ordersExercises_andInvokesStartExactlyOnceWithoutDuplicateBackAction() {
        val bench =
            squat.copy(
                id = "exercise-bench",
                name = "Bench Press",
                weightKg = 0.0,
                orderIndex = 1,
            )
        var startCalls = 0
        setContent(
            WorkoutPreviewUiState.Ready(
                workout = workout,
                exercises = listOf(squat, bench),
                canStart = true,
                hasActiveSession = false,
            ),
            onStart = { startCalls++ },
        )

        composeRule.onNodeWithTag(TestTags.planExercise(squat.id)).assertIsDisplayed()
        composeRule.onNodeWithText("3 sets · 5 reps · 100 kg").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.planExercise(bench.id)).assertIsDisplayed()
        composeRule.onNodeWithText("3 sets · 5 reps · bodyweight").assertIsDisplayed()
        composeRule.onNodeWithText("START WORKOUT").assertIsEnabled().performClick()
        composeRule.onNodeWithContentDescription("Back").assertDoesNotExist()

        composeRule.runOnIdle { assertEquals(1, startCalls) }
    }

    @Test
    fun futureOrCompletedWorkout_disablesStart() {
        setContent(
            WorkoutPreviewUiState.Ready(
                workout = workout.copy(status = WorkoutStatus.Completed),
                exercises = listOf(squat),
                canStart = false,
                hasActiveSession = false,
            )
        )

        composeRule.onNodeWithText("START WORKOUT").assertIsNotEnabled()
    }

    @Test
    fun activeSession_offersContinuation_andExplainsPreservedProgress() {
        setContent(
            WorkoutPreviewUiState.Ready(
                workout = workout,
                exercises = listOf(squat),
                canStart = false,
                hasActiveSession = true,
            )
        )

        composeRule.onNodeWithText("CONTINUE ACTIVE WORKOUT").assertIsEnabled()
        composeRule.onNodeWithText("START WORKOUT").assertDoesNotExist()
        composeRule
            .onNodeWithText(
                "Your active workout was kept. Continue it before starting another workout."
            )
            .assertIsDisplayed()
    }

    @Test
    fun readyWithNoExercises_showsEmptySnapshotCopy() {
        setContent(
            WorkoutPreviewUiState.Ready(
                workout = workout,
                exercises = emptyList(),
                canStart = true,
                hasActiveSession = false,
            )
        )

        composeRule.onNodeWithText("0 EXERCISES").assertIsDisplayed()
        composeRule.onNodeWithText("No exercises are attached to this workout.").assertIsDisplayed()
    }

    @Test
    fun busyStateDisablesStart_andFailureShowsRetryAction() {
        val state = androidx.compose.runtime.mutableStateOf(WorkoutStartUiState(isStarting = true))
        composeRule.setContent {
            IronPathTheme {
                Surface {
                    WorkoutPreviewContent(
                        uiState = WorkoutPreviewUiState.Ready(workout, listOf(squat), true, false),
                        startState = state.value,
                        onBack = {},
                        onStart = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText("STARTING WORKOUT…").assertIsNotEnabled()
        composeRule.runOnIdle {
            state.value = WorkoutStartUiState(error = "Could not start. Try again.")
        }
        composeRule.onNodeWithText("Could not start. Try again.").assertIsDisplayed()
        composeRule.onNodeWithText("START WORKOUT").assertIsEnabled()
    }

    @Test
    fun exerciseWithPicture_opensLargeView_andOnlyThenRequestsTheLargeFile() {
        val requested = installPictures()
        setContent(readyWithPicture())

        composeRule.waitUntil { SQUAT_MEDIA.thumbnailUrl in requested }
        composeRule.runOnIdle { assertEquals(false, SQUAT_MEDIA.animationUrl in requested) }

        composeRule
            .onNodeWithTag(TestTags.planExercise(squat.id))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()

        composeRule
            .onNodeWithContentDescription("Squat, start and end positions")
            .assertIsDisplayed()
        composeRule.waitUntil { SQUAT_MEDIA.animationUrl in requested }
        composeRule
            .onNodeWithText("Drawing by Everkinetic, CC BY-SA 4.0, modified.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("CLOSE").performClick()
        composeRule.onNodeWithTag(TestTags.EXERCISE_MEDIA_DIALOG).assertDoesNotExist()
    }

    @Test
    fun exerciseWithoutPicture_isNotClickable_andStillShowsItsTarget() {
        setContent(WorkoutPreviewUiState.Ready(workout, listOf(squat), true, false))

        composeRule.onNodeWithTag(TestTags.planExercise(squat.id)).assertHasNoClickAction()
        composeRule.onNodeWithText("3 sets · 5 reps · 100 kg").assertIsDisplayed()
    }

    @Test
    fun largePictureFailure_explainsAndCanBeRetried() {
        val offline = AtomicBoolean(true)
        installPictures(offline)
        setContent(readyWithPicture())

        composeRule.onNodeWithTag(TestTags.planExercise(squat.id)).performClick()
        val error = "The picture could not be loaded. Check your connection."
        composeRule.waitUntil {
            composeRule.onAllNodesWithText(error).fetchSemanticsNodes().isNotEmpty()
        }

        offline.set(false)
        composeRule.onNodeWithText("TRY AGAIN").performClick()
        composeRule
            .onNodeWithContentDescription("Squat, start and end positions")
            .assertIsDisplayed()
        composeRule.onNodeWithText(error).assertDoesNotExist()
    }

    @Test
    fun largeView_survivesRecreation() {
        installPictures()
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            IronPathTheme {
                Surface { WorkoutPreviewContent(readyWithPicture(), onBack = {}, onStart = {}) }
            }
        }
        composeRule.onNodeWithTag(TestTags.planExercise(squat.id)).performClick()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithTag(TestTags.EXERCISE_MEDIA_DIALOG).assertIsDisplayed()
    }

    @Test
    fun rowWithPicture_compactScreenAt200Percent_staysReachable() {
        installPictures()
        setCompactLargeTextContent {
            WorkoutPreviewContent(readyWithPicture(), onBack = {}, onStart = {})
        }

        composeRule
            .onNodeWithTag(TestTags.planExercise(squat.id))
            .performScrollTo()
            .assertIsDisplayed()
            .assertHasClickAction()
    }

    // The test's screen size and font scale do not reach a Dialog window, so test its content.
    @Test
    fun largeView_compactScreenAt200Percent_keepsCloseReachable() {
        installPictures()
        var closeCalls = 0
        setCompactLargeTextContent {
            ExerciseMediaContent("Squat", SQUAT_MEDIA, onDismiss = { closeCalls++ })
        }

        composeRule
            .onNodeWithText("CLOSE")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.runOnIdle { assertEquals(1, closeCalls) }
    }

    @Test
    fun largeView_licenseActionOpensTheLicense() {
        installPictures()
        val opened = mutableListOf<String>()
        val uriHandler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                IronPathTheme { ExerciseMediaContent("Squat", SQUAT_MEDIA, onDismiss = {}) }
            }
        }

        composeRule.onNodeWithText("VIEW LICENSE").performClick()

        composeRule.runOnIdle {
            assertEquals(listOf("https://creativecommons.org/licenses/by-sa/4.0/"), opened)
        }
    }

    private fun setCompactLargeTextContent(content: @Composable () -> Unit) {
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 480.dp)) then
                    DeviceConfigurationOverride.FontScale(2f)
            ) {
                IronPathTheme { Surface(content = content) }
            }
        }
    }

    private fun readyWithPicture() =
        WorkoutPreviewUiState.Ready(
            workout = workout,
            exercises = listOf(squat),
            canStart = true,
            hasActiveSession = false,
            media = mapOf(squat.id to SQUAT_MEDIA),
        )

    /** Replaces the network with fixed results and returns the addresses that were requested. */
    private fun installPictures(offline: AtomicBoolean = AtomicBoolean(false)): Set<Any> {
        val requested = ConcurrentHashMap.newKeySet<Any>()
        val engine =
            FakeImageLoaderEngine.Builder()
                .intercept(
                    predicate = {
                        requested += it
                        offline.get()
                    },
                    interceptor = {
                        ErrorResult(image = null, request = it.request, throwable = IOException())
                    },
                )
                .default(ColorImage(Color.GRAY, width = 64, height = 64))
                .build()
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(ApplicationProvider.getApplicationContext<Context>())
                .components { add(engine) }
                .build()
        )
        return requested
    }

    @After fun resetPictures() = SingletonImageLoader.reset()

    private companion object {
        val SQUAT_MEDIA =
            ExerciseMedia(
                thumbnailUrl = "https://example.test/squat-thumb.png",
                animationUrl = "https://example.test/squat.gif",
            )
    }

    private fun setContent(
        state: WorkoutPreviewUiState,
        startState: WorkoutStartUiState = WorkoutStartUiState(),
        onBack: () -> Unit = {},
        onStart: () -> Unit = {},
    ) {
        composeRule.setContent {
            IronPathTheme {
                Surface {
                    WorkoutPreviewContent(
                        uiState = state,
                        startState = startState,
                        onBack = onBack,
                        onStart = onStart,
                    )
                }
            }
        }
    }
}
