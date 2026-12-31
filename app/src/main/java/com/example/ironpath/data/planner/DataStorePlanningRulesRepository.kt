package com.example.ironpath.data.planner

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.example.ironpath.domain.planner.AdviceKind
import com.example.ironpath.domain.planner.AdviceSetting
import com.example.ironpath.domain.planner.AreaRule
import com.example.ironpath.domain.planner.ExerciseCatalogId
import com.example.ironpath.domain.planner.ExerciseCautionTag
import com.example.ironpath.domain.planner.PlanningRules
import com.example.ironpath.domain.planner.PlanningRulesRepository
import com.example.ironpath.domain.planner.SavedPlanningRules
import java.io.IOException
import javax.inject.Inject
import javax.inject.Qualifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** The onboarding flag has its own store, which device transfer copies. These rules must not be. */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class PlanningRulesStore

private val rulesWereLost = booleanPreferencesKey("rules_were_lost")

internal fun createPlanningRulesDataStore(
    context: Context,
    scope: CoroutineScope,
): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        // Start again from empty, but remember that rules were lost so the user is told.
        corruptionHandler =
            ReplaceFileCorruptionHandler { mutablePreferencesOf(rulesWereLost to true) },
        scope = scope,
        produceFile = { context.preferencesDataStoreFile("ironpath_planning_rules") },
    )

class DataStorePlanningRulesRepository
@Inject
constructor(@PlanningRulesStore private val store: DataStore<Preferences>) :
    PlanningRulesRepository {
    // A failed read ends the store's flow, so a later successful write starts it again.
    private val writes = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    override val rules: Flow<SavedPlanningRules> =
        writes
            .flatMapLatest {
                store.data
                    .map { SavedPlanningRules(it.toRules(), readable = it[rulesWereLost] != true) }
                    .catch { failure ->
                        if (failure !is IOException) throw failure
                        emit(SavedPlanningRules(PlanningRules(), readable = false))
                    }
            }
            .distinctUntilChanged()

    override suspend fun update(transform: (PlanningRules) -> PlanningRules): Boolean = writing {
        store.edit { preferences ->
            val updated = transform(preferences.toRules())
            preferences.clear()
            preferences[avoidedAreas] = updated.avoidedAreas.names()
            preferences[lightAreas] = updated.lightAreas.names()
            preferences[avoidedExercises] =
                updated.avoidedExerciseIds.map(ExerciseCatalogId::value).toSet()
            preferences[reduction] = updated.goLightReductionPercent
            AdviceKind.entries.forEach { kind ->
                preferences[kind.limitKey] = updated.advice(kind).limit
                preferences[kind.enabledKey] = updated.advice(kind).enabled
            }
        }
    }

    override suspend fun clear(): Boolean = writing { store.edit { it.clear() } }

    private suspend fun writing(write: suspend () -> Unit): Boolean =
        try {
            write()
            writes.update { it + 1 }
            true
        } catch (_: IOException) {
            false
        }

    private fun Preferences.toRules(): PlanningRules {
        var rules =
            PlanningRules()
                .withGoLightReduction(this[reduction] ?: PlanningRules.DEFAULT_REDUCTION_PERCENT)
        ExerciseCautionTag.entries.forEach { area ->
            when (area.name) {
                in this[avoidedAreas].orEmpty() -> rules = rules.withArea(area, AreaRule.AVOID)
                in this[lightAreas].orEmpty() -> rules = rules.withArea(area, AreaRule.GO_LIGHT)
            }
        }
        this[avoidedExercises].orEmpty().forEach {
            rules = rules.withAvoidedExercise(ExerciseCatalogId(it), avoided = true)
        }
        AdviceKind.entries.forEach { kind ->
            rules =
                rules.withAdvice(
                    kind,
                    AdviceSetting(
                        limit = this[kind.limitKey] ?: kind.defaultLimit,
                        enabled = this[kind.enabledKey] ?: true,
                    ),
                )
        }
        return rules
    }

    private fun Set<ExerciseCautionTag>.names() = map { it.name }.toSet()

    private companion object {
        val avoidedAreas = stringSetPreferencesKey("avoided_areas")
        val lightAreas = stringSetPreferencesKey("light_areas")
        val avoidedExercises = stringSetPreferencesKey("avoided_exercises")
        val reduction = intPreferencesKey("go_light_reduction_percent")
        val AdviceKind.limitKey
            get() = intPreferencesKey("advice_${name.lowercase()}_limit")

        val AdviceKind.enabledKey
            get() = booleanPreferencesKey("advice_${name.lowercase()}_enabled")
    }
}
