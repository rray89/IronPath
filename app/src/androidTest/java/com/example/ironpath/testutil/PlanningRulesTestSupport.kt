package com.example.ironpath.testutil

import com.example.ironpath.di.PlanningRulesBindingsModule
import com.example.ironpath.domain.planner.AiPlanningCandidate
import com.example.ironpath.domain.planner.AiPlanningCoordinator
import com.example.ironpath.domain.planner.ExerciseCatalog
import com.example.ironpath.domain.planner.PlanEntityMapper
import com.example.ironpath.domain.planner.PlanGenerator
import com.example.ironpath.domain.planner.PlanValidator
import com.example.ironpath.domain.planner.PlanningEngineRegistry
import com.example.ironpath.domain.planner.PlanningEngineType
import com.example.ironpath.domain.planner.PlanningHistoryProvider
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.domain.planner.PlanningRulesRepository
import com.example.ironpath.domain.planner.RecentTrainingSummary
import com.example.ironpath.domain.planner.RuleBasedPlanFactory
import com.example.ironpath.domain.planner.RuleBasedPlanningEngine
import com.example.ironpath.domain.planner.SavedPlanningRules
import com.example.ironpath.domain.time.TimeProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import java.time.LocalDate
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class FakePlanningRulesRepository : PlanningRulesRepository {
    override val rules = MutableStateFlow(SavedPlanningRules(PlanningRules()))

    override suspend fun update(transform: (PlanningRules) -> PlanningRules): Boolean {
        rules.update { SavedPlanningRules(transform(it.rules)) }
        return true
    }

    override suspend fun clear(): Boolean = update { PlanningRules() }
}

/** Rules live only as long as one test, so journeys never share a DataStore file. */
@Module
@TestInstallIn(
    components = [SingletonComponent::class],
    replaces = [PlanningRulesBindingsModule::class],
)
object TestPlanningRulesModule {
    @Provides
    @Singleton
    fun providePlanningRulesRepository(): PlanningRulesRepository = FakePlanningRulesRepository()
}

object EmptyPlanningHistory : PlanningHistoryProvider {
    override suspend fun loadRecent(today: LocalDate) = RecentTrainingSummary.EMPTY
}

/** The production rule-based path for tests that build their own ViewModel. */
internal fun rulePlanGenerator(
    clock: TimeProvider,
    catalog: ExerciseCatalog,
    validator: PlanValidator,
    mapper: PlanEntityMapper,
): PlanGenerator {
    val engine = RuleBasedPlanningEngine(RuleBasedPlanFactory(catalog), validator)
    return PlanGenerator(
        clock,
        AiPlanningCoordinator(
            PlanningEngineRegistry(mapOf(PlanningEngineType.RULE_BASED to engine)),
            validator,
            setOf(AiPlanningCandidate(PlanningEngineType.RULE_BASED, 0)),
        ),
        EmptyPlanningHistory,
        mapper,
    )
}
