package com.example.ironpath.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.ironpath.domain.planner.AdviceKind
import com.example.ironpath.domain.planner.AdviceSetting
import com.example.ironpath.domain.planner.AreaRule
import com.example.ironpath.domain.planner.ExerciseCatalogEntry
import com.example.ironpath.domain.planner.ExerciseCatalogId
import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.domain.planner.areaLabel
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.SurfaceContainerHigh

internal data class PlanningRulesActions(
    val onAreaRuleSelected: (ExerciseCautionTag, AreaRule) -> Unit = { _, _ -> },
    val onExerciseAvoided: (ExerciseCatalogId, Boolean) -> Unit = { _, _ -> },
    val onGoLightReductionChanged: (Int) -> Unit = {},
    val onAdviceChanged: (AdviceKind, AdviceSetting) -> Unit = { _, _ -> },
    val onAdviceReset: () -> Unit = {},
)

/** All three tiers in one place: what is avoided, what is reduced, and what is only suggested. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanningRulesSection(
    rules: PlanningRules,
    exercises: List<ExerciseCatalogEntry>,
    actions: PlanningRulesActions,
    message: String?,
) {
    SupportingText(
        "These apply to AI and rule-based plans, and stay on this device. Avoid is never " +
            "scheduled. Go light means fewer sets and no weight increase."
    )
    message?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp),
        )
    }

    ExerciseCautionTag.entries.forEach { area ->
        Spacer(Modifier.height(16.dp))
        Text(
            text = area.areaLabel(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AreaRule.entries.forEach { rule ->
                GoalChip(
                    label = rule.label,
                    selected = rules.areaRule(area) == rule,
                    onClick = { actions.onAreaRuleSelected(area, rule) },
                    modifier =
                        Modifier.testTag(TestTags.planAreaRule(area.name, rule.name)).semantics {
                            contentDescription = "${area.areaLabel()}: ${rule.label}"
                        },
                )
            }
        }
    }

    if (rules.lightAreas.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Go light reduces sets by",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        NumberStepper(
            name = "Go light reduction",
            valueText = "${rules.goLightReductionPercent}%",
            value = rules.goLightReductionPercent,
            limits = PlanningRules.REDUCTION_PERCENT_LIMITS,
            step = PlanningRules.REDUCTION_PERCENT_STEP,
            tag = "go_light",
            onChange = actions.onGoLightReductionChanged,
        )
        SupportingText(
            "At most ${rules.lightSetsPerExercise} sets per exercise and " +
                "${rules.lightWeeklySetsPerArea} sets a week for each area. Weight stays at or " +
                "below your heaviest from the last 28 days."
        )
    }

    Spacer(Modifier.height(16.dp))
    val avoidedCount = rules.avoidedExerciseIds.size
    ExpandableGroup(
        title = "Avoid specific exercises",
        status = if (avoidedCount == 0) "None" else "$avoidedCount avoided",
        tag = TestTags.PLAN_AVOID_EXERCISES,
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            exercises.forEach { exercise ->
                val avoided = exercise.id in rules.avoidedExerciseIds
                ToggleChip(
                    label = exercise.displayName,
                    selected = avoided,
                    onClick = { actions.onExerciseAvoided(exercise.id, !avoided) },
                    modifier =
                        Modifier.testTag(TestTags.planAvoidExercise(exercise.id.value)).semantics {
                            contentDescription = "Avoid ${exercise.displayName}"
                        },
                )
            }
        }
    }

    Spacer(Modifier.height(8.dp))
    ExpandableGroup(
        title = "Suggestions",
        status = "${rules.enabledAdviceCount} on",
        tag = TestTags.PLAN_ADVICE,
    ) {
        SupportingText(
            "The app points these out and never blocks a plan. The numbers are starting points. " +
                "Change them or switch them off."
        )
        AdviceKind.entries.forEach { kind ->
            AdviceRow(kind, rules.advice(kind)) { actions.onAdviceChanged(kind, it) }
        }
        TextButton(onClick = actions.onAdviceReset) { Text("Restore default suggestions") }
    }
}

@Composable
private fun AdviceRow(
    kind: AdviceKind,
    setting: AdviceSetting,
    onChange: (AdviceSetting) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(TestTags.planAdvice(kind.name))
                    .toggleable(
                        value = setting.enabled,
                        role = Role.Switch,
                        onValueChange = { onChange(setting.copy(enabled = it)) },
                    ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = kind.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = setting.enabled, onCheckedChange = null)
        }
        SupportingText(kind.reason)
        if (setting.enabled) {
            NumberStepper(
                name = kind.title,
                valueText = kind.valueText(setting.limit),
                value = setting.limit,
                limits = kind.limits,
                step = kind.step,
                tag = kind.name,
                onChange = { onChange(setting.copy(limit = it)) },
            )
        }
    }
}

@Composable
private fun NumberStepper(
    name: String,
    valueText: String,
    value: Int,
    limits: IntRange,
    step: Int,
    tag: String,
    onChange: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(
            onClick = { onChange((value - step).coerceIn(limits)) },
            enabled = value > limits.first,
            modifier =
                Modifier.testTag(TestTags.planNumberDown(tag)).semantics {
                    contentDescription = "Decrease $name"
                    stateDescription = valueText
                },
        ) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            text = valueText,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f, fill = false),
        )
        TextButton(
            onClick = { onChange((value + step).coerceIn(limits)) },
            enabled = value < limits.last,
            modifier =
                Modifier.testTag(TestTags.planNumberUp(tag)).semantics {
                    contentDescription = "Increase $name"
                    stateDescription = valueText
                },
        ) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun ExpandableGroup(
    title: String,
    status: String,
    tag: String,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(tag) { mutableStateOf(false) }
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(tag)
                .clip(RoundedCornerShape(4.dp))
                .background(SurfaceContainerHigh)
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "$title · $status",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector =
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
    if (expanded) Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) { content() }
}

/** What the next plan will follow, right above the buttons that make it. */
@Composable
internal fun PlanningRulesSummary(
    state: PlannerIntakeUiState,
    exercises: List<ExerciseCatalogEntry>,
) {
    Text(
        text = state.rules.summary(exercises),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(TestTags.PLAN_RULES_SUMMARY),
    )
    if (state.showInjuryNotesReminder) {
        Text(
            text =
                "You wrote injury notes but set no limits. AI may read the notes as context, and " +
                    "the rule-based planner can't use them. To be sure something is left out or " +
                    "reduced, choose Avoid or Go light in Your Rules. You can still generate a plan.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier =
                Modifier.fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SurfaceContainerHigh)
                    .padding(16.dp)
                    .testTag(TestTags.PLAN_INJURY_REMINDER),
        )
    }
    Spacer(Modifier.height(16.dp))
}

internal fun PlanningRules.summary(exercises: List<ExerciseCatalogEntry>): String {
    val avoided =
        avoidedAreas.sorted().map { it.areaLabel() } +
            exercises.filter { it.id in avoidedExerciseIds }.map { it.displayName }
    val light = lightAreas.sorted().map { it.areaLabel() }
    val suggestions =
        when (enabledAdviceCount) {
            0 -> "Suggestions off"
            1 -> "1 suggestion on"
            else -> "$enabledAdviceCount suggestions on"
        }
    return listOfNotNull(
            avoided.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Avoid: "),
            light.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Go light: "),
            "No limits set".takeUnless { hasLimits },
            suggestions,
        )
        .joinToString(" · ")
}

@Composable
private fun SupportingText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private val AreaRule.label: String
    get() =
        when (this) {
            AreaRule.NORMAL -> "Normal"
            AreaRule.GO_LIGHT -> "Go light"
            AreaRule.AVOID -> "Avoid"
        }

private val AdviceKind.title: String
    get() =
        when (this) {
            AdviceKind.SETS_PER_EXERCISE -> "Sets per exercise"
            AdviceKind.WEEKLY_SETS -> "Sets in a week"
            AdviceKind.MUSCLE_WEEKLY_SETS -> "Weekly sets per muscle"
            AdviceKind.MUSCLE_REST_DAYS -> "Days between the same muscle"
            AdviceKind.LOAD_INCREASE_PERCENT -> "Weight increase"
        }

private val AdviceKind.reason: String
    get() =
        when (this) {
            AdviceKind.SETS_PER_EXERCISE ->
                "A rule of thumb. More sets of one exercise often add more fatigue than benefit."
            AdviceKind.WEEKLY_SETS ->
                "A rough check for an oversized week. We found no research behind this number."
            AdviceKind.MUSCLE_WEEKLY_SETS ->
                "Extra sets seem to help less and less, and few studies look above this number."
            AdviceKind.MUSCLE_REST_DAYS ->
                "Can help recovery. Two small studies found similar results on consecutive days."
            AdviceKind.LOAD_INCREASE_PERCENT ->
                "Compared with your last 28 days. Close to the 2–10% steps in the 2009 ACSM " +
                    "guidance. An increase of up to 2.5 kg is always fine."
        }

private fun AdviceKind.valueText(limit: Int): String =
    when (this) {
        AdviceKind.SETS_PER_EXERCISE,
        AdviceKind.WEEKLY_SETS,
        AdviceKind.MUSCLE_WEEKLY_SETS -> if (limit == 1) "Up to 1 set" else "Up to $limit sets"
        AdviceKind.MUSCLE_REST_DAYS -> if (limit == 1) "At least 1 day" else "At least $limit days"
        AdviceKind.LOAD_INCREASE_PERCENT -> "Up to $limit%"
    }
