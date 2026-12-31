package com.example.ironpath.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.example.ironpath.data.planner.DataStorePlanningRulesRepository
import com.example.ironpath.data.planner.PlanningRulesStore
import com.example.ironpath.data.planner.createPlanningRulesDataStore
import com.example.ironpath.domain.planner.PlanningRulesRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
abstract class PlanningRulesBindingsModule {
    @Binds
    @Singleton
    abstract fun bindPlanningRulesRepository(
        implementation: DataStorePlanningRulesRepository
    ): PlanningRulesRepository

    companion object {
        @Provides
        @Singleton
        @PlanningRulesStore
        fun providePlanningRulesDataStore(
            @ApplicationContext context: Context
        ): DataStore<Preferences> =
            createPlanningRulesDataStore(context, CoroutineScope(Dispatchers.IO + SupervisorJob()))
    }
}
