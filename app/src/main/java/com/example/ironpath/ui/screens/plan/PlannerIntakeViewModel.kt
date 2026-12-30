package com.example.ironpath.ui.screens.plan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ironpath.domain.planner.AdviceKind
import com.example.ironpath.domain.planner.AdviceSetting
import com.example.ironpath.domain.planner.AiPlanningCoordinator
import com.example.ironpath.domain.planner.AiPlanningOutcome
import com.example.ironpath.domain.planner.AreaRule
import com.example.ironpath.domain.planner.Equipment
import com.example.ironpath.domain.planner.ExerciseCatalog
import com.example.ironpath.domain.planner.ExerciseCatalogEntry
import com.example.ironpath.domain.planner.ExerciseCatalogId
import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.OnDevicePlanPromptBuilder.Companion.MAX_INTAKE_TEXT_LENGTH
import com.example.ironpath.domain.planner.OnDevicePlanPromptBuilder.Companion.MAX_PREFERENCE_TEXT_LENGTH
import com.example.ironpath.domain.planner.PlanValidationLimits
import com.example.ironpath.domain.planner.PlanViolation
import com.example.ironpath.domain.planner.PlanningFailure
import com.example.ironpath.domain.planner.PlanningGoal
import com.example.ironpath.domain.planner.PlanningHistoryProvider
import com.example.ironpath.domain.planner.PlanningIntake
import com.example.ironpath.domain.planner.PlanningProgress
import com.example.ironpath.domain.planner.PlanningRequest
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.domain.planner.PlanningRulesRepository
import com.example.ironpath.domain.planner.RemotePlanningExperiment
import com.example.ironpath.domain.planner.RemotePlanningExperimentState
import com.example.ironpath.domain.planner.TrainingExperience
import com.example.ironpath.domain.planner.ValidatedPlanDraft
import com.example.ironpath.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlannerIntakeUiState(
    val goal: PlanningGoal = PlanningGoal.STRENGTH,
    val selectedDays: Set<Int> = emptySet(),
    val experience: TrainingExperience = TrainingExperience.INTERMEDIATE,
    val availableEquipment: Set<Equipment> = Equipment.entries.toSet(),
    val rules: PlanningRules = PlanningRules(),
    /** False until the saved rules are read, so no plan can be made without them. */
    val rulesLoaded: Boolean = true,
    val rulesMessage: String? = null,
    val injuryNotes: String = "",
    val exercisePreferences: String = "",
    val exerciseDislikes: String = "",
    val daySelectionMessage: String? = null,
) {
    /** Notes never become a limit by themselves, so point this out before generating. */
    val showInjuryNotesReminder: Boolean
        get() = injuryNotes.isNotBlank() && !rules.hasLimits

    val canGenerateRuleBased: Boolean
        get() =
            rulesLoaded &&
                selectedDays.size in
                    PlanValidationLimits.MIN_TRAINING_DAYS..PlanValidationLimits
                            .MAX_TRAINING_DAYS &&
                selectedDays.all { it in 1..7 }

    val canGenerateWithAi: Boolean
        get() = canGenerateRuleBased && availableEquipment.isNotEmpty()

    fun toPlanningIntake(keepFullNotes: Boolean = false) =
        PlanningIntake(
            goal = goal,
            selectedDays = selectedDays,
            experience = experience,
            availableEquipment = availableEquipment,
            rules = rules,
            injuryNotes =
                if (keepFullNotes) injuryNotes else injuryNotes.take(MAX_INTAKE_TEXT_LENGTH),
            exercisePreferences =
                if (keepFullNotes) exercisePreferences
                else exercisePreferences.take(MAX_PREFERENCE_TEXT_LENGTH),
            exerciseDislikes =
                if (keepFullNotes) exerciseDislikes
                else exerciseDislikes.take(MAX_PREFERENCE_TEXT_LENGTH),
        )
}

sealed interface AiGenerationUiState {
    data object Idle : AiGenerationUiState

    data object Stale : AiGenerationUiState

    data class Generating(val requestId: Long, val progress: PlanningProgress? = null) :
        AiGenerationUiState

    data class Validated(val draft: ValidatedPlanDraft, val configurationRevision: Long? = null) :
        AiGenerationUiState

    data class Invalid(val violations: List<PlanViolation>) : AiGenerationUiState

    data class Failed(
        val failure: PlanningFailure,
    ) : AiGenerationUiState
}

@HiltViewModel
class PlannerIntakeViewModel
@Inject
constructor(
    private val savedStateHandle: SavedStateHandle,
    private val aiPlanningCoordinator: AiPlanningCoordinator,
    private val planningHistoryProvider: PlanningHistoryProvider,
    private val timeProvider: TimeProvider,
    private val remotePlanningExperiment: RemotePlanningExperiment,
    private val planningRulesRepository: PlanningRulesRepository,
    exerciseCatalog: ExerciseCatalog,
) : ViewModel() {
    private val _intakeState = MutableStateFlow(restoredState())
    val intakeState: StateFlow<PlannerIntakeUiState> = _intakeState.asStateFlow()

    private val _aiGenerationState = MutableStateFlow<AiGenerationUiState>(AiGenerationUiState.Idle)
    val aiGenerationState: StateFlow<AiGenerationUiState> = _aiGenerationState.asStateFlow()

    val remotePlanningExperimentState: StateFlow<RemotePlanningExperimentState> =
        remotePlanningExperiment.state

    val validatedDraft: ValidatedPlanDraft?
        get() = (_aiGenerationState.value as? AiGenerationUiState.Validated)?.draft

    private var generationJob: Job? = null
    private var currentRequestId = 0L

    /** Rises with every edit in setup, including a rule that is still being saved. */
    var inputRevision = 0L
        private set

    val avoidableExercises: List<ExerciseCatalogEntry> =
        exerciseCatalog.entries.sortedBy(ExerciseCatalogEntry::displayName)

    val aiAvailable: Boolean = aiPlanningCoordinator.aiAvailable

    private var observedConfiguration = remotePlanningExperiment.state.value

    init {
        viewModelScope.launch { remotePlanningExperiment.state.collect { configurationChanged() } }
        viewModelScope.launch {
            planningRulesRepository.rules.collect { saved ->
                updateIntake {
                    copy(
                        rules = saved.rules,
                        rulesLoaded = true,
                        rulesMessage =
                            "Your saved rules could not be read. Set them again before planning."
                                .takeUnless { saved.readable },
                    )
                }
            }
        }
    }

    private fun configurationChanged() {
        val current = remotePlanningExperiment.state.value
        if (current == observedConfiguration) return
        observedConfiguration = current
        invalidateGenerationForIntakeChange()
    }

    fun setRemotePlanningEnabled(enabled: Boolean) {
        remotePlanningExperiment.setEnabled(enabled)
        configurationChanged()
    }

    fun setRemotePlanningOption(optionId: String) {
        remotePlanningExperiment.setOption(optionId)
        configurationChanged()
    }

    fun setRemotePlanningApiKey(apiKey: String) {
        remotePlanningExperiment.setApiKey(apiKey)
        configurationChanged()
    }

    fun setGoal(goal: PlanningGoal) = updateIntake { copy(goal = goal) }

    fun setExperience(experience: TrainingExperience) = updateIntake {
        copy(experience = experience)
    }

    fun toggleDay(day: Int) {
        if (day !in 1..7) return
        val current = _intakeState.value
        when {
            day in current.selectedDays ->
                updateIntake { copy(selectedDays = selectedDays - day, daySelectionMessage = null) }
            current.selectedDays.size >= PlanValidationLimits.MAX_TRAINING_DAYS ->
                _intakeState.update {
                    it.copy(
                        daySelectionMessage =
                            "Choose up to six workout days so the week keeps a rest day."
                    )
                }
            else ->
                updateIntake { copy(selectedDays = selectedDays + day, daySelectionMessage = null) }
        }
    }

    fun toggleEquipment(equipment: Equipment) = updateIntake {
        copy(
            availableEquipment =
                if (equipment in availableEquipment) availableEquipment - equipment
                else availableEquipment + equipment
        )
    }

    fun setAreaRule(area: ExerciseCautionTag, rule: AreaRule) = updateRules {
        it.withArea(area, rule)
    }

    fun setExerciseAvoided(id: ExerciseCatalogId, avoided: Boolean) = updateRules {
        it.withAvoidedExercise(id, avoided)
    }

    fun setGoLightReduction(percent: Int) = updateRules { it.withGoLightReduction(percent) }

    fun setAdvice(kind: AdviceKind, setting: AdviceSetting) = updateRules {
        it.withAdvice(kind, setting)
    }

    fun resetAdvice() = updateRules(PlanningRules::withDefaultAdvice)

    /** The saved copy is the only source: the screen changes once the new rules are stored. */
    private fun updateRules(transform: (PlanningRules) -> PlanningRules) {
        inputRevision += 1
        viewModelScope.launch {
            if (!planningRulesRepository.update(transform)) {
                _intakeState.update {
                    it.copy(
                        rulesMessage = "Could not save that rule, so it is not in use. Try again."
                    )
                }
            }
        }
    }

    fun setInjuryNotes(notes: String) = updateIntake {
        copy(injuryNotes = notes.keepLocalDraft(MAX_INTAKE_TEXT_LENGTH))
    }

    fun setExercisePreferences(preferences: String) = updateIntake {
        copy(exercisePreferences = preferences.keepLocalDraft(MAX_PREFERENCE_TEXT_LENGTH))
    }

    fun setExerciseDislikes(dislikes: String) = updateIntake {
        copy(exerciseDislikes = dislikes.keepLocalDraft(MAX_PREFERENCE_TEXT_LENGTH))
    }

    private fun String.keepLocalDraft(legacyLimit: Int): String =
        take(
            if (remotePlanningExperiment.state.value.options.any { it.supportsOneRequestNotes }) {
                MAX_DEBUG_NOTE_DRAFT_LENGTH
            } else {
                legacyLimit
            }
        )

    fun generateWithAi(
        targetWeekStart: java.time.LocalDate? = null,
        remoteNoteSharingRevision: Long? = null,
    ) {
        val configuration = remotePlanningExperiment.state.value
        if (
            remoteNoteSharingRevision != null &&
                (!configuration.canShareTrainingNotes ||
                    configuration.revision != remoteNoteSharingRevision)
        )
            return

        if (!aiPlanningCoordinator.aiAvailable) {
            _aiGenerationState.value = AiGenerationUiState.Failed(PlanningFailure.Unavailable)
            return
        }
        startGeneration(
            targetWeekStart = targetWeekStart,
            requireEquipment = true,
            remoteNoteSharingRevision = remoteNoteSharingRevision,
            generator = { request, onProgress ->
                aiPlanningCoordinator.generateWithAi(
                    request,
                    preferRemote = configuration.enabled,
                    onProgress = onProgress,
                )
            },
        )
    }

    fun generateWithRuleBasedFallback(targetWeekStart: java.time.LocalDate? = null) {
        if (!aiPlanningCoordinator.ruleBasedAvailable) {
            _aiGenerationState.value = AiGenerationUiState.Failed(PlanningFailure.Unavailable)
            return
        }
        startGeneration(
            targetWeekStart = targetWeekStart,
            requireEquipment = false,
            generator = { request, _ -> aiPlanningCoordinator.generateRuleBased(request) },
        )
    }

    private fun startGeneration(
        targetWeekStart: java.time.LocalDate?,
        requireEquipment: Boolean,
        remoteNoteSharingRevision: Long? = null,
        generator: suspend (PlanningRequest, (PlanningProgress) -> Unit) -> AiPlanningOutcome,
    ) {
        val intakeSnapshot = _intakeState.value
        val configurationSnapshot = remotePlanningExperiment.state.value
        val canGenerate =
            if (requireEquipment) intakeSnapshot.canGenerateWithAi
            else intakeSnapshot.canGenerateRuleBased
        if (!canGenerate) {
            _aiGenerationState.value =
                AiGenerationUiState.Failed(
                    PlanningFailure.InvalidRequest(
                        listOf(
                            if (requireEquipment) {
                                "Choose one to six workout days and at least one equipment option"
                            } else {
                                "Choose one to six workout days"
                            }
                        )
                    )
                )
            return
        }

        generationJob?.cancel()
        val requestId = ++currentRequestId
        _aiGenerationState.value = AiGenerationUiState.Generating(requestId)
        generationJob =
            viewModelScope.launch {
                try {
                    val today = timeProvider.today()
                    val upcomingMonday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                    val targetMonday =
                        targetWeekStart?.coerceAtLeast(upcomingMonday) ?: upcomingMonday
                    val recentTraining = planningHistoryProvider.loadRecent(today)
                    val request =
                        PlanningRequest(
                            targetWeekStart = targetMonday,
                            remoteNoteSharingRevision = remoteNoteSharingRevision,
                            intake =
                                intakeSnapshot
                                    .toPlanningIntake(
                                        keepFullNotes = remoteNoteSharingRevision != null
                                    )
                                    .copy(recentTraining = recentTraining),
                        )
                    if (configurationSnapshot != remotePlanningExperiment.state.value) return@launch
                    val outcome = generator(request) { reportProgress(requestId, it) }
                    if (
                        requestId != currentRequestId ||
                            configurationSnapshot != remotePlanningExperiment.state.value
                    )
                        return@launch
                    _aiGenerationState.value =
                        outcome.toUiState(
                            configurationSnapshot.revision.takeIf {
                                configurationSnapshot.available
                            }
                        )
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    if (requestId == currentRequestId) {
                        _aiGenerationState.value =
                            AiGenerationUiState.Failed(
                                PlanningFailure.ProviderError(
                                    "The planning request could not be completed."
                                )
                            )
                    }
                }
            }
    }

    /** A late report from a cancelled or replaced request must not touch the current one. */
    private fun reportProgress(requestId: Long, progress: PlanningProgress) {
        _aiGenerationState.update { current ->
            if (current is AiGenerationUiState.Generating && current.requestId == requestId)
                current.copy(progress = progress)
            else current
        }
    }

    fun discardGeneration() = resetGenerationState()

    fun cancelGeneration() {
        if (_aiGenerationState.value is AiGenerationUiState.Generating) {
            resetGenerationState()
        }
    }

    fun clearGeneratedDraft() {
        if (_aiGenerationState.value !is AiGenerationUiState.Generating) {
            _aiGenerationState.value = AiGenerationUiState.Idle
        }
    }

    fun onDraftConsumed(draft: ValidatedPlanDraft): Boolean {
        val current = _aiGenerationState.value as? AiGenerationUiState.Validated ?: return false
        if (current.draft !== draft) return false
        return _aiGenerationState.compareAndSet(current, AiGenerationUiState.Idle)
    }

    fun resetAfterAcceptance() {
        resetGenerationState()
        // The rules outlive the week. Everything else starts fresh.
        _intakeState.update {
            PlannerIntakeUiState(
                rules = it.rules,
                rulesLoaded = it.rulesLoaded,
                rulesMessage = it.rulesMessage,
            )
        }
        persist(_intakeState.value)
    }

    private fun AiPlanningOutcome.toUiState(configurationRevision: Long?): AiGenerationUiState =
        when (this) {
            is AiPlanningOutcome.Validated ->
                AiGenerationUiState.Validated(draft, configurationRevision)
            is AiPlanningOutcome.Invalid -> AiGenerationUiState.Invalid(violations)
            is AiPlanningOutcome.Failure -> AiGenerationUiState.Failed(reason)
        }

    private fun updateIntake(transform: PlannerIntakeUiState.() -> PlannerIntakeUiState) {
        val updated = _intakeState.value.transform()
        if (updated == _intakeState.value) return
        inputRevision += 1
        _intakeState.value = updated
        persist(updated)
        invalidateGenerationForIntakeChange()
    }

    private fun invalidateGenerationForIntakeChange() {
        val previousState = _aiGenerationState.value
        currentRequestId += 1
        generationJob?.cancel()
        generationJob = null
        _aiGenerationState.value =
            when (previousState) {
                AiGenerationUiState.Idle,
                is AiGenerationUiState.Failed -> AiGenerationUiState.Idle
                AiGenerationUiState.Stale,
                is AiGenerationUiState.Generating,
                is AiGenerationUiState.Invalid,
                is AiGenerationUiState.Validated -> AiGenerationUiState.Stale
            }
    }

    private fun resetGenerationState() {
        currentRequestId += 1
        generationJob?.cancel()
        generationJob = null
        _aiGenerationState.value = AiGenerationUiState.Idle
    }

    private fun persist(state: PlannerIntakeUiState) {
        savedStateHandle[KEY_GOAL] = state.goal.name
        savedStateHandle[KEY_DAYS] = ArrayList(state.selectedDays.sorted())
        savedStateHandle[KEY_EXPERIENCE] = state.experience.name
        savedStateHandle[KEY_EQUIPMENT] = ArrayList(state.availableEquipment.map { it.name })
        savedStateHandle[KEY_INJURY_NOTES] = state.injuryNotes
        savedStateHandle[KEY_PREFERENCES] = state.exercisePreferences
        savedStateHandle[KEY_DISLIKES] = state.exerciseDislikes
    }

    private fun restoredState(): PlannerIntakeUiState {
        val defaults = PlannerIntakeUiState(rulesLoaded = false)
        return defaults.copy(
            goal = enumValueOrDefault(savedStateHandle[KEY_GOAL], defaults.goal),
            selectedDays =
                savedStateHandle.get<List<Int>>(KEY_DAYS).orEmpty().filter { it in 1..7 }.toSet(),
            experience = enumValueOrDefault(savedStateHandle[KEY_EXPERIENCE], defaults.experience),
            availableEquipment =
                restoredEnumSet<Equipment>(KEY_EQUIPMENT) ?: defaults.availableEquipment,
            injuryNotes = savedStateHandle[KEY_INJURY_NOTES] ?: "",
            exercisePreferences = savedStateHandle[KEY_PREFERENCES] ?: "",
            exerciseDislikes = savedStateHandle[KEY_DISLIKES] ?: "",
        )
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private inline fun <reified T : Enum<T>> restoredEnumSet(key: String): Set<T>? =
        savedStateHandle
            .get<List<String>>(key)
            ?.mapNotNull { name -> enumValues<T>().firstOrNull { it.name == name } }
            ?.toSet()

    private companion object {
        const val MAX_DEBUG_NOTE_DRAFT_LENGTH = 4_000
        const val KEY_GOAL = "planner_intake_goal"
        const val KEY_DAYS = "planner_intake_days"
        const val KEY_EXPERIENCE = "planner_intake_experience"
        const val KEY_EQUIPMENT = "planner_intake_equipment"
        const val KEY_INJURY_NOTES = "planner_intake_injury_notes"
        const val KEY_PREFERENCES = "planner_intake_preferences"
        const val KEY_DISLIKES = "planner_intake_dislikes"
    }
}
