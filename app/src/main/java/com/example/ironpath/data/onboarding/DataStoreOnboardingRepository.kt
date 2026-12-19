package com.example.ironpath.data.onboarding

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first

private val completed = booleanPreferencesKey("onboarding_completed")

internal fun createOnboardingDataStore(
    context: Context,
    name: String,
    scope: CoroutineScope,
): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        migrations = listOf(SharedPreferencesMigration(context, name, setOf(completed.name))),
        scope = scope,
        produceFile = { context.preferencesDataStoreFile(name) },
    )

class DataStoreOnboardingRepository @Inject constructor(private val store: DataStore<Preferences>) :
    OnboardingRepository {
    override suspend fun isCompleted(): Boolean = store.data.first()[completed] ?: false

    override suspend fun complete(): Boolean = setCompleted(true)

    override suspend fun reset(): Boolean = setCompleted(false)

    private suspend fun setCompleted(value: Boolean): Boolean =
        try {
            store.edit { it[completed] = value }
            true
        } catch (_: IOException) {
            false
        }
}
