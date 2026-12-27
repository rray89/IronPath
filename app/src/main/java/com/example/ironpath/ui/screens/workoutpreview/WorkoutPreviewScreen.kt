package com.example.ironpath.ui.screens.workoutpreview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ironpath.data.local.entity.PlannedExercise
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WorkoutStatus
import com.example.ironpath.data.media.ExerciseMedia
import com.example.ironpath.ui.components.GreenGradientButton
import com.example.ironpath.ui.screens.WorkoutStartUiState
import com.example.ironpath.ui.screens.home.dayOfWeekAbbrev
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.IronPathTheme
import com.example.ironpath.ui.theme.SurfaceContainerLow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun WorkoutPreviewScreen(
    onBack: () -> Unit,
    onStarted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutPreviewViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val startState by viewModel.startState.collectAsStateWithLifecycle()

    WorkoutPreviewContent(
        uiState = uiState,
        startState = startState,
        onBack = onBack,
        onStart = { viewModel.startWorkout(onStarted) },
        modifier = modifier,
    )
}

@Composable
internal fun WorkoutPreviewContent(
    uiState: WorkoutPreviewUiState,
    onBack: () -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    startState: WorkoutStartUiState = WorkoutStartUiState(),
) {
    when (uiState) {
        WorkoutPreviewUiState.Loading -> {
            Box(
                modifier.fillMaxSize().testTag(TestTags.WORKOUT_PREVIEW_LOADING),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
        WorkoutPreviewUiState.NotFound -> WorkoutPreviewNotFound(onBack, modifier)
        is WorkoutPreviewUiState.Ready ->
            WorkoutPreviewReady(
                state = uiState,
                startState = startState,
                onStart = onStart,
                modifier = modifier,
            )
    }
}

@Composable
private fun WorkoutPreviewNotFound(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "WORKOUT NOT FOUND",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "This workout is no longer available in the accepted plan.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            GreenGradientButton(
                text = "Go Back",
                onClick = onBack,
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

@Composable
private fun WorkoutPreviewReady(
    state: WorkoutPreviewUiState.Ready,
    startState: WorkoutStartUiState,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var openExerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    val openExercise = state.exercises.firstOrNull { it.id == openExerciseId }
    val openMedia = openExercise?.let { state.media[it.id] }
    if (openExercise != null && openMedia != null) {
        ExerciseMediaDialog(
            exerciseName = openExercise.name,
            media = openMedia,
            onDismiss = { openExerciseId = null },
        )
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
    ) {
        Spacer(Modifier.height(24.dp))

        Text(
            text = state.workout.title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text =
                "${dayOfWeekAbbrev(state.workout.dayOfWeek)} · ${formatWorkoutDate(state.workout.scheduledDate)}",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(24.dp))

        GreenGradientButton(
            text =
                when {
                    startState.isStarting -> "Starting Workout…"
                    state.hasActiveSession || startState.hasExistingSession ->
                        "Continue Active Workout"
                    else -> "Start Workout"
                },
            onClick = onStart,
            modifier = Modifier.heightIn(min = 48.dp),
            enabled =
                !startState.isStarting &&
                    (state.canStart || state.hasActiveSession || startState.hasExistingSession),
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.surface,
                )
            },
        )
        Spacer(Modifier.height(20.dp))

        startState.error?.let { error ->
            Text(text = error, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(20.dp))
        }
        if (state.hasActiveSession || startState.hasExistingSession) {
            Text(
                text = "Your active workout was kept. Continue it before starting another workout.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
        }

        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .background(SurfaceContainerLow, RoundedCornerShape(4.dp))
                    .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.FitnessCenter,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "${state.exercises.size} EXERCISES",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Spacer(Modifier.height(18.dp))

        if (state.exercises.isEmpty()) {
            Text(
                text = "No exercises are attached to this workout.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.exercises.forEachIndexed { index, exercise ->
                PreviewExerciseRow(
                    index = index + 1,
                    exercise = exercise,
                    media = state.media[exercise.id],
                    onOpenMedia = { openExerciseId = exercise.id },
                )
                Spacer(Modifier.height(10.dp))
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PreviewExerciseRow(
    index: Int,
    exercise: PlannedExercise,
    media: ExerciseMedia?,
    onOpenMedia: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(TestTags.planExercise(exercise.id))
                .clip(RoundedCornerShape(4.dp))
                .background(SurfaceContainerLow)
                .then(
                    if (media == null) Modifier
                    else
                        Modifier.clickable(
                            onClickLabel = "Show the movement",
                            role = Role.Button,
                            onClick = onOpenMedia,
                        )
                )
                .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExerciseThumbnail(media)

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = index.toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = exercise.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text =
                    "${exercise.sets} sets · ${exercise.reps} reps · ${formatWeight(exercise.weightKg)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatWorkoutDate(scheduledDate: String): String =
    runCatching {
            LocalDate.parse(scheduledDate)
                .format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
        }
        .getOrElse { scheduledDate }

private fun formatWeight(weightKg: Double): String =
    if (weightKg <= 0.0) {
        "bodyweight"
    } else if (weightKg % 1.0 == 0.0) {
        "${weightKg.toInt()} kg"
    } else {
        "$weightKg kg"
    }

@Preview(showBackground = true)
@Composable
private fun PreviewWorkoutPreviewReady() {
    IronPathTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            WorkoutPreviewContent(
                uiState =
                    WorkoutPreviewUiState.Ready(
                        workout =
                            PlannedWorkout(
                                id = "w1",
                                weeklyPlanId = "plan1",
                                dayOfWeek = 3,
                                scheduledDate = "2026-04-15",
                                title = "Push A",
                                status = WorkoutStatus.Upcoming,
                            ),
                        exercises =
                            listOf(
                                PlannedExercise(
                                    id = "preview-exercise-1",
                                    plannedWorkoutId = "w1",
                                    name = "Barbell Bench Press",
                                    sets = 4,
                                    reps = 8,
                                    weightKg = 70.0,
                                    orderIndex = 0,
                                ),
                                PlannedExercise(
                                    id = "preview-exercise-2",
                                    plannedWorkoutId = "w1",
                                    name = "Incline Dumbbell Press",
                                    sets = 3,
                                    reps = 10,
                                    weightKg = 24.0,
                                    orderIndex = 1,
                                ),
                            ),
                        canStart = true,
                        hasActiveSession = false,
                    ),
                onBack = {},
                onStart = {},
            )
        }
    }
}
