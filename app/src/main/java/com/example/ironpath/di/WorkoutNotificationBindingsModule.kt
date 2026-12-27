package com.example.ironpath.di

import com.example.ironpath.notification.AndroidWorkoutNotificationPresenter
import com.example.ironpath.notification.DismissedWorkoutStore
import com.example.ironpath.notification.PreferencesDismissedWorkoutStore
import com.example.ironpath.notification.WorkoutNotificationPresenter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkoutNotificationBindingsModule {
    @Binds
    @Singleton
    abstract fun bindPresenter(
        implementation: AndroidWorkoutNotificationPresenter
    ): WorkoutNotificationPresenter

    @Binds
    @Singleton
    abstract fun bindDismissedWorkoutStore(
        implementation: PreferencesDismissedWorkoutStore
    ): DismissedWorkoutStore
}
