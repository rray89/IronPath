package com.example.ironpath.domain.planner

/** How the user wants the planner to treat one movement area. */
enum class AreaRule {
    NORMAL,
    GO_LIGHT,
    AVOID,
}

/**
 * Suggestions the app shows with a reason. Going over one never blocks a plan. The default numbers
 * are starting points the user can change, not safety limits.
 */
enum class AdviceKind(val defaultLimit: Int, val limits: IntRange, val step: Int) {
    SETS_PER_EXERCISE(defaultLimit = 6, limits = 1..12, step = 1),
    WEEKLY_SETS(defaultLimit = 120, limits = 10..200, step = 10),
    MUSCLE_WEEKLY_SETS(defaultLimit = 25, limits = 5..50, step = 1),
    MUSCLE_REST_DAYS(defaultLimit = 1, limits = 1..3, step = 1),
    LOAD_INCREASE_PERCENT(defaultLimit = 10, limits = 1..30, step = 1),
}

data class AdviceSetting(val limit: Int, val enabled: Boolean = true)

/**
 * The user's own planning rules, in three tiers: areas and exercises to avoid (never scheduled),
 * areas to go light on (reduced), and suggestions (shown, never enforced). AI drafts and local
 * templates read the same object.
 *
 * Only values that differ from the defaults are kept, so equal rules always compare equal.
 */
@ConsistentCopyVisibility
data class PlanningRules
private constructor(
    private val areaRules: Map<ExerciseCautionTag, AreaRule>,
    val avoidedExerciseIds: Set<ExerciseCatalogId>,
    val goLightReductionPercent: Int,
    private val adviceSettings: Map<AdviceKind, AdviceSetting>,
) {
    constructor() : this(emptyMap(), emptySet(), DEFAULT_REDUCTION_PERCENT, emptyMap())

    val avoidedAreas: Set<ExerciseCautionTag>
        get() = areasWith(AreaRule.AVOID)

    val lightAreas: Set<ExerciseCautionTag>
        get() = areasWith(AreaRule.GO_LIGHT)

    val avoidsAnything: Boolean
        get() = avoidedAreas.isNotEmpty() || avoidedExerciseIds.isNotEmpty()

    /** Whether the user limited anything. Advice does not count: it never restricts a plan. */
    val hasLimits: Boolean
        get() = avoidsAnything || lightAreas.isNotEmpty()

    val enabledAdviceCount: Int
        get() = AdviceKind.entries.count { advice(it).enabled }

    fun areaRule(area: ExerciseCautionTag): AreaRule = areaRules[area] ?: AreaRule.NORMAL

    fun advice(kind: AdviceKind): AdviceSetting =
        adviceSettings[kind] ?: AdviceSetting(kind.defaultLimit)

    /** The number to compare against, or null when the user switched this suggestion off. */
    fun activeLimit(kind: AdviceKind): Int? = advice(kind).takeIf(AdviceSetting::enabled)?.limit

    fun withArea(area: ExerciseCautionTag, rule: AreaRule): PlanningRules =
        copy(
            areaRules =
                if (rule == AreaRule.NORMAL) areaRules - area else areaRules + (area to rule)
        )

    fun withAvoidedExercise(id: ExerciseCatalogId, avoided: Boolean): PlanningRules =
        copy(avoidedExerciseIds = if (avoided) avoidedExerciseIds + id else avoidedExerciseIds - id)

    fun withGoLightReduction(percent: Int): PlanningRules =
        copy(goLightReductionPercent = percent.coerceIn(REDUCTION_PERCENT_LIMITS))

    fun withAdvice(kind: AdviceKind, setting: AdviceSetting): PlanningRules {
        val bounded = setting.copy(limit = setting.limit.coerceIn(kind.limits))
        return copy(
            adviceSettings =
                if (bounded == AdviceSetting(kind.defaultLimit)) adviceSettings - kind
                else adviceSettings + (kind to bounded)
        )
    }

    fun withDefaultAdvice(): PlanningRules = copy(adviceSettings = emptyMap())

    // -- Go light arithmetic, shared by the prompt, the adjuster and the advisor --

    /** Most sets one exercise in a light area may have: 3 with the default numbers. */
    val lightSetsPerExercise: Int
        get() = reducedCap(advice(AdviceKind.SETS_PER_EXERCISE).limit)

    /** Most sets one light area may have in a week: 12 with the default numbers. */
    val lightWeeklySetsPerArea: Int
        get() = reducedCap(advice(AdviceKind.MUSCLE_WEEKLY_SETS).limit)

    /** A template's own sets after the reduction, rounded up: 5 becomes 3, 4 becomes 2. */
    fun lightTemplateSets(sets: Int): Int = ((sets * keptPercent + 99) / 100).coerceAtLeast(1)

    private fun reducedCap(limit: Int): Int = (limit * keptPercent / 100).coerceAtLeast(1)

    private val keptPercent: Int
        get() = 100 - goLightReductionPercent

    private fun areasWith(rule: AreaRule): Set<ExerciseCautionTag> =
        areaRules.filterValues { it == rule }.keys

    companion object {
        const val DEFAULT_REDUCTION_PERCENT = 50
        const val REDUCTION_PERCENT_STEP = 10
        val REDUCTION_PERCENT_LIMITS = 10..90
    }
}

fun ExerciseCatalogEntry.lightAreas(rules: PlanningRules): Set<ExerciseCautionTag> =
    cautionTags intersect rules.lightAreas

fun ExerciseCatalogEntry.isAvoided(rules: PlanningRules): Boolean =
    id in rules.avoidedExerciseIds || cautionTags.any(rules.avoidedAreas::contains)

fun ExerciseCautionTag.areaLabel(): String =
    name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercaseChar)
