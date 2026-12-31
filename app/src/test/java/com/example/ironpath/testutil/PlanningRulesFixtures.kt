package com.example.ironpath.testutil

import com.example.ironpath.domain.planner.AiPlanningCandidate
import com.example.ironpath.domain.planner.AiPlanningCoordinator
import com.example.ironpath.domain.planner.AreaRule
import com.example.ironpath.domain.planner.DefaultExerciseCatalog
import com.example.ironpath.domain.planner.ExerciseCautionTag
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
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

fun avoiding(vararg areas: ExerciseCautionTag): PlanningRules = rulesFor(areas, AreaRule.AVOID)

fun goingLightOn(vararg areas: ExerciseCautionTag): PlanningRules =
    rulesFor(areas, AreaRule.GO_LIGHT)

private fun rulesFor(areas: Array<out ExerciseCautionTag>, rule: AreaRule): PlanningRules =
    areas.fold(PlanningRules()) { rules, area -> rules.withArea(area, rule) }

class FakePlanningRulesRepository(initial: PlanningRules = PlanningRules()) :
    PlanningRulesRepository {
    override val rules = MutableStateFlow(SavedPlanningRules(initial))
    var writesSucceed = true

    override suspend fun update(transform: (PlanningRules) -> PlanningRules): Boolean {
        if (writesSucceed) rules.update { SavedPlanningRules(transform(it.rules)) }
        return writesSucceed
    }

    override suspend fun clear(): Boolean = update { PlanningRules() }
}

class FakePlanningHistory(var recent: RecentTrainingSummary = RecentTrainingSummary.EMPTY) :
    PlanningHistoryProvider {
    override suspend fun loadRecent(today: LocalDate) = recent
}

/** The production rule-based path with real domain classes and in-memory edges. */
internal fun rulePlanGenerator(
    timeProvider: TimeProvider,
    history: PlanningHistoryProvider = FakePlanningHistory(),
): PlanGenerator {
    val catalog = DefaultExerciseCatalog()
    val validator = PlanValidator(catalog, timeProvider)
    val engine = RuleBasedPlanningEngine(RuleBasedPlanFactory(catalog), validator)
    return PlanGenerator(
        timeProvider,
        AiPlanningCoordinator(
            PlanningEngineRegistry(mapOf(PlanningEngineType.RULE_BASED to engine)),
            validator,
            setOf(AiPlanningCandidate(PlanningEngineType.RULE_BASED, 0)),
        ),
        history,
        PlanEntityMapper(FakeIdProvider(), timeProvider, catalog),
    )
}
