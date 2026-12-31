package com.example.ironpath.domain.planner

import dagger.MapKey
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

enum class PlanningEngineType(val debugOnly: Boolean) {
    RULE_BASED(false),
    ON_DEVICE_AI(false),
    DEBUG_FAKE_AI(true),
    DEBUG_REMOTE_AI(true),
}

data class PlanningRequest(
    val targetWeekStart: LocalDate,
    val intake: PlanningIntake,
    val remoteNoteSharingRevision: Long? = null,
) {
    constructor(
        targetWeekStart: LocalDate,
        goal: PlanningGoal,
        selectedDays: Set<Int>,
    ) : this(targetWeekStart, PlanningIntake(goal = goal, selectedDays = selectedDays))

    val goal: PlanningGoal
        get() = intake.goal

    val selectedDays: Set<Int>
        get() = intake.selectedDays
}

data class PlanDraft(
    val targetWeekStart: LocalDate,
    val workouts: List<WorkoutDraft>,
    val rationale: String? = null,
    /** Written by the provider. */
    val warnings: List<String> = emptyList(),
    val providerMetadata: PlanningProviderMetadata,
    /** Written by the app: what it changed to follow the user's rules and intake. */
    val adjustments: List<String> = emptyList(),
    /** Notes the user wrote that this provider could not take into account. */
    val unusedNotes: Set<TrainingNoteField> = emptySet(),
)

data class WorkoutDraft(
    val dayOfWeek: Int,
    val scheduledDate: LocalDate,
    val title: String,
    val exercises: List<ExerciseDraft>,
)

data class ExerciseDraft(
    val catalogId: ExerciseCatalogId,
    val sets: Int,
    val reps: Int,
    val targetWeightKg: Double,
    /** The app had no recent history and filled in a very light starting weight. */
    val isDefaultWeight: Boolean = false,
)

data class PlanningTokenUsage(
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val totalTokens: Long? = null,
)

data class PlanningProviderMetadata(
    val engineType: PlanningEngineType,
    val generationDurationMillis: Long,
    val fallbackReason: String? = null,
    val sourceLabel: String? = null,
    val remoteConfigurationRevision: Long? = null,
    val tokenUsage: PlanningTokenUsage? = null,
    val sharedTrainingNotesEvidence: List<String> = emptyList(),
)

/** What a provider has reported so far. It never carries unvalidated plan content. */
sealed interface PlanningProgress {
    /** The request was sent and nothing has come back yet. */
    data object Waiting : PlanningProgress

    data class Receiving(val completedWorkouts: Int) : PlanningProgress
}

sealed interface PlanningResult {
    data class Success(val draft: PlanDraft) : PlanningResult

    data class Failure(val reason: PlanningFailure) : PlanningResult
}

sealed interface PlanningFailure {
    data class InvalidRequest(val violations: List<String>) : PlanningFailure

    data class Remote(
        val provider: String,
        val kind: RemoteFailureKind,
        val details: List<String> = emptyList()
    ) : PlanningFailure

    data object Unavailable : PlanningFailure

    data object Timeout : PlanningFailure

    data class ProviderError(val message: String?) : PlanningFailure
}

interface PlanningEngine {
    val type: PlanningEngineType

    /**
     * Generates a draft without blocking the main thread. Implementations must let coroutine
     * cancellation propagate; cancellation is never converted to a [PlanningResult.Failure]. A
     * provider's own deadline is returned as [PlanningFailure.Timeout], not coroutine cancellation.
     */
    suspend fun generate(request: PlanningRequest): PlanningResult

    /** Engines that receive a plan in parts also report progress, in the caller's context. */
    suspend fun generate(
        request: PlanningRequest,
        onProgress: (PlanningProgress) -> Unit,
    ): PlanningResult = generate(request)
}

@MapKey
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class PlanningEngineKey(val value: PlanningEngineType)

@Singleton
class PlanningEngineRegistry
@Inject
constructor(private val engines: Map<PlanningEngineType, @JvmSuppressWildcards PlanningEngine>) {
    init {
        check(engines.all { (key, engine) -> key == engine.type }) {
            "Planning engine map keys must match engine types"
        }
    }

    val availableTypes: Set<PlanningEngineType> = engines.keys

    fun find(type: PlanningEngineType): PlanningEngine? = engines[type]

    fun require(type: PlanningEngineType): PlanningEngine =
        checkNotNull(find(type)) { "Planning engine is not registered: $type" }
}
