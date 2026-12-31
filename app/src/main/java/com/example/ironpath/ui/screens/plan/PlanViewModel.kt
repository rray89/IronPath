package com.example.ironpath.ui.screens.plan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.data.repository.ActiveSessionBlocksPlanException
import com.example.ironpath.data.repository.PlanRepository
import com.example.ironpath.data.repository.RecordRepository
import com.example.ironpath.data.repository.SessionRepository
import com.example.ironpath.domain.account.ProfileGenerationToken
import com.example.ironpath.domain.planner.AiPlanDraftReviewState
import com.example.ironpath.domain.planner.AiPlanReviewEditor
import com.example.ironpath.domain.planner.ExerciseCatalog
import com.example.ironpath.domain.planner.ExerciseCatalogEntry
import com.example.ironpath.domain.planner.ExerciseCatalogId
import com.example.ironpath.domain.planner.ExerciseDraft
import com.example.ironpath.domain.planner.GeneratedPlan
import com.example.ironpath.domain.planner.PlanGenerationResult
import com.example.ironpath.domain.planner.PlanGenerator
import com.example.ironpath.domain.planner.PlanningIntake
import com.example.ironpath.domain.planner.RemotePlanningExperiment
import com.example.ironpath.domain.planner.RuleBasedWorkoutTemplates
import com.example.ironpath.domain.planner.RuleExerciseForm
import com.example.ironpath.domain.planner.RuleExerciseRemoval
import com.example.ironpath.domain.planner.RulePlanCheck
import com.example.ironpath.domain.planner.RulePlanChecker
import com.example.ironpath.domain.planner.RulePlanReviewEditor
import com.example.ironpath.domain.planner.ValidatedPlanDraft
import com.example.ironpath.domain.planner.ValidatedPlanDraftMapper
import com.example.ironpath.domain.planner.canPlanNextWeek
import com.example.ironpath.domain.planner.findNextUpcomingWorkout
import com.example.ironpath.domain.planner.findWorkoutScheduledToday
import com.example.ironpath.domain.planner.nextPlanningWeekStart
import com.example.ironpath.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlanViewModel
@Inject
constructor(
    private val planRepository: PlanRepository,
    private val planGenerator: PlanGenerator,
    private val sessionRepository: SessionRepository,
    private val timeProvider: TimeProvider,
    private val aiPlanReviewEditor: AiPlanReviewEditor,
    private val validatedPlanDraftMapper: ValidatedPlanDraftMapper,
    private val profileGenerationToken: ProfileGenerationToken? = null,
    private val savedStateHandle: SavedStateHandle,
    private val rulePlanReviewEditor: RulePlanReviewEditor,
    private val rulePlanChecker: RulePlanChecker,
    recordRepository: RecordRepository,
    exerciseCatalog: ExerciseCatalog,
    private val remotePlanningExperiment: RemotePlanningExperiment? = null,
) : ViewModel() {

    private val templateExerciseNames =
        RuleBasedWorkoutTemplates.allExerciseIds
            .mapNotNull { exerciseCatalog.find(it)?.displayName }
            .sorted()
    val exerciseSuggestions =
        recordRepository
            .observeAllRecords()
            .map { records ->
                (templateExerciseNames + records.map { it.exerciseName }).distinct().sorted()
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), templateExerciseNames)
    private val _ruleUndo = MutableStateFlow<RuleExerciseRemoval?>(null)
    val ruleUndo = _ruleUndo.asStateFlow()

    private var acceptInProgress = false
    private var aiAcceptJob: Job? = null
    private var ruleGenerationJob: Job? = null
    private var reviewConfigurationRevision: Long? = null
    private val setupSourceId =
        savedStateHandle.getStateFlow<String?>("next_week_setup_source", null)
    private val _saveState = MutableStateFlow(PlanSaveUiState())
    val saveState = _saveState.asStateFlow()

    // -- Review state (in-memory, not yet saved) --
    private val _generatedPlan = MutableStateFlow<GeneratedPlan?>(null)
    val generatedPlan: StateFlow<GeneratedPlan?> = _generatedPlan.asStateFlow()

    private val _aiReviewState = MutableStateFlow<AiPlanReviewUiState?>(null)
    val aiReviewState: StateFlow<AiPlanReviewUiState?> = _aiReviewState.asStateFlow()
    private var mappedAiPlan: MappedAiPlan? = null
    private var pendingAiReview: PendingAiReview? = null

    init {
        remotePlanningExperiment?.let { experiment ->
            var observedRevision = experiment.state.value.revision
            viewModelScope.launch {
                experiment.state.collect { state ->
                    if (state.revision != observedRevision) {
                        observedRevision = state.revision
                        if (
                            reviewConfigurationRevision != null &&
                                reviewConfigurationRevision != state.revision
                        ) {
                            aiAcceptJob?.cancel()
                            clearAiReview()
                        }
                    }
                }
            }
        }
        profileGenerationToken?.let { token ->
            viewModelScope.launch { runCatching { token.initialize() } }
        }
    }

    // -- Persisted plan observation --
    private val activePlan = planRepository.observeActivePlan()
    private val activeSession = sessionRepository.observeActiveSession()

    private val persisted =
        activePlan
            .flatMapLatest { plan ->
                val workouts =
                    if (plan != null) planRepository.observeWorkoutsForPlan(plan.id)
                    else flowOf(emptyList())
                combine(workouts, activeSession) { items, session ->
                    AcceptedPlanSnapshot(plan, items, session != null)
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val planUiState =
        combine(persisted, _generatedPlan, _aiReviewState, setupSourceId) {
                snapshot,
                generated,
                aiReview,
                setupSource ->
                when {
                    snapshot == null -> PlanUiState.Loading
                    aiReview != null -> PlanUiState.AiReview(aiReview)
                    generated != null ->
                        PlanUiState.Review(generated, rulePlanChecker.check(generated))
                    snapshot.plan == null || setupSource == snapshot.plan.id -> PlanUiState.Setup
                    else -> {
                        val today = timeProvider.today()
                        val todayWorkout = snapshot.workouts.findWorkoutScheduledToday(today)
                        PlanUiState.Accepted(
                            planned = snapshot.workouts.size,
                            completed = snapshot.workouts.count { it.status.name == "Completed" },
                            workouts = snapshot.workouts,
                            todayWorkout = todayWorkout,
                            nextWorkout =
                                todayWorkout ?: snapshot.workouts.findNextUpcomingWorkout(today),
                            hasActiveSession = snapshot.hasActiveSession,
                            canPlanNextWeek =
                                !snapshot.hasActiveSession &&
                                    snapshot.workouts.canPlanNextWeek(today),
                        )
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanUiState.Loading)

    /** Defers consuming the navigation request while loading or accepting a plan. */
    fun beginNextWeekPlanning(): Boolean {
        val snapshot = persisted.value ?: return false
        if (acceptInProgress) return false
        if (snapshot.hasActiveSession) {
            _saveState.value =
                PlanSaveUiState(error = "Finish the active workout before planning the next week.")
            return true
        }
        if (snapshot.plan != null && !snapshot.workouts.canPlanNextWeek(timeProvider.today()))
            return true
        // Re-entering the same week leaves its rule draft and any save feedback intact.
        if (_generatedPlan.value?.plan?.startDate == targetWeekStart().toString()) return true
        backToSetup()
        return true
    }

    fun targetWeekStart(): java.time.LocalDate =
        nextPlanningWeekStart(
            timeProvider.today(),
            persisted.value?.plan?.endDate?.let {
                runCatching { java.time.LocalDate.parse(it) }.getOrNull()
            },
        )

    fun cancelPlanning(): Boolean {
        if (acceptInProgress) return false
        ruleGenerationJob?.cancel()
        _ruleUndo.value = null
        _generatedPlan.value = null
        clearAiReview()
        savedStateHandle["next_week_setup_source"] = null
        _saveState.value = PlanSaveUiState()
        return true
    }

    /** [isCurrent] turns false once setup changes, because the plan would follow old rules. */
    fun generatePlan(intake: PlanningIntake, isCurrent: () -> Boolean = { true }) {
        if (intake.selectedDays.isEmpty() || acceptInProgress) return
        ruleGenerationJob?.cancel()
        ruleGenerationJob =
            viewModelScope.launch {
                val result =
                    try {
                        planGenerator.generate(intake, targetWeekStart())
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        PlanGenerationResult.Failure("Could not build a plan. Try again.")
                    }
                if (acceptInProgress) return@launch
                if (!isCurrent()) {
                    _saveState.value =
                        PlanSaveUiState(
                            error = "Your setup changed before the plan was ready. Generate again."
                        )
                    return@launch
                }
                when (result) {
                    is PlanGenerationResult.Failure ->
                        _saveState.value = PlanSaveUiState(error = result.message)
                    is PlanGenerationResult.Success -> {
                        _saveState.value = PlanSaveUiState()
                        clearAiReview()
                        _ruleUndo.value = null
                        _generatedPlan.value = result.plan
                    }
                }
            }
    }

    fun enterAiReview(
        validatedPlan: ValidatedPlanDraft,
        configurationRevision: Long? = null
    ): Boolean {
        if (
            configurationRevision != null &&
                configurationRevision != remotePlanningExperiment?.state?.value?.revision
        )
            return false
        if (_generatedPlan.value != null || !matchesRemoteConfiguration(validatedPlan)) return false
        val current = _aiReviewState.value
        if (current?.sourceToken === validatedPlan) return true
        if (pendingAiReview?.validatedPlan === validatedPlan) return true
        if (acceptInProgress) {
            pendingAiReview =
                PendingAiReview(
                    validatedPlan,
                    configurationRevision ?: remotePlanningExperiment?.state?.value?.revision,
                )
            return true
        }

        showAiReview(validatedPlan)
        return true
    }

    private fun matchesRemoteConfiguration(validatedPlan: ValidatedPlanDraft): Boolean {
        val revision =
            validatedPlan.draft.providerMetadata.remoteConfigurationRevision ?: return true
        return revision == remotePlanningExperiment?.state?.value?.revision
    }

    private fun showAiReview(validatedPlan: ValidatedPlanDraft) {
        if (!matchesRemoteConfiguration(validatedPlan)) return
        reviewConfigurationRevision = remotePlanningExperiment?.state?.value?.revision
        val review = aiPlanReviewEditor.start(validatedPlan)
        _ruleUndo.value = null
        _generatedPlan.value = null
        mappedAiPlan = null
        _aiReviewState.value =
            AiPlanReviewUiState(
                sourceToken = validatedPlan,
                review = review,
                eligibleExercises = aiPlanReviewEditor.eligibleEntries(review),
            )
    }

    fun addAiExercise(
        workoutDay: Int,
        exercise: ExerciseDraft,
    ) = editAiReview { aiPlanReviewEditor.addExercise(it, workoutDay, exercise) }

    fun replaceAiExercise(
        workoutDay: Int,
        originalId: ExerciseCatalogId,
        replacement: ExerciseDraft,
    ) = editAiReview { aiPlanReviewEditor.replaceExercise(it, workoutDay, originalId, replacement) }

    fun moveRuleWorkout(workoutId: String, day: Int) = editRulePlan {
        rulePlanReviewEditor.moveWorkout(it, workoutId, day)
    }

    fun editRuleExercise(exerciseId: String, form: RuleExerciseForm) = editRulePlan {
        rulePlanReviewEditor.editExercise(it, exerciseId, form)
    }

    fun addRuleExercise(workoutId: String, form: RuleExerciseForm) = editRulePlan {
        rulePlanReviewEditor.addExercise(it, workoutId, form)
    }

    fun moveRuleExercise(workoutId: String, exerciseId: String, index: Int) = editRulePlan {
        rulePlanReviewEditor.moveExercise(it, workoutId, exerciseId, index)
    }

    fun removeRuleExercise(exerciseId: String) {
        if (acceptInProgress) return
        val current = _generatedPlan.value ?: return
        val removal = rulePlanReviewEditor.removeExercise(current, exerciseId) ?: return
        _generatedPlan.value = removal.after
        _ruleUndo.value = removal
        _saveState.value = PlanSaveUiState()
    }

    fun undoRuleRemoval() {
        if (acceptInProgress) return
        val removal = _ruleUndo.value ?: return
        if (_generatedPlan.value == removal.after) _generatedPlan.value = removal.before
        _ruleUndo.value = null
    }

    fun expireRuleUndo(removal: RuleExerciseRemoval) {
        if (_ruleUndo.value === removal) _ruleUndo.value = null
    }

    fun deleteWorkoutFromReview(workoutId: String) = editRulePlan { current ->
        current.copy(
            workouts = current.workouts.filterNot { it.id == workoutId },
            exercises = current.exercises.filterNot { it.plannedWorkoutId == workoutId },
        )
    }

    private fun editRulePlan(transform: (GeneratedPlan) -> GeneratedPlan) {
        if (acceptInProgress) return
        val current = _generatedPlan.value ?: return
        val updated = transform(current)
        if (updated == current) return
        _ruleUndo.value = null
        _saveState.value = PlanSaveUiState()
        _generatedPlan.value = updated
    }

    fun backToSetup() {
        if (acceptInProgress && aiAcceptJob?.isActive != true) return
        aiAcceptJob?.cancel()
        ruleGenerationJob?.cancel()
        savedStateHandle["next_week_setup_source"] = persisted.value?.plan?.id
        _saveState.value = PlanSaveUiState()
        _ruleUndo.value = null
        _generatedPlan.value = null
        clearAiReview()
    }

    fun acceptPlan(onAccepted: () -> Unit) {
        if (acceptInProgress) return
        val expectedProfileGeneration = profileGenerationToken?.current()
        if (profileGenerationToken != null && expectedProfileGeneration == null) return
        val aiReview = _aiReviewState.value
        if (aiReview != null) {
            acceptAiPlan(aiReview, onAccepted)
            return
        }
        val generated = _generatedPlan.value ?: return
        if (generated.workouts.isEmpty()) return
        if (rulePlanChecker.check(generated).blockers.isNotEmpty()) return
        acceptInProgress = true
        _saveState.value = PlanSaveUiState(isSaving = true)
        viewModelScope.launch {
            var saved = false
            try {
                planRepository.createPlan(
                    plan = generated.plan,
                    workouts = generated.workouts,
                    exercises = generated.exercises,
                    expectedProfileGeneration = expectedProfileGeneration,
                )
                saved = true
                pendingAiReview = null
                _ruleUndo.value = null
                _generatedPlan.value = null
                savedStateHandle["next_week_setup_source"] = null
                onAccepted()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                _saveState.value =
                    PlanSaveUiState(
                        error =
                            if (failure is ActiveSessionBlocksPlanException) failure.message
                            else AI_SAVE_ERROR
                    )
            } finally {
                acceptInProgress = false
                _saveState.value = _saveState.value.copy(isSaving = false)
                if (!saved) showPendingAiReview()
            }
        }
    }

    private fun acceptAiPlan(
        reviewState: AiPlanReviewUiState,
        onAccepted: () -> Unit,
    ) {
        if (!reviewState.canAccept) return
        if (reviewConfigurationRevision != remotePlanningExperiment?.state?.value?.revision) {
            clearAiReview()
            return
        }
        val expectedProfileGeneration = profileGenerationToken?.current()
        if (profileGenerationToken != null && expectedProfileGeneration == null) return
        val revalidatedReview = aiPlanReviewEditor.revalidate(reviewState.review)
        val refreshedState = reviewState.copy(review = revalidatedReview, saveError = null)
        _aiReviewState.value = refreshedState
        val validatedPlan = (revalidatedReview as? AiPlanDraftReviewState.Valid)?.validatedPlan
        if (validatedPlan == null) {
            mappedAiPlan = null
            return
        }
        val generated =
            mappedAiPlan
                ?.takeIf {
                    it.validatedPlan.draft == validatedPlan.draft &&
                        it.validatedPlan.context == validatedPlan.context
                }
                ?.generated
                ?: validatedPlanDraftMapper.map(validatedPlan).also {
                    mappedAiPlan = MappedAiPlan(validatedPlan, it)
                }
        acceptInProgress = true
        _aiReviewState.value = refreshedState.copy(isAccepting = true)
        val expectedConfigurationRevision = reviewConfigurationRevision
        aiAcceptJob =
            viewModelScope.launch {
                try {
                    currentCoroutineContext().ensureActive()
                    if (
                        expectedConfigurationRevision !=
                            remotePlanningExperiment?.state?.value?.revision
                    ) {
                        clearAiReview()
                        return@launch
                    }
                    planRepository.createPlan(
                        plan = generated.plan,
                        workouts = generated.workouts,
                        exercises = generated.exercises,
                        expectedProfileGeneration = expectedProfileGeneration,
                    )
                    currentCoroutineContext().ensureActive()
                    if (
                        expectedConfigurationRevision !=
                            remotePlanningExperiment?.state?.value?.revision
                    )
                        return@launch
                    pendingAiReview = null
                    clearAiReview()
                    savedStateHandle["next_week_setup_source"] = null
                    onAccepted()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Exception) {
                    _aiReviewState.value =
                        _aiReviewState.value?.copy(
                            isAccepting = false,
                            saveError =
                                if (failure is ActiveSessionBlocksPlanException) failure.message
                                else AI_SAVE_ERROR,
                        )
                } finally {
                    acceptInProgress = false
                    showPendingAiReview()
                    _aiReviewState.value = _aiReviewState.value?.copy(isAccepting = false)
                }
            }
    }

    private fun editAiReview(transform: (AiPlanDraftReviewState) -> AiPlanDraftReviewState) {
        val current = _aiReviewState.value ?: return
        if (current.isAccepting) return
        val edited = transform(current.review)
        if (edited === current.review) return

        mappedAiPlan = null
        _aiReviewState.value =
            current.copy(
                review = edited,
                eligibleExercises = aiPlanReviewEditor.eligibleEntries(edited),
                saveError = null,
            )
    }

    private fun clearAiReview() {
        reviewConfigurationRevision = null
        _aiReviewState.value = null
        mappedAiPlan = null
        pendingAiReview = null
    }

    private fun showPendingAiReview() {
        val pending = pendingAiReview ?: return
        pendingAiReview = null
        if (pending.configurationRevision != remotePlanningExperiment?.state?.value?.revision)
            return
        showAiReview(pending.validatedPlan)
    }

    private data class PendingAiReview(
        val validatedPlan: ValidatedPlanDraft,
        val configurationRevision: Long?,
    )

    private data class MappedAiPlan(
        val validatedPlan: ValidatedPlanDraft,
        val generated: GeneratedPlan,
    )

    private companion object {
        const val AI_SAVE_ERROR = "Could not save this plan. Try again."
    }
}

data class AiPlanReviewUiState(
    internal val sourceToken: ValidatedPlanDraft,
    val review: AiPlanDraftReviewState,
    val eligibleExercises: List<ExerciseCatalogEntry>,
    val isAccepting: Boolean = false,
    val saveError: String? = null,
) {
    val canAccept: Boolean
        get() = review.canAccept && !isAccepting
}

sealed interface PlanUiState {
    data object Loading : PlanUiState

    data object Setup : PlanUiState

    data class Review(
        val generated: GeneratedPlan,
        val check: RulePlanCheck = RulePlanCheck(),
    ) : PlanUiState

    data class AiReview(val review: AiPlanReviewUiState) : PlanUiState

    data class Accepted(
        val planned: Int,
        val completed: Int,
        val workouts: List<PlannedWorkout>,
        val todayWorkout: PlannedWorkout?,
        val nextWorkout: PlannedWorkout?,
        val hasActiveSession: Boolean,
        val canPlanNextWeek: Boolean = false,
    ) : PlanUiState
}

private data class AcceptedPlanSnapshot(
    val plan: WeeklyPlan?,
    val workouts: List<PlannedWorkout>,
    val hasActiveSession: Boolean
)

data class PlanSaveUiState(val isSaving: Boolean = false, val error: String? = null)
