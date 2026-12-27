package com.example.ironpath.ui.screens.active

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ironpath.data.local.entity.ActiveSession
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.SessionExercise
import com.example.ironpath.data.local.entity.SessionSet
import com.example.ironpath.domain.session.SessionSetInput
import com.example.ironpath.ui.components.GreenGradientButton
import com.example.ironpath.ui.components.IronPathMark
import com.example.ironpath.ui.components.weightNumberText
import com.example.ironpath.ui.screens.WorkoutStartUiState
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.IronPathTheme
import com.example.ironpath.ui.theme.SurfaceContainerHigh
import com.example.ironpath.ui.theme.SurfaceContainerLow

// -- Production entry point --

@Composable
fun ActiveScreen(
    onNavigateToPlan: () -> Unit,
    onWorkoutComplete: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ActiveViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val elapsed by viewModel.elapsedSeconds.collectAsStateWithLifecycle()
    val setSaveState by viewModel.setSaveState.collectAsStateWithLifecycle()
    val startState by viewModel.startState.collectAsStateWithLifecycle()
    val rest by viewModel.rest.collectAsStateWithLifecycle()
    val notificationPrompt =
        rememberWorkoutNotificationPrompt(
            sessionId = (uiState as? ActiveUiState.InSession)?.session?.id,
            onTurnedOn = viewModel::onNotificationsTurnedOn,
        )

    ActiveContent(
        uiState = uiState,
        startState = startState,
        elapsedSeconds = elapsed,
        nowMillis = viewModel::nowMillis,
        onNavigateToPlan = onNavigateToPlan,
        onStartSession = viewModel::startSession,
        onUpdateSet = viewModel::updateSet,
        onAddSet = viewModel::addExtraSet,
        onFinishWorkout = { viewModel.finishWorkout(onWorkoutComplete) },
        modifier = modifier,
        setSaveState = setSaveState,
        rest = rest,
        onExtendRest = viewModel::extendRest,
        onSkipRest = viewModel::skipRest,
        notificationPrompt = notificationPrompt,
    )
}

// -- Pure render composable --

@Composable
internal fun ActiveContent(
    uiState: ActiveUiState,
    elapsedSeconds: Long,
    nowMillis: () -> Long,
    onNavigateToPlan: () -> Unit,
    onStartSession: (PlannedWorkout) -> Unit,
    onUpdateSet: (setId: String, field: SetField, edit: (SessionSet) -> SessionSet) -> Unit,
    onAddSet: (String, Int) -> Unit,
    onFinishWorkout: () -> Unit,
    modifier: Modifier = Modifier,
    startState: WorkoutStartUiState = WorkoutStartUiState(),
    setSaveState: SetSaveUiState = SetSaveUiState(),
    rest: RestUiState? = null,
    onExtendRest: () -> Unit = {},
    onSkipRest: () -> Unit = {},
    notificationPrompt: WorkoutNotificationPrompt? = null,
) {
    Column(modifier.fillMaxSize()) {
        startState.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
        }
        if (uiState is ActiveUiState.InSession && setSaveState.hasUnsavedEdits) {
            Text(
                "A change was not saved. Check your sets, then tap Complete Workout again.",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(24.dp),
            )
        }
        if (startState.hasExistingSession) {
            Text(
                "Continue your existing workout. Your progress was kept.",
                modifier = Modifier.padding(24.dp)
            )
        }
        // Outside the scrolling list, so it stays visible at a later exercise.
        if (uiState is ActiveUiState.InSession && rest != null) {
            RestTimerBar(rest.remainingSeconds, onExtendRest, onSkipRest)
        }
        Box(Modifier.weight(1f)) {
            when (uiState) {
                ActiveUiState.Loading -> {
                    Box(
                        Modifier.fillMaxSize().testTag(TestTags.ACTIVE_LOADING),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                ActiveUiState.NoPlan -> ActiveNoPlanState(onNavigateToPlan, Modifier)
                is ActiveUiState.RestDay -> ActiveRestDayState(uiState.nextWorkoutDay, Modifier)
                is ActiveUiState.ReadyToStart ->
                    ActiveReadyState(
                        uiState.workout,
                        onStartSession,
                        startState.isStarting,
                        Modifier
                    )
                is ActiveUiState.InSession ->
                    ActiveSessionState(
                        session = uiState.session,
                        exercises = uiState.exercises,
                        sets = uiState.sets,
                        elapsedSeconds = elapsedSeconds,
                        setSaveState = setSaveState,
                        nowMillis = nowMillis,
                        onUpdateSet = onUpdateSet,
                        onAddSet = onAddSet,
                        onFinishWorkout = onFinishWorkout,
                        notificationPrompt = notificationPrompt,
                        modifier = Modifier,
                    )
            }
        }
    }
}

// -- No Plan State --

@Composable
private fun ActiveNoPlanState(
    onNavigateToPlan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IronPathMark()

        Spacer(Modifier.height(24.dp))

        Text(
            text = "NO WORKOUT READY YET",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Create your next week in Plan\nbefore starting a session.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(24.dp))

        GreenGradientButton(
            text = "Open Plan",
            onClick = onNavigateToPlan,
        )
    }
}

// -- Rest Day State --

@Composable
private fun ActiveRestDayState(
    nextWorkoutDay: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IronPathMark()

        Spacer(Modifier.height(24.dp))

        Text(
            text = "NO WORKOUT TODAY",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (nextWorkoutDay != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Your next workout is on $nextWorkoutDay.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// -- Ready to Start State --

@Composable
private fun ActiveReadyState(
    workout: PlannedWorkout,
    onStart: (PlannedWorkout) -> Unit,
    isStarting: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "TODAY'S WORKOUT",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = workout.title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(Modifier.height(24.dp))

        GreenGradientButton(
            text = if (isStarting) "Starting Workout…" else "Start Workout",
            enabled = !isStarting,
            onClick = { onStart(workout) },
        )
    }
}

// -- In-Session State --

@Composable
private fun ActiveSessionState(
    setSaveState: SetSaveUiState,
    session: ActiveSession,
    exercises: List<SessionExercise>,
    sets: List<SessionSet>,
    elapsedSeconds: Long,
    nowMillis: () -> Long,
    onUpdateSet: (setId: String, field: SetField, edit: (SessionSet) -> SessionSet) -> Unit,
    onAddSet: (String, Int) -> Unit,
    onFinishWorkout: () -> Unit,
    notificationPrompt: WorkoutNotificationPrompt?,
    modifier: Modifier = Modifier,
) {
    var confirmingFinish by rememberSaveable(session.id) { mutableStateOf(false) }
    val loggedSets = sets.count { it.isLogged() }
    if (confirmingFinish) {
        FinishWorkoutDialog(
            loggedSets = loggedSets,
            totalSets = sets.size,
            onConfirm = {
                confirmingFinish = false
                onFinishWorkout()
            },
            onDismiss = { confirmingFinish = false },
        )
    }
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
    ) {
        // Header: title + timer
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = session.workoutTitle.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = formatElapsed(elapsedSeconds),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(8.dp))

        notificationPrompt?.let {
            WorkoutNotificationRow(it)
            Spacer(Modifier.height(16.dp))
        }

        // Exercise list
        exercises.forEachIndexed { index, exercise ->
            val exerciseSets =
                sets.filter { it.sessionExerciseId == exercise.id }.sortedBy { it.setNumber }

            ExerciseSection(
                index = index + 1,
                exercise = exercise,
                sets = exerciseSets,
                setSaveState = setSaveState,
                onUpdateSet = onUpdateSet,
                nowMillis = nowMillis,
                onAddSet = { onAddSet(exercise.id, exerciseSets.size) },
            )

            Spacer(Modifier.height(20.dp))
        }

        Spacer(Modifier.height(16.dp))

        // Finish Workout button
        GreenGradientButton(
            text = "Complete Workout",
            onClick = {
                if (sets.isNotEmpty() && loggedSets == sets.size) onFinishWorkout()
                else confirmingFinish = true
            },
            modifier = Modifier.testTag(TestTags.ACTIVE_COMPLETE),
        )

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun RestTimerBar(remainingSeconds: Long, onExtend: () -> Unit, onSkip: () -> Unit) {
    // FlowRow moves the buttons below the time when large text leaves no room beside it.
    FlowRow(
        modifier =
            Modifier.fillMaxWidth()
                .background(SurfaceContainerHigh)
                .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "REST ${formatRest(remainingSeconds)}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier =
                Modifier.testTag(TestTags.ACTIVE_REST_TIMER).semantics {
                    contentDescription = restDescription(remainingSeconds)
                },
        )
        Row {
            TextButton(
                onClick = onExtend,
                modifier = Modifier.semantics { contentDescription = "Add 30 seconds of rest" },
            ) {
                Text("+30 S")
            }
            TextButton(
                onClick = onSkip,
                modifier = Modifier.semantics { contentDescription = "Skip rest" },
            ) {
                Text("SKIP")
            }
        }
    }
}

private fun formatRest(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)

private fun restDescription(seconds: Long): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return listOfNotNull(
            "Rest",
            "$minutes min".takeIf { minutes > 0 },
            "$rest sec".takeIf { rest > 0 },
            "left",
        )
        .joinToString(" ")
}

@Composable
private fun WorkoutNotificationRow(prompt: WorkoutNotificationPrompt) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .background(SurfaceContainerLow, RoundedCornerShape(4.dp))
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp),
    ) {
        Text(
            text = "Show your next set and rest timer in a notification while you train.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        FlowRow {
            TextButton(onClick = prompt.onAccept) {
                Text(if (prompt.opensSettings) "OPEN SETTINGS" else "TURN ON")
            }
            TextButton(onClick = prompt.onDismiss) { Text("NOT NOW") }
        }
    }
}

/** Shown only when some sets are not logged, because a completed workout cannot be reopened. */
@Composable
private fun FinishWorkoutDialog(
    loggedSets: Int,
    totalSets: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Complete this workout?") },
        text = {
            Text(
                "$loggedSets of $totalSets sets logged. " +
                    "You can't add more sets after completing it.",
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag(TestTags.ACTIVE_COMPLETE_CONFIRM),
            ) {
                Text("COMPLETE")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(TestTags.ACTIVE_COMPLETE_CANCEL),
            ) {
                Text("KEEP TRAINING")
            }
        },
    )
}

private fun SessionSet.isLogged(): Boolean = reps != null && weightKg != null

/**
 * Sizes of the set table. The narrow columns follow the header text, so "SET" and "DONE" stay on
 * one line. With large text the target no longer fits beside the inputs and moves above the table.
 */
private data class SetTableLayout(
    val setWidth: Dp,
    val doneWidth: Dp,
    val targetInTable: Boolean,
)

@Composable
private fun setTableLayout(): SetTableLayout {
    val density = LocalDensity.current
    val headerFontSize = MaterialTheme.typography.labelSmall.fontSize
    val headerTextSize = with(density) { headerFontSize.toDp() }
    return SetTableLayout(
        setWidth = maxOf(36.dp, headerTextSize * 2.4f),
        doneWidth = maxOf(40.dp, headerTextSize * 3.4f),
        targetInTable = density.fontScale < LARGE_TEXT_SCALE,
    )
}

private const val LARGE_TEXT_SCALE = 1.3f

/** Non-breaking spaces let the text wrap only between the reps and the weight. */
private fun SessionExercise.targetText(): String =
    "$plannedReps reps @\u00A0${weightNumberText(plannedWeightKg)}\u00A0kg"

@Composable
private fun SetTableHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

@Composable
private fun ExerciseSection(
    setSaveState: SetSaveUiState,
    index: Int,
    exercise: SessionExercise,
    sets: List<SessionSet>,
    onUpdateSet: (setId: String, field: SetField, edit: (SessionSet) -> SessionSet) -> Unit,
    nowMillis: () -> Long,
    onAddSet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layout = setTableLayout()
    val target = exercise.targetText()
    Column(modifier = modifier.fillMaxWidth()) {
        // Exercise name
        Text(
            text = "$index. ${exercise.name}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (!layout.targetInTable) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Target: $target",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))

        // Column headers (spacing matches SetRow layout)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SetTableHeader("SET", Modifier.width(layout.setWidth))
            if (layout.targetInTable) SetTableHeader("TARGET", Modifier.weight(1f))
            SetTableHeader("KG", Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            SetTableHeader("REPS", Modifier.weight(1f))
            Box(
                modifier = Modifier.width(layout.doneWidth),
                contentAlignment = Alignment.Center,
            ) {
                SetTableHeader("DONE")
            }
        }

        Spacer(Modifier.height(4.dp))

        // Set rows
        sets.forEach { set ->
            key(set.id) {
                SetRow(
                    set = set,
                    setSaveState = setSaveState,
                    exerciseName = exercise.name,
                    target = target,
                    layout = layout,
                    onUpdateSet = onUpdateSet,
                    nowMillis = nowMillis,
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        // Add Set
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button, onClick = onAddSet)
                    .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "ADD SET",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SetRow(
    setSaveState: SetSaveUiState,
    set: SessionSet,
    exerciseName: String,
    target: String,
    layout: SetTableLayout,
    onUpdateSet: (setId: String, field: SetField, edit: (SessionSet) -> SessionSet) -> Unit,
    nowMillis: () -> Long,
    modifier: Modifier = Modifier,
) {
    val isDone = set.isLogged()

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(TestTags.set(set.id))
                .semantics {
                    val setLabel =
                        if (set.isExtra) "extra set ${set.setNumber}" else "set ${set.setNumber}"
                    val completion = if (isDone) "complete" else "incomplete"
                    stateDescription = "$exerciseName $setLabel, $completion"
                }
                .background(SurfaceContainerLow, RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Set number
        Text(
            text = set.setNumber.toString(),
            style = MaterialTheme.typography.bodyMedium,
            color =
                if (set.isExtra) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(layout.setWidth),
        )

        // Target
        if (layout.targetInTable) {
            Text(
                text = target,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }

        // Weight input
        CompactNumberField(
            value = set.weightKg?.let(::weightNumberText) ?: "",
            onValueChange = { text ->
                val now = nowMillis()
                onUpdateSet(set.id, SetField.Weight) { SessionSetInput.withWeight(it, text, now) }
            },
            accessibilityLabel = "Weight for $exerciseName set ${set.setNumber}",
            fieldTestTag = TestTags.setWeight(set.id),
            keyboardType = KeyboardType.Decimal,
            parse = SessionSetInput::parseWeight,
            failedSaves = setSaveState.failuresOf(set.id, SetField.Weight),
            modifier = Modifier.weight(1f),
        )

        Spacer(Modifier.width(4.dp))

        // Reps input
        CompactNumberField(
            value = set.reps?.toString() ?: "",
            onValueChange = { text ->
                val now = nowMillis()
                onUpdateSet(set.id, SetField.Reps) { SessionSetInput.withReps(it, text, now) }
            },
            accessibilityLabel = "Repetitions for $exerciseName set ${set.setNumber}",
            fieldTestTag = TestTags.setReps(set.id),
            keyboardType = KeyboardType.Number,
            parse = SessionSetInput::parseReps,
            failedSaves = setSaveState.failuresOf(set.id, SetField.Reps),
            modifier = Modifier.weight(1f),
        )

        // Done indicator (passive — auto-filled when both kg and reps are entered)
        Box(
            modifier = Modifier.width(layout.doneWidth),
            contentAlignment = Alignment.Center,
        ) {
            if (isDone) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun CompactNumberField(
    parse: (String) -> Number?,
    failedSaves: Int,
    value: String,
    onValueChange: (String) -> Unit,
    accessibilityLabel: String,
    fieldTestTag: String,
    keyboardType: KeyboardType,
    modifier: Modifier = Modifier,
) {
    // Use TextFieldValue to preserve cursor position across recompositions
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }

    var isFocused by remember { mutableStateOf(false) }
    var hasTyped by remember { mutableStateOf(false) }

    var seenFailedSaves by remember { mutableStateOf(failedSaves) }

    // Only this field changes its value. After the first key the text stays as typed, because
    // storage may answer late and a number cannot represent "62.". Only a failed save returns to
    // what is stored.
    val typedNumber = parse(tfv.text)
    if (seenFailedSaves != failedSaves) {
        seenFailedSaves = failedSaves
        hasTyped = false
    }
    if (hasTyped) {
        // Invalid text is stored as empty, so show that on leaving the field.
        if (!isFocused && typedNumber == null && tfv.text.isNotEmpty()) tfv = TextFieldValue("")
    } else if (tfv.text != value && (typedNumber == null || typedNumber != parse(value))) {
        tfv = TextFieldValue(value, TextRange(value.length))
    }

    val borderColor =
        if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline

    BasicTextField(
        value = tfv,
        onValueChange = { newTfv ->
            val textChanged = newTfv.text != tfv.text
            tfv = newTfv
            if (textChanged) {
                hasTyped = true
                onValueChange(newTfv.text)
            }
        },
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = accessibilityLabel
                    this[SemanticsProperties.TestTag] = fieldTestTag
                }
                .onFocusChanged { isFocused = it.isFocused }
                .border(1.dp, borderColor, RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp),
        textStyle =
            MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart,
            ) {
                innerTextField()
            }
        },
    )
}

private fun formatElapsed(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return "%02d:%02d:%02d".format(h, m, s)
}

// -- Previews --

@Preview(showBackground = true)
@Composable
private fun PreviewActiveNoPlan() {
    IronPathTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            ActiveContent(
                uiState = ActiveUiState.NoPlan,
                elapsedSeconds = 0,
                nowMillis = { 1L },
                onNavigateToPlan = {},
                onStartSession = {},
                onUpdateSet = { _, _, _ -> },
                onAddSet = { _, _ -> },
                onFinishWorkout = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewActiveRestDay() {
    IronPathTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            ActiveContent(
                uiState = ActiveUiState.RestDay(nextWorkoutDay = "Wednesday"),
                elapsedSeconds = 0,
                nowMillis = { 1L },
                onNavigateToPlan = {},
                onStartSession = {},
                onUpdateSet = { _, _, _ -> },
                onAddSet = { _, _ -> },
                onFinishWorkout = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewActiveInSession() {
    IronPathTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            ActiveContent(
                uiState =
                    ActiveUiState.InSession(
                        session =
                            ActiveSession(
                                id = "s1",
                                sourcePlannedWorkoutId = "w1",
                                workoutTitle = "Push A",
                                startedAt = 1L,
                                lastUpdatedAt = 1L,
                            ),
                        exercises =
                            listOf(
                                SessionExercise(
                                    id = "e1",
                                    activeSessionId = "s1",
                                    name = "Barbell Squat",
                                    plannedSets = 3,
                                    plannedReps = 5,
                                    plannedWeightKg = 100.0,
                                    orderIndex = 0
                                ),
                                SessionExercise(
                                    id = "e2",
                                    activeSessionId = "s1",
                                    name = "Bench Press",
                                    plannedSets = 3,
                                    plannedReps = 8,
                                    plannedWeightKg = 80.0,
                                    orderIndex = 1
                                ),
                            ),
                        sets =
                            listOf(
                                SessionSet(
                                    id = "s1",
                                    sessionExerciseId = "e1",
                                    setNumber = 1,
                                    reps = 5,
                                    weightKg = 100.0,
                                    completedAt = 1L
                                ),
                                SessionSet(
                                    id = "s2",
                                    sessionExerciseId = "e1",
                                    setNumber = 2,
                                    weightKg = 100.0
                                ),
                                SessionSet(
                                    id = "s3",
                                    sessionExerciseId = "e1",
                                    setNumber = 3,
                                    weightKg = 100.0
                                ),
                                SessionSet(
                                    id = "s4",
                                    sessionExerciseId = "e2",
                                    setNumber = 1,
                                    weightKg = 80.0
                                ),
                            ),
                    ),
                elapsedSeconds = 2892,
                nowMillis = { 1L },
                onNavigateToPlan = {},
                onStartSession = {},
                onUpdateSet = { _, _, _ -> },
                onAddSet = { _, _ -> },
                onFinishWorkout = {},
            )
        }
    }
}
