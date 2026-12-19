package com.example.ironpath.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.example.ironpath.data.onboarding.DataStoreOnboardingRepository
import com.example.ironpath.data.onboarding.OnboardingRepository
import com.example.ironpath.data.onboarding.createOnboardingDataStore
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
abstract class OnboardingBindingsModule {
    @Binds
    @Singleton
    abstract fun bindOnboardingRepository(
        implementation: DataStoreOnboardingRepository
    ): OnboardingRepository

    companion object {
        @Provides
        @Singleton
        fun provideOnboardingDataStore(
            @ApplicationContext context: Context
        ): DataStore<Preferences> =
            createOnboardingDataStore(
                context,
                "ironpath_onboarding",
                CoroutineScope(Dispatchers.IO + SupervisorJob()),
            )
    }
}
